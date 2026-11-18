package com.emptor.engine.analyze

import com.emptor.engine.store.EngineFailure
import com.emptor.engine.store.ErrorCode
import com.emptor.engine.view.Kind
import com.emptor.engine.view.ViewDoc

/**
 * ③ 的编排：View → 提示词 → 模型 → 结构校验 →（不过就重试一次）→ [PointsDoc]。
 *
 * 三条纪律，写在代码里而不是文档里：
 * 1. **重试只在这里**：一次失败退一次，两次都不过就丢，报 `E_SCHEMA_INVALID`（契约规定）。
 * 2. **模型不自证**：`material_id` / `page_kind` 必须与输入 View 一致；`page_kind` 输入没给时只许填 `OTHER`。
 * 3. **TEXT 没有坐标**：`kind=TEXT` 的材料出现任何非空 `box` 都算结构错误——这一条 schema 管不了。
 *
 * 这里**不做** quote 子串核对：那是 ④ 的职责，且要按丢弃率计数（`E_QUOTE_MISS`）。
 */
class Analyzer(
    private val client: ModelClient,
    private val prompts: PromptRepository,
    private val schemas: SchemaRepository,
    /** 契约口径是「失败重试一次」，所以默认 2 = 首次 + 重试一次。 */
    private val attempts: Int = 2,
) {

    /**
     * L3 出站检查（A 的 P0）：真正发请求前把整段 payload 再扫一遍敏感串，
     * 有就抛 `E_MASK_INCOMPLETE`、不发。默认不挂（单测与假客户端不需要）。
     */
    var outboundCheck: ((String) -> Unit)? = null

    suspend fun extract(view: ViewDoc): PointsDoc {
        val prompt = prompts.extract()
        val schema = schemas.points()
        var lastErrors: List<String> = emptyList()

        for (attempt in 1..attempts) {
            val payload = view.toJsonString()
            outboundCheck?.invoke(payload)
            val raw = client.extractPoints(payload, prompt)
            val json = ModelOutput.extractJsonObject(raw)
            if (json == null) {
                lastErrors = listOf("第 $attempt 次：输出里找不到 JSON 对象")
                continue
            }
            val errors: List<String> = SchemaValidator.validate(json, schema)
            if (errors.isEmpty()) {
                val doc = runCatching { PointsDoc.parse(json) }.getOrNull()
                if (doc == null) {
                    lastErrors = listOf("第 $attempt 次：JSON 结构无法解析")
                    continue
                }
                val consistency = consistencyErrors(view, doc)
                if (consistency.isEmpty()) return doc.deduped()
                lastErrors = consistency.map { "第 $attempt 次：$it" }
                continue
            }
            lastErrors = errors.map { "第 $attempt 次：$it" }
        }

        throw EngineFailure(
            ErrorCode.SCHEMA_INVALID,
            "模型输出不合 points schema（已试 $attempts 次）：${lastErrors.take(3).joinToString("；")}",
        )
    }

    private fun consistencyErrors(view: ViewDoc, doc: PointsDoc): List<String> {
        val errors = ArrayList<String>()
        if (doc.materialId != view.materialId) {
            errors += "material_id 与输入不一致（应为 ${view.materialId}，实际 ${doc.materialId}）"
        }
        val expectedPageKind = view.pageKind
        if (expectedPageKind != null && doc.pageKind != expectedPageKind) {
            errors += "page_kind 与输入不一致（应为 $expectedPageKind，实际 ${doc.pageKind}）"
        }
        if (expectedPageKind == null && doc.pageKind != "OTHER") {
            errors += "输入没有 page_kind 时只能填 OTHER，不许猜（实际 ${doc.pageKind}）"
        }
        if (view.kind == Kind.TEXT) {
            val withBox = doc.points.count { it.box != null }
            if (withBox > 0) errors += "TEXT 材料的点不许带 box，实际有 $withBox 条带坐标"
        }
        return errors
    }
}