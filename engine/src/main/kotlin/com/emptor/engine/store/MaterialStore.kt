package com.emptor.engine.store

import com.emptor.engine.group.MERCHANT_SUFFIX
import com.emptor.engine.view.A11yControlState
import com.emptor.engine.view.A11yTreeParser
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.security.MessageDigest

/** 归属由分组器算出；重算时可以改。 */
const val SOURCE_AUTO = "AUTO"

/** 归属由用户改过；重算时不许覆盖。 */
const val SOURCE_MANUAL = "MANUAL"

/** 一条材料入库后的最小视图；完整字段见 contracts/schemas/capture_bundle.schema.json。 */
data class Material(
    val materialId: String,
    val sessionId: String,
    val rawPath: String,
    val sourceKind: String, // IMAGE / TEXT / A11Y_TREE
    val state: String,      // STAGING / PROMOTED / DELETED
    val seq: Int,
    val sha256: String,
    /** 采集时刻（毫秒），给 A 的 `MaterialInfo.capturedAt`；排序仍用 [seq]。 */
    val capturedAt: Long = 0L,
    /** PRODUCT / CHAT / PAYMENT / OTHER；A 送来的材料拿不到就是 null。 */
    val pageKind: String? = null,
    /** 原图宽高（像素）；TEXT 材料为 null。接口② 组装 View 时要用它算百分比、判对齐。 */
    val width: Int? = null,
    val height: Int? = null,
    /** 0/1：这份材料是否已生成遮盖副本。1 时 [maskedPath] 必填（P12 方案 2）。 */
    val masked: Int = 0,
    /** 遮盖副本的路径，相对 `materialsDir`；没遮盖为 null。 */
    val maskedPath: String? = null,
    /**
     * 2026-12-06（B 的 extract v1.15）：读屏材料采集时同时存下的屏幕截图，相对 `materialsDir`。
     * 它和 `items[].box` 是同一坐标系，发原图能让模型直接对照版面；TEXT 材料恒为 null。
     */
    val screenshotPath: String? = null,
    /** 所属商品组；null = 未归类（不参与组内核对）。 */
    val productKey: String? = null,
    /** 这个归属是谁定的：AUTO（分组器）/ MANUAL（用户改的，重算不覆盖）。 */
    val productKeySource: String = SOURCE_AUTO,
    /**
     * B04：这份材料的内容是谁给的（USER_NOTE / OBSERVED / SHARED），由 CaptureBundle 带过来。
     * 建 View 时原样带进 [com.emptor.engine.view.ViewDoc.provenance]，A 靠它区分
     * 「我的说明」与「卖家原话」，B 靠它决定要不要产生 VALUE 点。
     */
    val provenance: String = BundleMeta.PROVENANCE_OBSERVED,
)

/** 一次 [MaterialStore.ingestPending] 的结果：扫到几条新的、几条早已入库、哪几条坏了。 */
data class PendingScan(
    val ingested: Int,
    val skipped: Int,
    val failed: List<String>,
)

/**
 * 落盘 + 指纹 + 去重（《技术框架》S1–S4）。
 *
 * 目录结构（`materialsDir` 是 App 私有 `files/` 下的一个子目录）：
 * ```
 * <materialsDir>/index.json                          ← 索引快照，第二步换成 Room
 * <materialsDir>/materials/<session_id>/<mt_xxxx>.png|.json|.txt
 * <materialsDir>/materials/<session_id>/<mt_xxxx>.bundle.json   ← 补全后的元数据
 * ```
 *
 * 两条入库路径（C 的采集器、A 的选图/分享/粘贴）走**同一个** [register]，
 * 规则只有一套：>20 MB 拒绝、sha256 流式算、同会话按 sha256 去重、seq 会话内单调递增。
 * 跨会话不判重——同一个人把同一张截图发给两个会话，是两条独立材料。
 *
 * 线程模型：所有写操作 `synchronized`。一次会话的入库频率极低，不值得为并发做更细的锁。
 *
 * @param sessionExists 会话是否已由 [SessionStore.create] 建立。C 或 A 拿一个自己编的
 *   session_id 来送料必须报 E_SESSION_MISSING，不许顺手建一个新会话（项目约定 §2.2）。
 */
