package com.emptor.engine.group

import com.emptor.engine.analyze.ModelClient
import com.emptor.engine.analyze.Point
import com.emptor.engine.analyze.PointsDoc
import com.emptor.engine.analyze.PromptRepository
import com.emptor.engine.api.CellStatus
import com.emptor.engine.api.GroupTable
import com.emptor.engine.store.EngineFailure
import com.emptor.engine.store.ErrorCode
import com.emptor.engine.store.Material
import com.emptor.engine.store.MaterialStore
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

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
 * 2026-12-06 加了「已有上下文」：只给页面、不给已有组，模型每轮都得从零猜新来的一页
 * 该并进旧组还是新建组。现在 payload 里带三样——会话名、每份材料的 points、
 * 已有分组 + 一张六维对照表（复用 [CrossGroupTable]，不另写映射）。
 * 表里一格 `PRESENT` 都没有就不发：第一次分组时六格全空，带上只是噪声。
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
    /**
     * 取一份材料已抽好的点（2026-12-06）。模型判组要看「这页讲了什么」，只有标题不够：
     * 一张「包装清单」写着 45W 快充，光看标题认不出它属于哪台机器。
     * 默认返回 `null`（测试与还没跑分析的场景），payload 里就不带 `points`。
     */
    private val loadPoints: (Material) -> PointsDoc? = { null },
    /** 取会话名，给模型一个「这个会话在聊什么」的锚；默认 `null` 就不带 `session_title`。 */
    private val sessionTitle: (String) -> String? = { null },
    /** 单次最多送多少页；超出的那批保持原归属，不参与本轮归组。 */
    private val maxPages: Int = 120,
    /**
     * 每页给模型看的行数（2026-12-08 从 24 放宽）：商品名/型号常在页面中段，
     * 只给前 24 行会把「包装清单」「规格参数」这类页判错组。50 行仍受 [maxPayloadChars] 总预算约束。
     */
    private val maxLines: Int = 50,
    private val lineChars: Int = 120,
    private val maxPayloadChars: Int = 120_000,
) : MaterialGrouper {

    private val rule = ProductGrouper(materials, groups)

    override suspend fun reassign(sessionId: String): GroupAssignment {
        val rows = materials.bySession(sessionId)
            .filter { it.state != MaterialStore.STATE_DELETED }
            .sortedBy { it.seq }
        if (rows.isEmpty()) return rule.assign(sessionId)

        // ① 现有分组读一次。对照表复用 CrossGroupTable，不在这里另写一套维度映射。
        val existing = groups.load(sessionId)
        val table = runCatching { CrossGroupTable(materials, groups, loadPoints).build(sessionId) }
            .getOrNull()

        val batch = ArrayList<Material>(minOf(rows.size, maxPages))
        val prepared = ArrayList<JSONObject>(minOf(rows.size, maxPages))
        var chars = 0
        for (row in rows) {
            if (batch.size >= maxPages) break
            val page = pageOf(row)
            val length = page.toString().length
            if (batch.isNotEmpty() && chars + length > maxPayloadChars) break
            chars += length
            batch += row
            prepared += page
        }

        // 骨架旁证（2026-12-17）：同一 App 的详情页被截成半屏时，正文只剩推荐轮播，
        // 模型认不出这页是谁。这里补一条代码算的证据——「本页 view id 几乎全被某页包含」，
        // 交模型自己判（红线：规则给证据，模型给结论）。只对整批算一次，不影响选中顺序。
        val anchors = batch.associate { it.materialId to runCatching { materials.anchorsOf(it) }.getOrDefault(emptySet()) }
        val pages = JSONArray()
        batch.forEachIndexed { index, row ->
            val page = prepared[index]
            containerOf(row.materialId, anchors)?.let { page.put("layout_container", it) }
            pages.put(page)
        }

        val payload = JSONObject().put("pages", pages)
        // ④ 会话名：标题常常就是这单交易在买什么（「手机」「相机」），比任何单页都稳。
        sessionTitle(sessionId)?.trim()?.takeIf { it.isNotEmpty() }?.let {
            payload.put("session_title", it)
        }
        // ③ 表里一格 PRESENT 都没有就不发——第一次分组时全空，发了也是噪声。
        if (existing.isNotEmpty()) {
            existingPayload(rows, table)?.let { payload.put("existing_groups", it) }
        }

        val body = payload.toString()
        outboundCheck?.invoke(body)

        val raw = client.groupMaterials(body, prompts.grouping())
        val plan = GroupingOutput.parse(raw, batch.map { it.materialId }.toSet())
        if (plan.isEmpty && plan.ungrouped.isEmpty()) {
            throw EngineFailure(ErrorCode.SCHEMA_INVALID, "分组结果为空：模型没有给出任何分组")
        }
        return rule.applyPlan(sessionId, plan)
    }

    /**
     * 已有分组 + 六维对照表。
     *
     * 只在**表里至少一格有值**时给：第一次分组时六格全是 `ABSENT` / `UNANALYZED`，
     * 发一张全空的表只会让模型多读几十行噪声（用户 2026-12-06 的口径）。
     * 每格取 `value`，缺项写 `null`——`ABSENT` 与 `UNANALYZED` 在判组上下文里不用区分，
     * 判组只需要知道「这一格现在有没有可用的值」。
     */
    private fun existingPayload(rows: List<Material>, table: GroupTable?): JSONArray? {
        if (table == null || table.groupKeys.isEmpty()) return null
        val hasValue = table.rows.any { row -> row.cells.any { it.status == CellStatus.PRESENT } }
        if (!hasValue) return null

        val byGroup = rows.filter { !it.productKey.isNullOrBlank() }.groupBy { it.productKey!! }
        val array = JSONArray()
        table.groupKeys.forEachIndexed { index, key ->
            val members = byGroup[key].orEmpty().sortedBy { it.seq }
            if (members.isEmpty()) return@forEachIndexed
            val cells = JSONObject()
            table.rows.forEach { row -> cells.put(row.dim, row.cells[index].value ?: JSONObject.NULL) }
            array.put(
                JSONObject()
                    .put("group_key", key)
                    .put("name", table.titles.getOrNull(index).orEmpty())
                    .put("materials", JSONArray(members.map { it.materialId }))
                    .put("table", cells),
            )
        }
        return if (array.length() == 0) null else array
    }

    /** 一页给模型看的东西：材料号 + 抽到的标题 + 正文前若干行（去空、去重、截断）+ 已抽到的点。 */
    private suspend fun pageOf(row: Material): JSONObject {
        val lines = runCatching { linesOf(row) }.getOrDefault(emptyList())
            .asSequence()
            .map { it.replace(WHITESPACE, " ").trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(maxLines)
            .map { if (it.length > lineChars) it.take(lineChars) else it }
            .toList()
        val points = runCatching { loadPoints(row) }
            .getOrNull()
            ?.points
            .orEmpty()
            .mapNotNull { pointPayload(it) }
        return JSONObject()
            .put("material_id", row.materialId)
            .put("title", materials.titleOf(row) ?: JSONObject.NULL)
            .put("page", JSONArray(lines))
            .put("points", JSONArray(points))
    }

    /**
     * 判组只关心「这一页确认到了什么」，不需要坐标与 quote——给了反而让 payload 多出几十行。
     * `value_raw` 为空（`MISSING` 那些）不占位，免得模型把"没抽到"当成"这一页在说这件事"。
     */
    private fun pointPayload(point: Point): JSONObject? {
        val value = point.valueRaw?.replace(WHITESPACE, " ")?.trim().orEmpty()
        if (value.isEmpty()) return null
        return JSONObject()
            .put("dim", point.dim)
            .put("value", if (value.length > lineChars) value.take(lineChars) else value)
    }

    /**
     * 这一页的读屏骨架是否几乎全被另一页包含（≥ [CONTAINER_COVERAGE]），且那一页节点明显更多。
     *
     * 只解决一件事：详情页被截成半屏时（正文只剩推荐轮播、底栏还在），让模型知道
     * 「本页和那一页是同一个 App 的同一模板，只是那一页有正文」。**它不是归组依据**——
     * 同一模板可能装着不同商品（2026-12-17 实测：京东跨商品页的锚点重合度最高到 0.96），
     * 所以只报 `material_id` 与覆盖率，判不判同商品仍由模型定（红线：规则给证据、模型给结论）。
     *
     * 同分时取节点更多的、再取 id 更小的，保证同一批输入两次跑出来 payload 一样。
     */
    private fun containerOf(id: String, anchors: Map<String, Set<String>>): JSONObject? {
        val own = anchors[id].orEmpty()
        if (own.size < MIN_ANCHOR_COUNT) return null
        val best = anchors.entries
            .asSequence()
            .filter { (otherId, other) -> otherId != id && other.size >= own.size * CONTAINER_GROWTH }
            .map { (otherId, other) ->
                Triple(otherId, other.size, own.count { it in other }.toDouble() / own.size)
            }
            .filter { it.third >= CONTAINER_COVERAGE }
            .sortedWith(
                compareByDescending<Triple<String, Int, Double>> { it.third }
                    .thenByDescending { it.second }
                    .thenBy { it.first },
            )
            .firstOrNull()
            ?: return null
        return JSONObject()
            .put("material_id", best.first)
            .put("coverage", (best.third * 100).roundToInt() / 100.0)
    }

    private companion object {
        val WHITESPACE = Regex("\\s+")

        /** 少于此节点数的页算「没骨架」，不报旁证（图片、弹窗只有几个 id）。 */
        const val MIN_ANCHOR_COUNT = 20

        /** 本页 view id 被另一页覆盖到这个比例，才算「同一模板的另一屏」。 */
        const val CONTAINER_COVERAGE = 0.95

        /** 另一页节点数至少是本页的这么多倍，才说明它「有正文」。 */
        const val CONTAINER_GROWTH = 1.5
    }
}
