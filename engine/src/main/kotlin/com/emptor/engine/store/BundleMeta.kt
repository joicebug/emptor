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
    /**
     * B04：这份内容**是谁给的**（材料级，不是 item 级）。
     *
     * `USER_NOTE` = 用户自己写的说明；`OBSERVED` = 读屏/截图采到的原文；
     * `SHARED` = 从别处分享或转发进来的原文。与 [trigger] 不重叠——trigger 答
     * 「怎么进来的」，本字段答「内容是谁说的」。旧材料（1.0 / 1.1）没有这个字段，
     * 读入时按 [PROVENANCE_OBSERVED] 补，见 `prompts/rules/source-authorship.md`。
     */
    val provenance: String = PROVENANCE_OBSERVED,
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
        /** B04 之后升到 1.2：1.2 起 `provenance` 必填。 */
        const val SCHEMA_VERSION = "1.2"

        /** D 认这三个版本；1.0 / 1.1 的旧材料没有 provenance，按 OBSERVED 处理。 */
        val ACCEPTED_VERSIONS = setOf("1.0", "1.1", "1.2")

        const val PROVENANCE_USER_NOTE = "USER_NOTE"
        const val PROVENANCE_OBSERVED = "OBSERVED"
        const val PROVENANCE_SHARED = "SHARED"

        val SOURCE_KINDS = setOf("IMAGE", "TEXT", "A11Y_TREE")
        val TRIGGERS = setOf("USER_SHARE", "USER_CAPTURE", "USER_PASTE", "AUTO_OBSERVE", "AUTO_CAPTURE")
        val PAGE_KINDS = setOf("PRODUCT", "CHAT", "PAYMENT", "OTHER")
        val EVIDENCE_RINGS = setOf("R1", "R2", "R3", "R4", "R5", "R6", "R7", "R8")
        val PROVENANCES = setOf(PROVENANCE_USER_NOTE, PROVENANCE_OBSERVED, PROVENANCE_SHARED)

        /** C 必须自己带的字段；缺一个就是 E_SCHEMA_INVALID。provenance 见 [REQUIRED_SINCE]。 */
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

        /** 按 schema_version 追加的必填字段：旧版本不追溯。 */
        val REQUIRED_SINCE = mapOf("1.2" to listOf("provenance"))
    }
}