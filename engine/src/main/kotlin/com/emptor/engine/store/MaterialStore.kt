package com.emptor.engine.store

import com.emptor.engine.EngineException
import com.emptor.engine.ErrorCodes
import java.io.File
import java.security.MessageDigest

/**
 * 一条材料入库后的视图（engine 内部结构，不跨区）。
 * 跨区只走 `contracts/`：对 A 是 [com.emptor.engine.api.MaterialInfo]，对 B 是 View。
 */
data class Material(
    val materialId: String,
    val sessionId: String,
    val rawPath: String,   // 相对 materialsDir，形如 materials/<session_id>/<material_id>.png
    val sourceKind: String, // IMAGE / TEXT / A11Y_TREE
    val state: String,      // STAGING / PROMOTED / DELETED
    val seq: Int,
    val sha256: String,
    val capturedAt: Long = 0L,
    val pageKind: String? = null,
    val rawBytes: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    val truncated: Boolean = false,
)

/**
 * 落盘 + 指纹 + 去重（《技术框架》S1–S4，接口① 的接收端）。
 *
 * 落盘布局（P18）：`<materialsDir>/<session_id>/<material_id>.<ext>`，
 * 元数据与该材料同目录保存为 `<material_id>.bundle.json`（与 C 采集侧同一套规则）。
 *
 * 第一步用内存索引；第二步换 Room（P15），对外签名不变。
 */
class MaterialStore(
    private val materialsDir: File,
    private val maxRawBytes: Long = 20L * 1024 * 1024,
) {
    private val sessions = linkedSetOf<String>()
    private val materials = mutableListOf<Material>()
    private val seqOf = mutableMapOf<String, Int>()
    private var counter = 0

    fun createSession(sessionId: String) {
        sessions += sessionId
    }

    fun hasSession(sessionId: String): Boolean = sessionId in sessions

    fun of(sessionId: String): List<Material> =
        materials.filter { it.sessionId == sessionId }.sortedBy { it.seq }

    fun byId(materialId: String): Material? = materials.firstOrNull { it.materialId == materialId }

    /** 8 KB 缓冲流式喂 MessageDigest，一遍读完；不许 readAllBytes()。 */
    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(8 * 1024)
        file.inputStream().use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** 同会话内按 sha256 去重；跨会话不判重，索引不加 UNIQUE。 */
    fun findDuplicate(sessionId: String, sha256: String): String? =
        materials.firstOrNull { it.sessionId == sessionId && it.sha256 == sha256 }?.materialId

    /**
     * 收一份材料：校验会话与大小 → 算哈希并与 bundle 声明比对 → 同会话去重 → 复制字节 →
     * 分配 material_id 与 seq → 落 STAGING，并写一份 `<material_id>.bundle.json` 随文件走。
     *
     * @param bundle 接口① 元数据（由 A 送料或 C 采集产生，D 只信它的来源字段，不信它的大小与哈希）
     * @param rawFile 原始字节所在的文件；已经在目标位置时不做二次复制
     */
    fun ingest(bundle: CaptureBundle, rawFile: File): Material {
        if (!hasSession(bundle.sessionId)) {
            throw EngineException(
                ErrorCodes.SESSION_MISSING,
                "会话不存在：${bundle.sessionId}（必须先 createSession，不允许自己新建）",
            )
        }
        if (!rawFile.isFile) {
            throw EngineException(ErrorCodes.NOT_FOUND, "原始文件不存在：${rawFile.name}")
        }
        if (rawFile.length() > maxRawBytes) {
            throw EngineException(
                ErrorCodes.TOO_LARGE,
                "材料 ${rawFile.length()} 字节超过上限 ${maxRawBytes} 字节",
            )
        }

        val digest = sha256(rawFile)
        if (bundle.sha256.isNotEmpty() && !bundle.sha256.equals(digest, ignoreCase = true)) {
            throw EngineException(
                ErrorCodes.HASH_MISMATCH,
                "bundle 声明 sha256=${bundle.sha256}，实际=${digest}（文件被改动或截断）",
            )
        }

        findDuplicate(bundle.sessionId, digest)?.let { return requireNotNull(byId(it)) }

        val materialId = bundle.materialId.takeIf { it.matches(ID_PATTERN) } ?: nextMaterialId()
        val ext = rawFile.extension.lowercase().ifEmpty { "bin" }
        val dir = File(materialsDir, bundle.sessionId)
        val target = File(dir, "$materialId.$ext")
        if (!dir.isDirectory && !dir.mkdirs()) {
            throw EngineException(ErrorCodes.NOT_FOUND, "材料目录不可写：${dir.absolutePath}")
        }
        if (target.absoluteFile != rawFile.absoluteFile) {
            copyStreaming(rawFile, target)
        }

        val seq = (seqOf[bundle.sessionId] ?: 0) + 1
        seqOf[bundle.sessionId] = seq
        val relativePath = "materials/${bundle.sessionId}/$materialId.$ext"
        val stored = Material(
            materialId = materialId,
            sessionId = bundle.sessionId,
            rawPath = relativePath,
            sourceKind = bundle.sourceKind,
            state = "STAGING",
            seq = seq,
            sha256 = digest,
            capturedAt = bundle.capturedAt,
            pageKind = bundle.pageKind,
            rawBytes = target.length(),
            width = bundle.width,
            height = bundle.height,
            truncated = bundle.truncated,
        )
        materials += stored

        // 元数据随文件走：与 C 采集侧同名同格式，任何一边都能单独解释这条材料
        File(dir, "$materialId.bundle.json").writeText(
            bundle.copy(
                materialId = materialId,
                sessionId = stored.sessionId,
                rawPath = relativePath,
                sha256 = digest,
                rawBytes = stored.rawBytes,
                seq = seq,
                state = stored.state,
                width = stored.width,
                height = stored.height,
                truncated = stored.truncated,
            ).toJson(),
        )
        return stored
    }

    /** 把 STAGING 提为 PROMOTED（View 组装通过后调用；失败的材料停在 STAGING 等重试）。 */
    fun promote(materialId: String): Material {
        val index = materials.indexOfFirst { it.materialId == materialId }
        if (index < 0) throw EngineException(ErrorCodes.NOT_FOUND, "材料不存在：$materialId")
        val updated = materials[index].copy(state = "PROMOTED")
        materials[index] = updated
        return updated
    }

    private fun nextMaterialId(): String = "mt_%04d".format(++counter)

    private fun copyStreaming(from: File, to: File) {
        val buffer = ByteArray(8 * 1024)
        from.inputStream().use { input ->
            to.outputStream().use { output ->
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                }
            }
        }
        if (to.length() != from.length()) {
            throw EngineException(ErrorCodes.TRUNCATED, "复制不完整：${from.length()} → ${to.length()} 字节")
        }
    }

    private companion object {
        val ID_PATTERN = Regex("^mt_[0-9]{4}$")
    }
}