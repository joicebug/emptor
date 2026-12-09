package com.emptor.engine.analyze

import com.emptor.engine.store.EngineFailure
import com.emptor.engine.store.ErrorCode
import com.emptor.engine.view.Kind
import com.emptor.engine.view.ViewDoc
import org.json.JSONObject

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

    /**
     * @param image 图片材料的原图（已压缩成 JPEG）；纯文本材料传 null。
     *   重试两次都带同一张图——换图重试会让两次结果无从比较。
     */
    suspend fun extract(view: ViewDoc, image: ByteArray? = null): PointsDoc {
        val prompt = prompts.extract()
        val schema = schemas.points()
        var lastErrors: List<String> = emptyList()

        for (attempt in 1..attempts) {
            // 带图时把「quote 只能取自 OCR 文本」写进 payload：
            // 模型看图能判对语义，但 quote 若改写 OCR 的字形，④ 按严格子串会整条丢掉。
            val payload = if (image == null) view.toJsonString() else {
                view.toJsonString() + "\n\n" + VISION_QUOTE_NOTE
            }
            outboundCheck?.invoke(payload)
            val raw = client.extractPointsWithImage(payload, prompt, image)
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

    /**
     * 会话级抽取：一份 payload 里放多份材料的 View，一次调模型拿回多份 point 文档。
     *
     * 与 [extract] 的分工：这里只多一层「拆包」——模型必须按 `{"materials":[…]}` 返回，
     * 每份文档仍用同一份 `points.schema.json` 校验，仍按各自的 View 判一致性。
     * 因此**结算单位还是一份材料一份 PointsDoc**，下游 ④⑤ 一行不用改。
     *
     * 任何一份文档不合规都整批重试（与单材料口径一致）；重试后仍不合规就抛错，
     * 由调用方把这一批记成失败，而不是把坏结果写进 points。
     */
    suspend fun extractBatch(
        payload: JSONObject,
        views: Map<String, ViewDoc>,
        images: List<ByteArray>,
    ): List<PointsDoc> {
        // 批次说明跟在提示词后面（system 层）而不是塞进 user：它要覆盖提示词里
        // 「顶层就是这个对象本身、不许再包一层」那条，放在同一个 system 里才有权威性。
        val prompt = prompts.extract() + "\n\n" + sessionNote(views.values)
        val schema = schemas.points()
        val user = payload.toString()
        var lastErrors: List<String> = emptyList()

        for (attempt in 1..attempts) {
            outboundCheck?.invoke(user)
            val raw = client.extractPointsWithImages(user, prompt, images)
            val json = ModelOutput.extractJsonObject(raw)
            if (json == null) {
                lastErrors = listOf("第 $attempt 次：输出里找不到 JSON 对象")
                continue
            }
            val docs = runCatching { parseDocs(json) }.getOrNull()
            if (docs == null) {
                lastErrors = listOf("第 $attempt 次：输出不是 materials[] 形状")
                continue
            }

            val errors = ArrayList<String>()
            val parsed = ArrayList<PointsDoc>()
            val seen = HashSet<String>()
            for (rawDoc in docs) {
                val id = rawDoc.optString("material_id")
                val view = views[id]
                if (view == null) {
                    errors += "material_id=$id 不在本批输入里"
                    continue
                }
                // 批次协议只要求 material_id / page_kind / points / unreadable，
                // 但 points.schema 要求 schema_version 等字段齐全——缺的在这里补齐再校验，
                // 否则「模型按批次说明吐对了」反而会被判成「缺必填字段」。
                val docJson = normalized(rawDoc, view)
                if (!seen.add(id)) {
                    errors += "material_id=$id 重复出现"
                    continue
                }
                val schemaErrors = SchemaValidator.validate(docJson.toString(), schema)
                if (schemaErrors.isNotEmpty()) {
                    errors += schemaErrors.map { "$id: $it" }
                    continue
                }
                val doc = runCatching { PointsDoc.parse(docJson) }.getOrNull()
                if (doc == null) {
                    errors += "$id: JSON 结构无法解析"
                    continue
                }
                errors += consistencyErrors(view, doc).map { "$id: $it" }
                parsed += doc.deduped()
            }
            // 模型少给一份材料也不许当成功：那等于「这份材料没看过」，④ 会把它当「还没分析」，
            // 用户看到的就是覆盖不全。整批重试一次，仍缺就失败。
            val missing = views.keys - parsed.map { it.materialId }.toSet()
            if (missing.isNotEmpty()) errors += "缺少材料：${missing.joinToString("、")}"

            if (errors.isEmpty()) return parsed
            lastErrors = errors.map { "第 $attempt 次：$it" }
        }

        throw EngineFailure(
            ErrorCode.SCHEMA_INVALID,
            "会话抽取输出不合 points schema（已试 $attempts 次）：${lastErrors.take(3).joinToString("；")}",
        )
    }

    /** 兼容单材料回包：老提示词可能仍只吐一份 PointsDoc；两种形状都接。 */
    private fun parseDocs(json: String): List<JSONObject>? {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return null
        val array = root.optJSONArray("materials")
        if (array != null) {
            return (0 until array.length()).map { array.getJSONObject(it) }
        }
        return if (root.has("material_id") && root.has("points")) listOf(root) else null
    }

    /**
     * 把一份模型回包补齐成 schema 要求的形状。
     *
     * 批次提示词里只点名了 `material_id / page_kind / points / unreadable` 四个字段，
     * 模型照着吐是对的；但 `points.schema.json` 还要求 `schema_version`。
     * 缺什么补什么，值取 D 自己的口径（`page_kind` 用 View 带过来的，没有就 OTHER，
     * 这与「page_kind 由 D 判定、模型只读不猜」一致）。
     */
    private fun normalized(doc: JSONObject, view: ViewDoc): JSONObject {
        if (!doc.has("schema_version")) doc.put("schema_version", PointsDoc.SCHEMA_VERSION)
        if (!doc.has("page_kind")) doc.put("page_kind", view.pageKind ?: "OTHER")
        if (!doc.has("points")) doc.put("points", org.json.JSONArray())
        if (!doc.has("unreadable")) doc.put("unreadable", org.json.JSONArray())
        return doc
    }

    private fun sessionNote(views: Collection<ViewDoc>): String = """
        补充：本次输入是同一会话的 ${views.size} 份材料，每份材料的 View 在 materials[].view 里。

        **本节覆盖前文「顶层就是这个对象本身、不许再包一层」那一条**：输入是多份材料时，
        必须用 materials[] 包一层；只有输入是单份材料时才可以返回单个对象。

        输出必须是：
        {"materials":[{"schema_version":"1.0","material_id":"…","page_kind":"…","points":[…],"unreadable":[…]}]}

        - material_id 必须与输入一致，一份材料对应一份文档，不许合并、不许省略；
        - 每份文档都要带 schema_version（与 point schema 的版本一致）与 page_kind；
        - quote 只能逐字取自该材料自己的 items，跨材料引用不要写；
        - truncated=true 表示这份材料的读屏树被采集侧截断，没看到的部分不要写成 MISSING/NONE；
        - 图片按 materials[].image_index 的顺序随附，只用来判断版面，不能成为 quote 的来源。
    """.trimIndent()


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

    private companion object {
        val VISION_QUOTE_NOTE = """
            补充：随附的是这张原图，用来判断版面与上下文。
            上面的 items 是本机 OCR 出来的文本，可能有错字或断行。
            **quote 必须逐字取自上面的 items**，不要按图上看到的字形改写；
            图上能看到但 items 里没有的内容，不要为它编造 quote。
        """.trimIndent()
    }
}