class MaterialStore(
    private val materialsDir: File,
    private val sessionExists: (String) -> Boolean = { true },
) {

    /** 索引快照；第二步换 Room 后这里整块删掉，公开签名不动。 */
    private val indexFile: File
        get() = File(materialsDir, "index.json")

    /**
     * [ingestPending] 的内存去重表：bundle 绝对路径 → 文件指纹（mtime × 31 + size）。
     * 只要 C 不改写这份 bundle 就不再重复解析；进程重启后首扫重读一次，靠 sha256 去重兜底。
     */
    private val importedBundles = HashMap<String, Long>()

    /** 8 KB 缓冲流式喂 MessageDigest，一遍读完成两件事；不许 readAllBytes()。 */
    fun sha256(file: File): String {
        if (!file.isFile) {
            throw EngineFailure(ErrorCode.NOT_FOUND, "文件不存在：${file.name}")
        }
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(BUFFER_SIZE)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                if (read == 0) continue
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().toHex()
    }

    /** 同会话内按 sha256 去重；跨会话不判重，索引不加 UNIQUE。 */
    @Synchronized
    fun findDuplicate(sessionId: String, sha256: String): String? =
        readIndex().firstOrNull {
            it.sessionId == sessionId && it.sha256 == sha256.lowercase() && it.state != STATE_DELETED
        }?.materialId

    /**
     * 解析 CaptureBundle，复制字节，算哈希，分配 seq，入库写 STAGING。
     *
     * `raw_path` 先按私有根解析、再按 bundle 所在目录解析（C 在**自己的**目录里写 bundle
     * 与原文件，还没入库）；入库后元数据里的 `raw_path` 统一改写成
     * `materials/<session_id>/<material_id>.<ext>`。
     *
     * 去重命中时**不报错**：返回已有的 [Material]，字节不重复落盘。
     */
    @Synchronized
    fun ingest(bundleFile: File): Material {
        val meta = BundleJson.read(bundleFile)
        if (meta.sessionId.isBlank()) {
            throw EngineFailure(ErrorCode.SESSION_MISSING, "CaptureBundle 没有 session_id；会话必须由 createSession 创建")
        }
        val raw = resolveRaw(bundleFile, meta.rawPath)
        if (!raw.isFile) {
            throw EngineFailure(ErrorCode.NOT_FOUND, "raw_path 指向的文件不存在：${meta.rawPath}")
        }
        val material = register(meta, extensionFor(meta.sourceKind)) { FileInputStream(raw) }

        // 节点树材料同时存一份截图，供 A 的高亮（getAnchorImage）；IMAGE 材料不需要
        meta.screenshotPath?.let { path -> attachScreenshot(bundleFile, path, material) }
        return material
    }

    @Synchronized
    internal fun ingestProductCapture(bundle: File, sessionId: String, groupKey: String): Material {
        val meta = BundleJson.read(bundle)
        val raw = File(bundle.parentFile, bundle.name.removeSuffix(BUNDLE_SUFFIX) + ".png")
        if (meta.sessionId != sessionId || meta.sourceKind != KIND_IMAGE || meta.trigger != "USER_CAPTURE" ||
            meta.rawPath != "$META_ROOT/$sessionId/${raw.name}" || meta.materialId != null
        ) {
            throw EngineFailure(ErrorCode.SCHEMA_INVALID, "抓屏采集包与当前请求不符")
        }
        if (!raw.isFile) throw EngineFailure(ErrorCode.NOT_FOUND, "抓屏原图已不存在")
        return registerTracked(meta, "png", groupKey) { FileInputStream(raw) }.first
    }

    /**
     * 扫 C 采集侧写进共享私有根目录、但还没入库的 bundle，逐条走 [ingest]。
     *
     * C 只按契约把 `materials/<session_id>/<stem>.bundle.json` 写到私有根里，**不调 D 的代码**；
     * 这里由 D 自己发现并消费——交接物始终是文件，不是方法调用（AGENTS.md §4.2）。
     *
     * 幂等靠 `material_id`：已在索引里的 bundle 一律跳过，所以重复调用、以及 D 入库后
     * 回写的 `<material_id>.bundle.json` 都不会被二次入库。单条坏料（半截包、哈希不符、
     * 超限）不会中断整次扫描，记进 [PendingScan.failed] 等 C 修好重写。
     */
    @Synchronized
    fun ingestPending(sessionId: String? = null): PendingScan {
        val root = File(materialsDir, META_ROOT)
        if (!root.isDirectory) return PendingScan(0, 0, emptyList())
        val indexed = readIndex().mapTo(HashSet()) { it.materialId }
        var ingested = 0
        var skipped = 0
        val failed = mutableListOf<String>()
        root.listFiles { dir -> dir.isDirectory }
            ?.filter { sessionId == null || it.name == sessionId }
            ?.sortedBy { it.name }
            ?.forEach { dir ->
                dir.listFiles { file -> file.isFile && file.name.endsWith(BUNDLE_SUFFIX) }
                    ?.sortedBy { it.name }
                    ?.forEach { bundleFile ->
                        // 同一份 bundle 没被 C 改写就不再解析、不再读原图（list/get 会被 A 频繁调）
                        val stamp = stampOf(bundleFile)
                        if (importedBundles[bundleFile.path] == stamp) {
                            skipped++
                            return@forEach
                        }
                        val meta = try {
                            BundleJson.read(bundleFile)
                        } catch (_: EngineFailure) {
                            failed += bundleFile.name
                            return@forEach
                        }
                        if (meta.materialId != null && meta.materialId in indexed) {
                            importedBundles[bundleFile.path] = stamp
                            skipped++
                            return@forEach
                        }
                        try {
                            val material = ingest(bundleFile)
                            if (material.materialId in indexed) {
                                // 同会话同 sha256：C 重写了旧 bundle，或上次已入库——不重复占 seq
                                skipped++
                            } else {
                                indexed += material.materialId
                                ingested++
                            }
                            importedBundles[bundleFile.path] = stamp
                        } catch (_: EngineFailure) {
                            failed += bundleFile.name
                        }
                    }
            }
        return PendingScan(ingested, skipped, failed)
    }

    private fun stampOf(file: File): Long = file.lastModified() * 31 + file.length()

    /**
     * A 前端送来的纯文本落盘（粘贴 / 手输）。与 C 的 TEXT 材料同格式。
     */
    fun stageText(
        sessionId: String,
        sourceApp: String,
        text: String,
        trigger: String,
        masked: Boolean = false,
    ): Material = stageBytes(
        sessionId = sessionId,
        sourceApp = sourceApp,
        sourceKind = KIND_TEXT,
        extension = "txt",
        bytes = text.toByteArray(Charsets.UTF_8),
        trigger = trigger,
        masked = masked,
    )

    /**
     * A 前端送来的图片字节落盘（选图 / 系统分享）。`bytes` 由调用方从 `content://` 读好再传，
     * 引擎不碰 ContentResolver——那需要 Context，是 `:app` 的事。
     */
    fun stageImage(
        sessionId: String,
        sourceApp: String,
        bytes: ByteArray,
        trigger: String,
        masked: Boolean = false,
        width: Int? = null,
        height: Int? = null,
    ): Material = stageBytes(
        sessionId = sessionId,
        sourceApp = sourceApp,
        sourceKind = KIND_IMAGE,
        extension = "png",
        bytes = bytes,
        trigger = trigger,
        masked = masked,
        width = width,
        height = height,
    )

    /** 同 [stageText]，把「新入库 / 字节已存在」一起带回去（C02）。 */
    fun stageTextTracked(
        sessionId: String,
        sourceApp: String,
        text: String,
        trigger: String,
        masked: Boolean = false,
        /** B04：用户手输的说明按 USER_NOTE，不会产生 VALUE 点。 */
        provenance: String = BundleMeta.PROVENANCE_USER_NOTE,
        /** B02：非空时直接落该商品组，`product_key_source = MANUAL`。 */
        productKey: String? = null,
    ): Pair<Material, Boolean> = stageBytesTracked(
        sessionId = sessionId,
        sourceApp = sourceApp,
        sourceKind = KIND_TEXT,
        extension = "txt",
        bytes = text.toByteArray(Charsets.UTF_8),
        trigger = trigger,
        masked = masked,
        provenance = provenance,
        productKey = productKey,
    )

    /** 同 [stageImage]，把「新入库 / 字节已存在」一起带回去（C02）。 */
    fun stageImageTracked(
        sessionId: String,
        sourceApp: String,
        bytes: ByteArray,
        trigger: String,
        masked: Boolean = false,
        width: Int? = null,
        height: Int? = null,
        /** B04：用户选的截图默认按采集到的原文，用户手写说明时显式传 USER_NOTE。 */
        provenance: String = BundleMeta.PROVENANCE_OBSERVED,
        /** B02：非空时直接落该商品组，`product_key_source = MANUAL`。 */
        productKey: String? = null,
    ): Pair<Material, Boolean> = stageBytesTracked(
        sessionId = sessionId,
        sourceApp = sourceApp,
        sourceKind = KIND_IMAGE,
        extension = "png",
        bytes = bytes,
        trigger = trigger,
        masked = masked,
        width = width,
        height = height,
        provenance = provenance,
        productKey = productKey,
    )

    /** C 采集来的节点树（A11Y_TREE）由 [ingest] 走文件；这里只给测试和迁移脚本用。 */
    fun stageBytes(
        sessionId: String,
        sourceApp: String,
        sourceKind: String,
        extension: String,
        bytes: ByteArray,
        trigger: String,
        masked: Boolean = false,
        width: Int? = null,
        height: Int? = null,
        capturedAt: Long = System.currentTimeMillis(),
    ): Material = stageBytesTracked(
        sessionId = sessionId,
        sourceApp = sourceApp,
        sourceKind = sourceKind,
        extension = extension,
        bytes = bytes,
        trigger = trigger,
        masked = masked,
        width = width,
        height = height,
        capturedAt = capturedAt,
    ).first

    /** 同 [stageBytes]，但把「这次是新入库还是字节已存在」一起带回去（C02）。 */
    fun stageBytesTracked(
        sessionId: String,
        sourceApp: String,
        sourceKind: String,
        extension: String,
        bytes: ByteArray,
        trigger: String,
        masked: Boolean = false,
        width: Int? = null,
        height: Int? = null,
        capturedAt: Long = System.currentTimeMillis(),
        /** B04：这份内容是谁给的；不传按 OBSERVED（采集/分享进来的原文）。 */
        provenance: String = BundleMeta.PROVENANCE_OBSERVED,
        /** B02：非空时直接落该商品组；C 的采集包不走这里（由 bundle 决定）。 */
        productKey: String? = null,
    ): Pair<Material, Boolean> {
        if (sourceKind !in BundleMeta.SOURCE_KINDS) {
            throw EngineFailure(ErrorCode.INVALID_ACTION, "source_kind 不合法：$sourceKind")
        }
        if (trigger !in BundleMeta.TRIGGERS) {
            throw EngineFailure(ErrorCode.INVALID_ACTION, "trigger 不合法：$trigger")
        }
        if (provenance !in BundleMeta.PROVENANCES) {
            throw EngineFailure(ErrorCode.INVALID_ACTION, "provenance 不合法：$provenance")
        }
        if (sessionId.isBlank()) {
            throw EngineFailure(ErrorCode.SESSION_MISSING, "sessionId 为空；会话必须由 createSession 创建")
        }
        val meta = BundleMeta(
            sessionId = sessionId,
            sourceApp = sourceApp,
            capturedAt = capturedAt,
            sourceKind = sourceKind,
            trigger = trigger,
            provenance = provenance,
            masked = if (masked) 1 else 0,
            width = width,
            height = height,
        )
        return registerTracked(meta, extension, productKey) { ByteArrayInputStream(bytes) }
    }

    @Synchronized
    fun material(materialId: String): Material? = readIndex().firstOrNull { it.materialId == materialId }

    @Synchronized
    fun bySession(sessionId: String): List<Material> =
        readIndex().filter { it.sessionId == sessionId && it.state != STATE_DELETED }.sortedBy { it.seq }

    /**
     * 硬删除一个会话的全部材料：移除索引行并删掉 `materials/<sessionId>` 目录（原文、bundle、
     * maskmap、points、findings、confirm_points、leads、groups、payload-manifest 都在这个目录里）。
     * 返回移除的索引行数；目录清理失败抛 `E_INVALID_ACTION`。
     */
    @Synchronized
    fun deleteSession(sessionId: String): Int {
        val rows = readIndex()
        val remaining = rows.filterNot { it.sessionId == sessionId }
        val removed = rows.size - remaining.size
        if (removed > 0) writeIndex(remaining)
        val dir = sessionDir(sessionId)
        if (dir.exists() && !dir.deleteRecursively()) {
            throw EngineFailure(ErrorCode.INVALID_ACTION, "材料原文清理失败：$sessionId")
        }
        return removed
    }

    /** 补全元数据里的 `screenshot_path`：把截图拷进私有目录并回写 bundle。 */
    /**
     * 材料从 `STAGING` 提到 `PROMOTED`：② 建出 View、③ 出了点，结论可以引用它了。
     *
     * 为什么要有这一步：`STAGING` 的含义是「字节已收下，但还不知道能不能用」——
     * 一张没配 OCR 的图、一份模型两次都读崩的材料，都停在这里。确认可用了才提升，
     * 这样 ① 的「收下了」和 ⑤ 的「能当出处」不是一回事。
     *
     * 幂等；已删除的材料不许再提升（`E_INVALID_ACTION`）。
     */
    @Synchronized
    fun promote(materialId: String): Material {
        val rows = readIndex()
        val at = rows.indexOfFirst { it.materialId == materialId }
        if (at < 0) throw EngineFailure(ErrorCode.NOT_FOUND, "材料不存在：$materialId")
        val row = rows[at]
        if (row.state == STATE_PROMOTED) return row
        if (row.state == STATE_DELETED) {
            throw EngineFailure(ErrorCode.INVALID_ACTION, "已删除的材料不能提升：$materialId")
        }
        val next = row.copy(state = STATE_PROMOTED)
        writeIndex(rows.toMutableList().also { it[at] = next })
        // bundle 文件里的 state 一起改，免得索引和元数据两处对不上
        val metaFile = File(sessionDir(row.sessionId), "$materialId.bundle.json")
        if (metaFile.isFile) {
            runCatching { BundleJson.write(BundleJson.read(metaFile).copy(state = STATE_PROMOTED), metaFile) }
        }
        return next
    }

    /**
     * 页型由 D 判定后回写（C 的 bundle 不再写 `page_kind`，见 P23）。
     * 只在原来为空时写，已有值不动；返回最新一行。
     */
    @Synchronized
    fun setPageKind(materialId: String, pageKind: String): Material {
        val rows = readIndex()
        val at = rows.indexOfFirst { it.materialId == materialId }
        if (at < 0) throw EngineFailure(ErrorCode.NOT_FOUND, "材料不存在：$materialId")
        val row = rows[at]
        if (row.pageKind == pageKind) return row
        val next = row.copy(pageKind = pageKind)
        writeIndex(rows.toMutableList().also { it[at] = next })
        patchBundle(row.sessionId, materialId) { it.copy(pageKind = pageKind) }
        return next
    }

    /**
     * 记下遮盖副本：`masked=1` + `masked_path`（P12 方案 2、P23）。
     * 遮盖件由 D 生成，路径相对 `materialsDir`，和 `raw_path` 同一套写法。
     */
    @Synchronized
    fun markMasked(materialId: String, maskedPath: String): Material {
        val rows = readIndex()
        val at = rows.indexOfFirst { it.materialId == materialId }
        if (at < 0) throw EngineFailure(ErrorCode.NOT_FOUND, "材料不存在：$materialId")
        val row = rows[at]
        val next = row.copy(masked = 1, maskedPath = maskedPath)
        writeIndex(rows.toMutableList().also { it[at] = next })
        patchBundle(row.sessionId, materialId) { it.copy(masked = 1, maskedPath = maskedPath) }
        return next
    }

    /**
     * 批量写商品归属（分组器用）：只改 [sessionId] 下、且出现在 [assignments] 里的材料。
     * [assignments] 的值是目标组，null 表示未归类；返回真实改动的份数。
     */
    @Synchronized
    fun setProductGroups(sessionId: String, assignments: Map<String, String?>, source: String): Int {
        val rows = readIndex()
        var changed = 0
        val next = rows.map { row ->
            if (row.sessionId != sessionId || !assignments.containsKey(row.materialId)) return@map row
            // 自动重算不许覆盖用户手动改过的归属。
            if (source == SOURCE_AUTO && row.productKeySource == SOURCE_MANUAL) return@map row
            val key = assignments[row.materialId]
            if (row.productKey == key && row.productKeySource == source) return@map row
            changed++
            row.copy(productKey = key, productKeySource = source)
        }
        if (changed > 0) writeIndex(next)
        return changed
    }

    /**
     * 精确恢复一组材料的 `(product_key, product_key_source)`，只给人工组撤销/事务回滚用。
     *
     * [setProductGroups] 会保护 MANUAL 行，也会把整批统一成同一个 source；撤销时必须连
     * 原来的 AUTO/MANUAL 来源一起还原，否则「恢复原归属」会把自动组误标成人工组。
     */
    @Synchronized
    internal fun restoreProductGroups(sessionId: String, states: Map<String, Pair<String?, String>>): Int {
        if (states.isEmpty()) return 0
        val rows = readIndex()
        var changed = 0
        val next = rows.map { row ->
            if (row.sessionId != sessionId || !states.containsKey(row.materialId)) return@map row
            val (key, source) = states.getValue(row.materialId)
            if (row.productKey == key && row.productKeySource == source) return@map row
            changed++
            row.copy(productKey = key, productKeySource = source)
        }
        if (changed > 0) writeIndex(next)
        return changed
    }

    /**
     * 给归组/标题用的一页文字：TEXT 直接读原文；A11Y_TREE 取读屏树 text/desc；
     * IMAGE 读 ② 已经落盘的 View（OCR 文本），**不在归组时重跑 OCR**。
     *
     * 图片的 OCR 行原本只在 `views/<session>/<id>.view.json` 里，旧 titleOf 只认 TEXT/A11Y，
     * 所以 54 份有文字的截图全部没有标题、全部未归类（P1-01）。归组发生在 ② 建 View 之后，
     * 这里读同一份落盘 View 即可，不改变 OCR 结果，不重跑识别。
     */
    fun linesOf(material: Material): List<String> = when (material.sourceKind) {
        KIND_TEXT -> runCatching {
            File(materialsDir, material.rawPath).bufferedReader().useLines { lines ->
                lines.take(200).map { it.trim() }.filter { it.isNotBlank() }.toList()
            }
        }.getOrNull().orEmpty()

        KIND_A11Y_TREE -> runCatching {
            val raw = File(materialsDir, material.rawPath).readText()
            val lines = A11Y_TEXT.findAll(raw).map { it.groupValues[1] }.toMutableList()
            // 「控件选档」的选中态只在节点 desc 里。页面已有「已选：…」字段时以显式字段为准；
            // 没有时（030—035）从原树的结构化选中态补一条合成事实给 PageFactsExtractor。
            val selected = runCatching {
                A11yControlState.selectedLabel(A11yTreeParser.parse(raw))
            }.getOrNull()
            if (selected != null) lines += "已选：$selected"
            lines
        }.getOrNull().orEmpty()

        KIND_IMAGE -> runCatching {
            val view = File(materialsDir, "views/${material.sessionId}/${material.materialId}.view.json")
            if (!view.isFile) return@runCatching emptyList()
            val items = JSONObject(view.readText()).optJSONArray("items") ?: JSONArray()
            (0 until items.length()).mapNotNull { i ->
                items.optJSONObject(i)?.optString("text")?.trim()?.takeIf { it.isNotEmpty() }
            }
        }.getOrNull().orEmpty()

        else -> emptyList()
    }

    /**
     * 读取截图伴随视觉选档证据（`views/<session>/<id>.selection.json`）。
     *
     * 旧留档 View 或非图片材料没有该伴随文件时返回 null，回退到纯文本事实抽取，
     * 绝不把视觉推断写回 OCR 原文 `view.json`。
     */
    fun visualSelectionOf(material: Material): com.emptor.engine.view.VisualSelectionEvidence? {
        if (material.sourceKind != KIND_IMAGE) return null
        val file = File(materialsDir, "views/${material.sessionId}/${material.materialId}.selection.json")
        if (!file.isFile) return null
        return runCatching {
            com.emptor.engine.view.VisualSelectionEvidence.fromJson(JSONObject(file.readText(Charsets.UTF_8)))
        }.getOrNull()
    }

    /**
     * 材料标题（尽力而为，生成组名用）：文字取非空行，读屏树取 text 与 desc 两个字段。
     *
     * 淘宝把商品名放在 `desc` 里（`text` 是空的），而且是「商品名 + 价格 + N人付款」拼成的一长串，
     * 所以先 [cleanTitle] 切干净，再优先归一成「品牌 + 型号 + 容量」，匹配不到才退到最长候选。
     * 读不到返回 null，不编。
     */
    fun titleOf(material: Material): String? = pickTitle(linesOf(material))

    /**
     * 从一堆页面文本里挑组名：清洗 → 剔噪声 → 打分 → 归一。
     *
     * 2026-12-03 之前对读屏树是「不命中品牌词就返回 null」，淘宝那种「苹果iPhone 17 …5771.00元 6人付款」
     * 既超 40 字、又整串带价格，于是一路 null，组名全空、界面上全叫「商品」。
     */
    internal fun pickTitle(texts: List<String>): String? {
        // 截图最上面是系统状态栏：时间正常读成 `6:15`，OCR 也常把冒号吞掉读成 `615`。
        // 它不是页面内容，不能占首行先验——030 的「周末写作课」就因此丢了加分，
        // 组名被带数字的「周六直播擇·共8节」抢走。只在最前面剥时间行（见
        // [withoutLeadingStatusBarTime]），正文里的纯数字行原样保留。
        val content = withoutLeadingStatusBarTime(texts)
        val candidates = content.withIndex().asSequence()
            .map { (line, raw) -> line to cleanTitle(raw) }
            .filter { (_, text) -> text.length in 4..40 }
            .filterNot { (_, text) -> TITLE_NOISE.any { text.contains(it) } }
            .filterNot { (_, text) -> text.none { it.isDigit() } && MERCHANT_SUFFIX.containsMatchIn(text) }
            .filterNot { (_, text) -> SPEC_FIELD.containsMatchIn(text) }
            .filterNot { (_, text) -> DECORATED.matches(text) }
            .filterNot { (_, text) -> EVAL_SUMMARY.matches(text) }
            .filterNot { (_, text) -> text.all { c -> c.isDigit() || c in ".-()% " } }
            .filterNot { (_, text) -> text.contains('¥') || text.contains('￥') }
            .distinctBy { (_, text) -> text }
            .toList()
        if (candidates.isEmpty()) return null
        // P1-01：商品页第一行通常就是标题，但旧评分只奖励「6–24 字、带数字/型号」，
        // 反而让「数量 1 门」「实际开通回放 30 天」这类明细压过 4–5 字的中文名。
        // 给首行一个先验，而不是要求标题必须带数字；型号匹配仍由 normalizeTitle 单独加权。
        // 横向布局把商家名放在标题前（松林夜校 / 周末写作课）：商家行被噪掉后，把原先的
        // 首行先验补给剩下的第一条候选，不然 4–5 字真标题连 MIN_TITLE_SCORE 都够不到。
        val leadingMerchant = content.firstOrNull()?.let(::cleanTitle)?.let {
            it.isNotEmpty() && it.none { c -> c.isDigit() } && MERCHANT_SUFFIX.containsMatchIn(it)
        } == true
        val firstLine = if (leadingMerchant) candidates.first().first else 0
        val scored = candidates.map { (line, text) ->
            text to (scoreTitle(text) + if (line == firstLine) TITLE_FIRST_LINE_BONUS else 0)
        }
        val bestScore = scored.maxOfOrNull { it.second } ?: return null
        if (bestScore < MIN_TITLE_SCORE) return null
        // maxByOrNull 在并列时取最早出现的一行（原顺序）。
        val best = scored.first { it.second == bestScore }.first
        val model = normalizeTitle(best) ?: return best.take(24)
        // 短标题本身已经够干净（如「联想 R7000 2024 拯救者」），收窄成型号反而丢掉年份与系列；
        // 但带「Apple/苹果…手机」这类品牌前缀与泛词的串，还是裁到型号更好认。
        val keepWhole = best.length <= 24 && !GENERIC_WORD.containsMatchIn(best) && model.length < best.length
        return (if (keepWhole) best else model).take(24)
    }

    /**
     * 文本是不是首部状态栏时间样式：`6:15` / `06:15`（半角或全角冒号），
     * 或 OCR 吞掉冒号的 `615` / `0615`。时 0–23、分 00–59；
     * `1999`、`12345` 这类普通纯数字不算。
     */
    internal fun isStatusBarTime(text: String): Boolean = STATUS_BAR_TIME.matches(cleanTitle(text))

    /**
     * 去掉截图首部的状态栏时间行：只跳过文本最前面（允许空行）的那一行时间。
     * 正文中间的时间样式行、以及首行不是合法时刻的普通纯数字都原样保留——
     * 过滤只发生在首部，且只认「时间样式」，不是把所有纯数字行删掉。
     */
    private fun withoutLeadingStatusBarTime(texts: List<String>): List<String> {
        var start = 0
        while (start < texts.size && texts[start].isBlank()) start++
        if (start < texts.size && isStatusBarTime(texts[start])) {
            start++
            while (start < texts.size && texts[start].isBlank()) start++
        }
        return if (start == 0) texts else texts.subList(start, texts.size)
    }

    /** 去掉促前缀、价格、付款人数、markup 与多余空白：`【下单立发】苹果iPhone 17 …5771.00元 6人付款` → `苹果iPhone 17 …`。 */
    internal fun cleanTitle(raw: String): String {
        var text = raw.replace("\\/", "/").replace(MARKUP, "")
        text = text.replace(PROMO_PREFIX, "")
        text = text.split(PRICE_CUT).first()
        text = text.replace(PAID_CUT, "")
        text = text.replace(PROMO_SUFFIX, "")
        text = APPLE_ALIAS.replace(text) { "iPhone " + it.groupValues[1] }
        text = text.replace(WHITESPACE, " ")
        return text.trim().trim(' ', '·', '，', ',', '、', '/', '-', '—', '|')
    }

    /** 品牌 + 型号 + 容量：`苹果iPhone 17 Pro Max 256GB …` → `iPhone 17 Pro Max`。匹配不到返回 null。 */
    internal fun normalizeTitle(text: String): String? {
        val hit = MODEL_PATTERNS.firstNotNullOfOrNull { it.find(text) } ?: return null
        var out = hit.value.replace(WHITESPACE, " ")
        out = out.replace(MODEL_SPACE) { canonicalBrand(it.groupValues[1]) + " " + it.groupValues[2] }
        out = out.replace(MODEL_TAIL_CASE) { " " + it.value.lowercase().replaceFirstChar { c -> c.uppercase() } }
        out = out.replace(WHITESPACE, " ")
        return out.trim().take(24)
    }

    /** 越像「品牌 + 型号」分越高；逗号堆砌的可选项（`款式1,可选`）扣分。 */
    internal fun scoreTitle(text: String): Int {
        var score = 0
        if (normalizeTitle(text) != null) score += 10
        if (text.any { it.isDigit() }) score += 4
        if (text.length in 6..24) score += 4
        if (text.count { it.isLetter() && it.code < 128 } >= 3) score += 1
        if (text.any { it == '，' || it == ',' }) score -= 3
        if (text.none { it.isDigit() } && MERCHANT_SUFFIX.containsMatchIn(text)) score -= 6
        return score
    }

    /**
     * 页面结构锚点：读屏树里所有非空 view id。同一商品不同滚动位置共用底栏、店铺卡等骨架，
     * 节点 id 的重合度比标题碎片稳；图片与文字材料没有锚点，返回空集。
     */
    fun anchorsOf(material: Material): Set<String> {
        if (material.sourceKind != KIND_A11Y_TREE) return emptySet()
        return runCatching {
            A11Y_VID.findAll(File(materialsDir, material.rawPath).readText())
                .map { it.groupValues[1] }
                .filter { it.isNotBlank() }
                .toSet()
        }.getOrDefault(emptySet())
    }

    private fun patchBundle(sessionId: String, materialId: String, patch: (BundleMeta) -> BundleMeta) {
        val metaFile = File(sessionDir(sessionId), "$materialId.bundle.json")
        if (!metaFile.isFile) return
        runCatching { BundleJson.write(patch(BundleJson.read(metaFile)), metaFile) }
    }

    private fun attachScreenshot(bundleFile: File, path: String, material: Material) {
        val shot = resolveRaw(bundleFile, path)
        if (!shot.isFile) return // 截图是可选的，缺了不影响材料本身；A 拿到 E_NO_IMAGE 会走文字兜底
        val dir = sessionDir(material.sessionId)
        val extension = shot.extension.ifBlank { "png" }
        val target = File(dir, "${material.materialId}.shot.$extension")
        shot.copyTo(target, overwrite = true)
        val metaFile = File(dir, "${material.materialId}.bundle.json")
        if (!metaFile.isFile) return
        runCatching {
            val meta = BundleJson.read(metaFile)
            BundleJson.write(
                meta.copy(screenshotPath = "${META_ROOT}/${material.sessionId}/${target.name}"),
                metaFile,
            )
        }
    }

    /**
     * 唯一的入库实现：算哈希、限大小、去重、定 id/seq、改名、写元数据与索引。
     * 失败时临时文件必须清掉，不留下半份材料。
     */
    @Synchronized
    private fun register(meta: BundleMeta, extension: String, open: () -> InputStream): Material =
        registerTracked(meta, extension, open = open).first

    /**
     * 入库，并告诉调用方这次是**新入库**还是**字节已存在**（C02）。
     *
     * 用 `Pair` 而不是给 [Material] 加字段：材料是契约对象，不能因为「本批次」的临时属性变形；
     * 调用方也只需要这一个 bit，不够单开类型。
     */
    @Synchronized
    private fun registerTracked(
        meta: BundleMeta,
        extension: String,
        productKey: String? = null,
        open: () -> InputStream,
    ): Pair<Material, Boolean> {
        val sessionId = meta.sessionId.ifBlank {
            throw EngineFailure(ErrorCode.SESSION_MISSING, "sessionId 为空")
        }
        if (!sessionExists(sessionId)) {
            throw EngineFailure(
                ErrorCode.SESSION_MISSING,
                "会话不存在：$sessionId；会话只能由 createSession 建立，材料侧不许自建",
            )
        }
        val dir = sessionDir(sessionId)
        dir.mkdirs()

        // 「遮过了」必须拿得出遮盖件：声明和实物对不上，宁可拒收也不装看不见（P23、E_MASK_INCOMPLETE）
        if (meta.masked == 1 && meta.maskedPath.isNullOrBlank()) {
            throw EngineFailure(
                ErrorCode.MASK_INCOMPLETE,
                "masked=1 但 bundle 没给 masked_path：遮没遮无法核验，按未遮盖处理",
            )
        }
        // 正文被截断就没有「完整原文」，之后的每一条引用都可能失真（E_TRUNCATED）
        if (meta.truncated == true && meta.sourceKind == KIND_TEXT) {
            throw EngineFailure(ErrorCode.TRUNCATED, "TEXT 材料被截断，正文不完整，不能作为出处")
        }
        val incoming = File(dir, ".incoming-${System.nanoTime()}.$extension")
        val digest: String
        val rawBytes: Long
        try {
            digest = copyAndHash(open, incoming)
            rawBytes = incoming.length()
        } catch (failure: Throwable) {
            incoming.delete()
            throw failure
        }

        meta.sha256?.let { declared ->
            if (declared != digest) {
                incoming.delete()
                throw EngineFailure(
                    ErrorCode.HASH_MISMATCH,
                    "写盘后重算的 sha256 与记录不一致（记录 ${declared.take(12)}…，实际 ${digest.take(12)}…）",
                )
            }
        }

        // 整个「查重 → 定 id/seq → 写 bundle → 写索引」必须同锁一次读完再写：
        // stageBytesTracked 等入口没有外层 @Synchronized，旧写法两边读到同一份 index，
        // 会撞出相同 materialId/seq 或丢一行。这里与其他 @Synchronized 方法共用 this 锁。
        val rows = readIndex()
        val duplicate = rows.firstOrNull {
            it.sessionId == sessionId && it.sha256 == digest && it.state != STATE_DELETED
        }
        if (duplicate != null) {
            incoming.delete() // 去重：字节不再落第二份
            if (productKey != null) {
                if (duplicate.productKey != productKey) {
                    val location = if (duplicate.productKey == null) "在未归类材料中" else "在另一商品组中"
                    throw EngineFailure(ErrorCode.INVALID_ACTION, "这张截图已$location，可在材料列表调整归属")
                }
                setProductGroups(sessionId, mapOf(duplicate.materialId to productKey), SOURCE_MANUAL)
                return duplicate.copy(productKeySource = SOURCE_MANUAL) to true
            }
            return duplicate to true
        }

        val materialId = nextMaterialId(rows)
        val seq = (rows.filter { it.sessionId == sessionId }.maxOfOrNull { it.seq } ?: 0) + 1
        val rawName = "$materialId.$extension"
        val rawFile = File(dir, rawName)
        if (!incoming.renameTo(rawFile)) {
            incoming.copyTo(rawFile, overwrite = true)
            incoming.delete()
        }

        val stored = Material(
            materialId = materialId,
            sessionId = sessionId,
            rawPath = "$META_ROOT/$sessionId/$rawName",
            sourceKind = meta.sourceKind,
            state = STATE_STAGING,
            seq = seq,
            sha256 = digest,
            capturedAt = meta.capturedAt,
            pageKind = meta.pageKind,
            provenance = meta.provenance,
            width = meta.width,
            height = meta.height,
            masked = meta.masked,
            maskedPath = meta.maskedPath,
            screenshotPath = meta.screenshotPath,
            productKey = productKey,
            productKeySource = if (productKey == null) SOURCE_AUTO else SOURCE_MANUAL,
        )
        BundleJson.write(
            meta.copy(
                materialId = materialId,
                sha256 = digest,
                rawBytes = rawBytes,
                seq = seq,
                state = STATE_STAGING,
                rawPath = stored.rawPath,
            ),
            File(dir, "$materialId.bundle.json"),
        )
        writeIndex(rows + stored)
        return stored to false
    }

    /** 8 KB 一块，边拷边算；超过 20 MB 立刻停，不留半截文件。 */
    private fun copyAndHash(open: () -> InputStream, target: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(BUFFER_SIZE)
        var total = 0L
        try {
            target.outputStream().use { output ->
                open().use { input ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        if (read == 0) continue
                        total += read
                        if (total > MAX_RAW_BYTES) {
                            throw EngineFailure(
                                ErrorCode.TOO_LARGE,
                                "单文件超过 ${MAX_RAW_BYTES / (1024 * 1024)} MB",
                            )
                        }
                        digest.update(buffer, 0, read)
                        output.write(buffer, 0, read)
                    }
                }
            }
        } catch (failure: Throwable) {
            target.delete()
            throw failure
        }
        return digest.digest().toHex()
    }

    private fun sessionDir(sessionId: String): File = File(File(materialsDir, META_ROOT), sessionId)

    /**
     * `raw_path` 的解析规则，两条都支持：
     * 1. 相对私有根（入库后的状态，形如 `materials/<session_id>/<material_id>.png`）；
     * 2. 相对 bundle 文件所在目录（C 在**自己的**目录里写 bundle 与原文件，还没入库）。
     */
    private fun resolveRaw(bundleFile: File, path: String): File {
        val normalized = path.replace('\\', '/')
        val direct = File(normalized)
        if (direct.isAbsolute) return direct
        val fromRoot = File(materialsDir, normalized)
        if (fromRoot.isFile) return fromRoot
        return File(bundleFile.parentFile ?: materialsDir, normalized)
    }

    private fun extensionFor(sourceKind: String): String = when (sourceKind) {
        KIND_IMAGE -> "png"
        KIND_TEXT -> "txt"
        KIND_A11Y_TREE -> "json"
        else -> "bin"
    }

    private fun nextMaterialId(rows: List<Material>): String {
        val max = rows.maxOfOrNull { it.materialId.removePrefix(MATERIAL_PREFIX).toIntOrNull() ?: 0 } ?: 0
        return MATERIAL_PREFIX + (max + 1).toString().padStart(4, '0')
    }

    // ---- 索引：一个 index.json，第二步原位换成 Room 查询，公开签名不变 ----

    private fun readIndex(): List<Material> {
        val file = indexFile
        if (!file.isFile) return emptyList()
        // 索引坏了必须报错，不能当成空表——那样下一次入库会把整张表覆盖掉
        val root = runCatching { JSONObject(file.readText(Charsets.UTF_8)) }.getOrElse {
            throw EngineFailure(ErrorCode.SCHEMA_INVALID, "材料索引损坏：index.json", it)
        }
        val array = root.optJSONArray("materials") ?: return emptyList()
        return buildList {
            for (i in 0 until array.length()) {
                val row = array.optJSONObject(i) ?: continue
                add(
                    Material(
                        materialId = row.optString("material_id"),
                        sessionId = row.optString("session_id"),
                        rawPath = row.optString("raw_path"),
                        sourceKind = row.optString("source_kind"),
                        state = row.optString("state"),
                        seq = row.optInt("seq"),
                        sha256 = row.optString("sha256"),
                        capturedAt = row.optLong("captured_at"),
                        pageKind = row.optString("page_kind").takeIf { it.isNotEmpty() },
            provenance = row.optString("provenance").takeIf { it.isNotEmpty() }
                ?: BundleMeta.PROVENANCE_OBSERVED,
                        width = row.optInt("width", 0).takeIf { it > 0 },
                        height = row.optInt("height", 0).takeIf { it > 0 },
                        masked = row.optInt("masked", 0),
                        maskedPath = row.optString("masked_path").takeIf { it.isNotEmpty() },
                        screenshotPath = row.optString("screenshot_path").takeIf { it.isNotEmpty() },
                        productKey = row.optString("product_key").takeIf { it.isNotEmpty() },
                        productKeySource = row.optString("product_key_source").ifEmpty { SOURCE_AUTO },
                    ),
                )
            }
        }
    }

    private fun writeIndex(rows: List<Material>) {
        val array = JSONArray()
        rows.forEach { row ->
            array.put(
                JSONObject()
                    .put("material_id", row.materialId)
                    .put("session_id", row.sessionId)
                    .put("raw_path", row.rawPath)
                    .put("source_kind", row.sourceKind)
                    .put("state", row.state)
                    .put("seq", row.seq)
                    .put("sha256", row.sha256)
                    .put("captured_at", row.capturedAt)
                    .put("page_kind", row.pageKind ?: "")
                            .put("provenance", row.provenance)
                    .put("width", row.width ?: 0)
                    .put("height", row.height ?: 0)
                    .put("masked", row.masked)
                    .put("masked_path", row.maskedPath ?: "")
                    .put("screenshot_path", row.screenshotPath ?: "")
                    .put("product_key", row.productKey ?: "")
                    .put("product_key_source", row.productKeySource),
            )
        }
        val root = JSONObject().put("schema_version", BundleMeta.SCHEMA_VERSION).put("materials", array)
        materialsDir.mkdirs()
        val tmp = File(materialsDir, ".index-${System.nanoTime()}.json")
        tmp.writeText(root.toString(2), Charsets.UTF_8)
        if (!tmp.renameTo(indexFile)) {
            tmp.copyTo(indexFile, overwrite = true)
            tmp.delete()
        }
    }

    private fun ByteArray.toHex(): String {
        val out = StringBuilder(size * 2)
        for (byte in this) out.append(HEX[(byte.toInt() shr 4) and 0x0f]).append(HEX[byte.toInt() and 0x0f])
        return out.toString()
    }

    companion object {
        /** 单文件上限；超过就是 E_TOO_LARGE，落盘前拦。 */
        const val MAX_RAW_BYTES: Long = 20L * 1024 * 1024

        /** 流式哈希与拷贝的块大小，别改——`工具/验收` 里按这个数核对读盘次数。 */
        const val BUFFER_SIZE: Int = 8 * 1024

        const val META_ROOT = "materials"
        const val MATERIAL_PREFIX = "mt_"

        /** C 采集侧写的元数据后缀；[ingestPending] 靠它认「交接物」。 */
        const val BUNDLE_SUFFIX = ".bundle.json"

        const val KIND_IMAGE = "IMAGE"
        const val KIND_TEXT = "TEXT"
        const val KIND_A11Y_TREE = "A11Y_TREE"

        /**
         * 读屏树里像标题的文本：`text` 与 `desc` 两个字段都要。
         *
         * 淘宝的列表项与详情页标题放在 `desc` 里、`text` 是空的（2026-12-03 真机树实测），
         * 只抓 `text` 会让整棵树一个字都取不到。上限放到 80：desc 是「标题 + 价格 + 人数」整串，
         * 先抓全再由 [cleanTitle] 切。
         */
        private val A11Y_TEXT = Regex("\"(?:text|desc)\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.){2,80})\"")
        private val A11Y_VID = Regex("\"vid\"\\s*:\\s*\"([^\"]+)\"")

        /** 页面框架噪声：出现在商品名位置、但不是商品名。 */
        private val TITLE_NOISE = listOf(
            // 电商页面框架
            "参数", "规格", "机构", "认证", "直播讲解", "讲解", "评价", "问大家", "客服",
            "宝贝", "详情", "推荐", "搜索", "收藏", "购物车", "立即购买", "店铺",
            "资质", "证号", "公益", "捐赠", "五星", "星星", "包邮", "已售", "热卖",
            "排行", "优惠", "领券", "加入购物车", "门店", "专营店", "旗舰店", "专卖店", "官方旗舰",
            // 读屏树里混进来的界面文字与规格值（2026-12-03 45 份真机树实测）
            "按钮", "可选", "更多", "返回", "问:", "答:", "加购", "全网热销",
            "刷新率", "电池容量", "操作系统", "芯片:", "CPU", "内存", "外观",
            "添加图片", "没有更多内容", "kg", "cm)", "mAh", "(含)", "不含",
            // 促销条 / 悬浮条（2026-12-03 真机会话里独立成组的噪声）
            "超级立减", "立减", "开卖", "高刷", "相册", "物流", "发货", "秒杀", "补贴",
            "红包", "预售", "直降", "满减", "免息", "分期", "优惠券", "抢购", "识别到",
            "至高", "便捷", "搜此图", "可一键", "使用体验", "手感", "外观好看", "性价比",
            "超视网膜", "XDR", "服务保障", "服务体验", "续航", "快充", "像素", "屏幕",
            "接口", "退货宝", "价保", "无理由", "正品保障", "已选中", "单品购买", "进口税", "含税",
            // 2026-12-23 v3.0 复测：这些是操作按钮、状态、数量/期限明细或推荐位文案，
            // 不是商品名；只按页面里的实际角色过滤，不把「直播课」「点券」这类商品词一起杀。
            "查看", "数量", "实际开通", "剩余", "有效期", "还剩", "续费",
            "请选择", "正在加载", "稍后重试", "这里还是空的", "去逛逛",
            "发现", "本周精选", "猜你喜欢", "换一批", "退款申请", "已提交", "首充",
            "selected", "not selected", "未选中", "未选择",
        )

        /** 评价摘要条：`使用体验很好 14`、`性价比高 12`，中文短语 + 小数字。 */
        private val EVAL_SUMMARY = Regex("^[\\u4e00-\\u9fa5]{2,10}\\s+\\d{1,3}$")

        /** 「属性:值」形态的规格字段，不是商品名。 */
        private val SPEC_FIELD = Regex("^[^:：]{1,8}[:：]")

        /** 被引号包住的短句（`“双卡双待”`）是卖点标签，不是商品名。 */
        private val DECORATED = Regex("^[\"“'「][^\"”'」]{1,20}[\"”'」]$")

        /** 促销前缀：`【下单立发】`、`[限时]`。 */
        private val PROMO_PREFIX = Regex("^\\s*(【[^】]*】|\\[[^\\]]*\\])\\s*")

        /** 促销尾巴：`iphone17pro 超级爆款` → `iphone17pro`。 */
        private val PROMO_SUFFIX = Regex("\\s*(超级爆款|爆款|热卖|限时直降|直降|补贴价)$")

        /** 「苹果17」在手机语境里就是 iPhone 17，先换成型号再归一。 */
        private val APPLE_ALIAS = Regex("(?:苹果|apple)\\s*(\\d{1,2})(?=\\s|$|[^0-9])", RegexOption.IGNORE_CASE)

        /** 价格起点：`5771.00元`、`¥5228`。 */
        private val PRICE_CUT = Regex("[¥￥]\\s*\\d|\\d[\\d,.]*\\s*元")

        /** 付款/加购人数：`6人付款`、`500+人付款`、`20万+人付款`。 */
        private val PAID_CUT = Regex("\\d+(?:\\.\\d+)?万?\\+?\\s*人(付款|加购|收藏|想要)")

        /** 品牌前缀 / 泛词：命中时标题收窄成型号（`Apple/苹果iPhone 17 Pro 手机` → `iPhone 17 Pro`）。 */
        private val GENERIC_WORD = Regex("(手机|正品|官方|旗舰|包邮|全新|现货|出厂|国行|原封|未激活|拆封|联保|速发|港版|美版|顺丰)")

        private val MARKUP = Regex("</?[a-zA-Z]+>")
        private val WHITESPACE = Regex("\\s+")

        /** 型号紧跟数字时补一个空格：`iPhone17` → `iPhone 17`；大小写也一并规范。 */
        private val MODEL_SPACE = Regex("(iPhone|Redmi|Galaxy|Mate|nova|Pura)(\\d)", RegexOption.IGNORE_CASE)

        /** 型号后缀大小写：`17pro` → `17Pro`。 */
        private val MODEL_TAIL_CASE = Regex("(?<=\\d)(pro|max|plus|air|ultra|rs)\\b", RegexOption.IGNORE_CASE)

        private fun canonicalBrand(name: String): String = when (name.lowercase()) {
            "iphone" -> "iPhone"
            "redmi" -> "Redmi"
            "galaxy" -> "Galaxy"
            "mate" -> "Mate"
            "nova" -> "nova"
            "pura" -> "Pura"
            else -> name
        }

        /**
         * 品牌 + 型号模式，按顺序匹配，命中即作为组名。
         * 只列有稳定「型号」写法的品类；不在表里的（如罗技 MX Master）退到最长候选。
         */
        private val MODEL_PATTERNS = listOf(
            Regex("iPhone\\s*\\d{1,2}\\s*(?:Pro\\s*Max|Pro|Plus|Air|mini|e)?", RegexOption.IGNORE_CASE),
            Regex("Mate\\s*\\d{1,2}\\s*(?:Pro\\s*Max|Pro|RS|Ultra)?", RegexOption.IGNORE_CASE),
            Regex("nova\\s*\\d{1,2}\\s*(?:Pro|Ultra)?", RegexOption.IGNORE_CASE),
            Regex("Pura\\s*\\d{1,2}\\s*(?:Pro|Ultra)?", RegexOption.IGNORE_CASE),
            Regex("Redmi\\s*[A-Z]?\\d{1,2}[A-Za-z]?", RegexOption.IGNORE_CASE),
            Regex("(?:小米|华为|荣耀|OPPO|vivo|iQOO|三星|一加|真我|努比亚)\\s*[A-Z]{0,4}\\d{1,3}[A-Za-z]{0,6}", RegexOption.IGNORE_CASE),
            Regex("Galaxy\\s*[A-Z]\\d{1,2}", RegexOption.IGNORE_CASE),
            Regex("(?:拯救者|天选|ROG|外星人)\\s*[A-Z]?\\d{1,2}\\s*[A-Za-z]?", RegexOption.IGNORE_CASE),
            Regex("(?:联想|ThinkPad)\\s*[A-Za-z]?\\d{3,4}[A-Za-z]?", RegexOption.IGNORE_CASE),
            Regex("MacBook\\s*(?:Air|Pro)?\\s*(?:M\\d)?", RegexOption.IGNORE_CASE),
        )

        /** 低于这个分不认：纯中文、无型号、长度又不够的短句（`江西南昌`）当噪声。 */
        private const val MIN_TITLE_SCORE = 4

        /** 第一行是标题的先验分：4–5 字中文商品名也能被认出，不再奖励明细数字行。 */
        private const val TITLE_FIRST_LINE_BONUS = 10

        /**
         * 截图首部状态栏时间：`6:15` / `06:15`，或 OCR 把冒号读没了的 `615` / `0615`。
         * 只在 [pickTitle] 的最前面一行用；正文和普通纯数字不走这个正则。
         */
        private val STATUS_BAR_TIME = Regex("^(?:[01]?\\d|2[0-3])\\s*[:：]?\\s*[0-5]\\d$")

        const val STATE_STAGING = "STAGING"
        const val STATE_PROMOTED = "PROMOTED"
        const val STATE_DELETED = "DELETED"

        private val HEX = "0123456789abcdef".toCharArray()
    }
}
