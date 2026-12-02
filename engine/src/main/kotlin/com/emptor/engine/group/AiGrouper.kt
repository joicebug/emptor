package com.emptor.engine.group

import com.emptor.engine.analyze.ModelClient
import com.emptor.engine.analyze.PromptRepository
import com.emptor.engine.store.EngineFailure
import com.emptor.engine.store.ErrorCode
import com.emptor.engine.store.Material
import com.emptor.engine.store.MaterialStore
import org.json.JSONArray
import org.json.JSONObject

/**
 * 让模型看每份材料的摘要，直接判定「哪几份是同一个商品」（2026-12-03 起的分组主路径）。
 *
 * 顺序改成「先 ②③ 逐份核对、再分组」之后，这里能拿到的是**已经抽过点、遮过密**的材料，
 * 所以模型判组时看到的就是它刚才核对过的那几页，不会出现「分组时还不知道这页是什么」。
 *
 * 分工（用户 2026-12-03 的决定 + 项目红线）：
 * - 模型：决定归组与组名，只输出「组名 + material_id 列表」；
 * - 代码：校验 id 是否存在、是否重复、组名长度、组名空则用材料标题兜底，
 *   以及**不覆盖用户手改的归属**——见 [ProductGrouper.applyPlan]。
 *
 * 失败策略：模型出错或方案为空就抛 [EngineFailure]，由 `Pipeline` 记一条 failure 并退回纯规则分组，
 * 整条链不会因为归组这一步挂掉。
 */
class AiGrouper(
    private val materials: MaterialStore,
    private val groups: GroupStore,
    private val client: ModelClient,
    private val prompts: PromptRepository,
    /** 每份材料给模型看的几行字；默认只有标题，生产环境传遮密后的 View 正文（可 suspend）。 */
    private val linesOf: suspend (Material) -> List<String> = { listOfNotNull(materials.titleOf(it)) },
    /** 出站前的兜底检查（遮密器提供的 assertClean），传 null 表示不检查。 */
    private val outboundCheck: ((String) -> Unit)? = null,
    /** 单次最多送多少页；超出的那批保持原归属，不参与本轮归组。 */
    private val maxPages: Int = 120,
    private val maxLines: Int = 24,
    private val lineChars: Int = 80,
    private val maxPayloadChars: Int = 120_000,
) : MaterialGrouper {

    private val rule = ProductGrouper(materials, groups)

    override suspend fun reassign(sessionId: String): GroupAssignment {
        val rows = materials.bySession(sessionId)
            .filter { it.state != MaterialStore.STATE_DELETED }
            .sortedBy { it.seq }
        if (rows.isEmpty()) return rule.assign(sessionId)

        val batch = ArrayList<Material>(minOf(rows.size, maxPages))
        val pages = JSONArray()
        var chars = 0
        for (row in rows) {
            if (batch.size >= maxPages) break
            val page = pageOf(row)
            val length = page.toString().length
            if (batch.isNotEmpty() && chars + length > maxPayloadChars) break
            chars += length
            pages.put(page)
            batch += row
        }
        val payload = JSONObject().put("pages", pages).toString()
        outboundCheck?.invoke(payload)

        val raw = client.groupMaterials(payload, prompts.grouping())
        val plan = GroupingOutput.parse(raw, batch.map { it.materialId }.toSet())
        if (plan.isEmpty && plan.ungrouped.isEmpty()) {
            throw EngineFailure(ErrorCode.SCHEMA_INVALID, "分组结果为空：模型没有给出任何分组")
        }
        return rule.applyPlan(sessionId, plan)
    }

    /** 一页给模型看的东西：材料号 + 抽到的标题 + 正文前若干行（去空、去重、截断）。 */
    private suspend fun pageOf(row: Material): JSONObject {
        val lines = runCatching { linesOf(row) }.getOrDefault(emptyList())
            .asSequence()
            .map { it.replace(WHITESPACE, " ").trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(maxLines)
            .map { if (it.length > lineChars) it.take(lineChars) else it }
            .toList()
        return JSONObject()
            .put("material_id", row.materialId)
            .put("title", materials.titleOf(row) ?: JSONObject.NULL)
            .put("page", JSONArray(lines))
    }

    private companion object {
        val WHITESPACE = Regex("\\s+")
    }
}