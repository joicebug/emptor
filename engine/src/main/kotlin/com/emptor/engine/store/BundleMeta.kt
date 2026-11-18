package com.emptor.engine.store

/**
 * 落盘层读到的 CaptureBundle 元数据（接口①的内部形态）。
 *
 * 与 `contracts/schemas/capture_bundle.schema.json` 一一对应；`material_id / sha256 /
 * raw_bytes / seq / state` 这几项 C 不填，由 D 入库时补。字段全部可空表示「还没补」，
 * 不要用默认值假装已经知道。跨区对外的那份数据类在 `:contracts-kotlin`，与这里互不引用。
 */
data class BundleMeta(
    val sessionId: String = "",
    val sourceApp: String = "",
    val capturedAt: Long = 0L,
    val fileCreatedAt: Long? = null,
    val sourceKind: String = "",
    val trigger: String = "",
    val rawPath: String = "",
    val screenshotPath: String? = null,
    val masked: Int = 0,
    /**
     * 遮盖副本的路径。`masked = 1` 时必须有它——声明「遮过了」却拿不出遮盖件，
     * 要么只遮了预览没落盘、要么根本没收（见 P23、`E_MASK_INCOMPLETE`）。
     * 可选字段，C 不遮就不用写。
     */
    val maskedPath: String? = null,
    val pageKind: String? = null,
    val evidenceRing: String? = null,
    val truncated: Boolean? = null,
    // 以下由 D 入库时补
    val materialId: String? = null,
    val sha256: String? = null,
    val rawBytes: Long? = null,
    val width: Int? = null,
    val height: Int? = null,
    val seq: Int? = null,
    val state: String? = null,
) {
    companion object {
        const val SCHEMA_VERSION = "1.0"

        val SOURCE_KINDS = setOf("IMAGE", "TEXT", "A11Y_TREE")
        val TRIGGERS = setOf("USER_SHARE", "USER_CAPTURE", "USER_PASTE", "AUTO_OBSERVE", "AUTO_CAPTURE")
        val PAGE_KINDS = setOf("PRODUCT", "CHAT", "PAYMENT", "OTHER")
        val EVIDENCE_RINGS = setOf("R1", "R2", "R3", "R4", "R5", "R6", "R7", "R8")

        /** C 必须自己带的 8 个字段；缺一个就是 E_SCHEMA_INVALID。 */
        val REQUIRED_FIELDS = listOf(
            "schema_version",
            "session_id",
            "source_app",
            "captured_at",
            "source_kind",
            "trigger",
            "raw_path",
            "masked",
        )
    }
}