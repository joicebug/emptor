package com.emptor.engine.store

import java.io.File

/** 一条材料入库后的最小视图；完整字段见 contracts/schemas/capture_bundle.schema.json。 */
data class Material(
    val materialId: String,
    val sessionId: String,
    val rawPath: String,
    val sourceKind: String, // IMAGE / TEXT / A11Y_TREE
    val state: String,      // STAGING / PROMOTED / DELETED
    val seq: Int,
    val sha256: String,
)

/**
 * 落盘 + 指纹 + 去重（《技术框架》S1–S4）。
 * 文件在私有目录，元数据在 Room；两者用 material_id 关联。
 */
class MaterialStore(private val materialsDir: File) {

    /** 8 KB 缓冲流式喂 MessageDigest，一遍读完成两件事；不许 readAllBytes()。 */
    fun sha256(file: File): String = TODO("8KB buffer + MessageDigest('SHA-256')")

    /** 同会话内按 sha256 去重；跨会话不判重，索引不加 UNIQUE。 */
    fun findDuplicate(sessionId: String, sha256: String): String? =
        TODO("SELECT material_id FROM material WHERE session_id=? AND sha256=? LIMIT 1")

    /** 解析 CaptureBundle，复制字节，算哈希，分配 seq，入库写 STAGING。 */
    fun ingest(bundle: File): Material = TODO("E_TOO_LARGE / E_SESSION_MISSING / E_HASH_MISMATCH 在这里抛")
}