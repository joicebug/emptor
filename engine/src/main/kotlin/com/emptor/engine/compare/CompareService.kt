package com.emptor.engine.compare

import com.emptor.engine.analyze.ModelClient
import com.emptor.engine.api.CellStatus
import com.emptor.engine.api.GroupTable
import com.emptor.engine.analyze.ModelOutput
import com.emptor.engine.analyze.PromptRepository
import com.emptor.engine.verify.FindingsStore
import com.emptor.engine.verify.MaterialRef
import com.emptor.engine.verify.Finding
import com.emptor.engine.store.EngineFailure
import com.emptor.engine.store.ErrorCode
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * ⑤ 的编排：④ 的 findings → 提示词 → 模型做减法 → 判官复核 → 落盘 → 首屏摘要。
 *
 * 三条纪律：
 * 1. **只拿 ACTIVE 的 findings**：`SUPERSEDED` 是上一轮的、`EXCLUDED` 是撤掉的，都不该再变成问题。
 * 2. **锚点必须来自 ④ 的 refs**：模型只许挑、不许编；编了就整条丢（[ConfirmRules] 判）。
 * 3. **没有 findings 就是 EMPTY**，不是错误——用户可能刚送完料，链路还没跑完。
 *
 * 画像（`profile`）**恒为冷启动**：这个功能要保留，但得有真实使用数据才有信号（队长 2026-11-18）。
 * 接法只换 [ProfileSource] 实现，[CompareService] 与契约都不用动。
 */
class CompareService(
    private val materialsDir: File,
    private val client: ModelClient?,
    private val prompts: PromptRepository,
    private val rules: ConfirmRules,
    private val profiles: ProfileSource = ProfileSource.COLD_START_SOURCE,
    /** 场景只有三种；判不出来按 `UNKNOWN`，提示词会退回个人卖家口径。 */
    private val scene: String = SCENE_UNKNOWN,
    private val attempts: Int = 2,
    /**
     * 材料 → 所属商品组。
     *
     * 模型可能写「A 比 B 便宜」却只引用 A 的材料，锚点全同组也挡不住；但**锚点跨组**
     * 是明确错误（一条结论不能横跨两个商品），这里直接拒绝并记 rejection。
     */
    private val groupOf: (String) -> String? = { null },
    /**
     * E-03：会话的分组表。用来找「整组都没写」的维度，补一条规则确认点。
     * 拿不到表（还没归组、或老会话）就补不了，静默跳过——不能猜。
     */
    private val tableOf: (String) -> GroupTable? = { null },
) {

    private val findingsStore = FindingsStore(materialsDir)
    private val store = ConfirmPointsStore(materialsDir)

    suspend fun compare(sessionId: String, preserveUnmatched: Boolean = false): CompareResult {
        val active = findingsStore.load(sessionId).filter { it.state == Finding.ACTIVE }
        if (active.isEmpty()) {
            // E-03：没有 findings 不等于没事可做——六维表里「整组都没写」的维度仍要补缺席点。
            // 这类轮次不调模型（没有结论可对照），只走规则，避免白白多一次付费调用。
            val drafts = absenceDrafts(sessionId)
            return if (drafts.isEmpty()) {
                CompareResult(sessionId, emptyList(), emptyList())
            } else {
                save(sessionId, drafts, emptyList(), preserveUnmatched = false)
            }
        }

        val payload = buildPayload(sessionId, active)
        val allowed = allowedRefs(active)
        val prompt = prompts.confirmPoints()
        var lastProblem = ""

        for (attempt in 1..attempts) {
            val raw = checkNotNull(client).confirmPoints(payload, prompt)
            val json = ModelOutput.extractJsonObject(raw)
            if (json == null) {
                lastProblem = "第 $attempt 次：输出里找不到 JSON 对象"
                continue
            }
            val drafts = runCatching { parseDrafts(json) }.getOrNull()
            if (drafts == null) {
                lastProblem = "第 $attempt 次：confirm_points 结构无法解析"
                continue
            }
            // E-01：白名单按 (材料, 引文, 坐标) 三元组比对，模型不给坐标就匹配不上，
            // 所以必须先补 box、再判官——顺序反了会把「坐标缺失」误判成「编造锚点」。
            // E-03：模型漏掉的「整组都没写」的维度，由规则补一条草稿——否则一轮跑完可能 0 产出。
            val candidates = fillBoxes(drafts + absenceDrafts(sessionId), active)
            val (sanitized, ruleRejections) = rules.sanitize(candidates, allowed)
            val (kept, crossRejections) = keepSameGroupAnchor(sanitized)
            val rejections = ruleRejections + crossRejections
            // 候选全被判官丢了不是格式问题，重试同样的输入也是同样结果，直接认
            return save(sessionId, kept, rejections, preserveUnmatched || rejections.isNotEmpty())
        }

        throw EngineFailure(
            ErrorCode.SCHEMA_INVALID,
            "模型输出不合 confirm_points 结构（已试 $attempts 次）：$lastProblem",
        )
    }

    /** Clear only pending points after an independently verified, complete round with zero findings. */
    fun resolveEmptyRound(sessionId: String) {
        // 只清「这轮没再出现」的模型待办。RULE_ABSENT 是六维表推出来的缺席项，
        // 不是这轮模型漏掉的，清掉会让 E-03 刚补的线索下一轮就消失。
        val kept = store.load(sessionId).filter { it.source == ConfirmedPoint.SOURCE_RULE_ABSENT }
        store.save(sessionId, kept, completeRound = true)
    }

    /** 首屏摘要：直接读盘上的点，不重新调模型。 */
    fun summary(sessionId: String) = SummaryBuilder.build(sessionId, store.load(sessionId))

    fun points(sessionId: String): List<ConfirmedPoint> = store.load(sessionId)

    fun recordAction(pointId: String, status: String): ConfirmedPoint? {
        val sessionId = store.sessionOf(pointId) ?: return null
        return store.updateStatus(sessionId, pointId, status)
    }

    fun pointDetail(pointId: String): ConfirmedPoint? {
        val sessionId = store.sessionOf(pointId) ?: return null
        return store.load(sessionId).firstOrNull { it.pointId == pointId }
    }

    fun pointDetail(sessionId: String, pointId: String): ConfirmedPoint? =
        store.load(sessionId).firstOrNull { it.pointId == pointId }

    fun recordAction(sessionId: String, pointId: String, status: String): ConfirmedPoint? =
        store.updateStatus(sessionId, pointId, status)

    /**
     * 一条结论的锚点必须落在同一个商品组里。
     *
     * 只拒绝「锚点明确属于两个不同组」的候选；完全未归类的锚点不动（那是另一条口径，
     * 由 ④ 的 GroupScope 负责），免得一次改动把老会话全部变成「没有待确认」。
     */
    /**
     * E-01：把 ④ 已核实出处上的 box 补到确认点锚点上。
     *
     * 模型在 `confirm_points` 里极少给坐标（它只被要求给 quote），而 ④ 的 [MaterialRef]
     * 是从 `points.json` 带的真实坐标。按 `materialId + quote` 对齐后补进锚点，
     * 证据页才有位置可画；对不上就保持 null，A 会显示「无精确坐标」而不是乱画。
     */
    private fun fillBoxes(drafts: List<DraftPoint>, findings: List<Finding>): List<DraftPoint> {
        val refs = findings.flatMap { it.refs }
            .filterIsInstance<MaterialRef>()
            .filter { it.box != null }
        if (refs.isEmpty()) return drafts
        // E-01：模型重写的引文常只是空白/换行不同，精确匹配补不上坐标，A 就画不出框。
        // 先精确、再按「去掉所有空白」归一化匹配；都对不上就留 null，让 A 显示「没有坐标」。
        val exact = refs.associateBy({ it.materialId to it.quote }, { it.box!! })
        val loose = refs.groupBy { it.materialId to it.quote.filterNot { c -> c.isWhitespace() } }
            .mapValues { (_, list) -> list.first().box!! }
        return drafts.map { draft ->
            draft.copy(anchors = draft.anchors.map { anchor ->
                if (anchor.box != null) {
                    anchor
                } else {
                    val box = exact[anchor.materialId to anchor.quote]
                        ?: loose[anchor.materialId to anchor.quote.filterNot { c -> c.isWhitespace() }]
                    anchor.copy(box = box)
                }
            })
        }
    }

    private fun keepSameGroupAnchor(drafts: List<DraftPoint>): Pair<List<DraftPoint>, List<Rejection>> {
        if (drafts.isEmpty()) return drafts to emptyList()
        val kept = ArrayList<DraftPoint>(drafts.size)
        val rejected = ArrayList<Rejection>()
        for (draft in drafts) {
            val groups = draft.anchors.mapNotNull { anchor ->
                groupOf(anchor.materialId)?.takeIf { it.isNotBlank() }
            }.distinct()
            if (groups.size <= 1) {
                kept += draft
            } else {
                rejected += Rejection(draft.title, "CROSS_GROUP")
            }
        }
        return kept to rejected
    }

    /**
     * E-03：整组材料都没写的维度，补一条规则确认点。
     *
     * 只补三个关键维度（价格、运费、退换），且必须**组内所有材料都 ABSENT**——
     * 有一份写了就由模型正常判断，不重复补；有一份还没分析就不补，
     * 「没分析」不能说成「没写」（这正是 E03 要修的错）。
     *
     * 2026-12-09 去掉「保修」：它不是普适维度——食品、耗材、服务预付都没有保修这回事，
     * 补出来就是「肌酸粉被问保修还有多久」这种牛头不对马嘴的问法（Issue #23）。
     * 材料里真写了保修，模型抽点时仍会正常出点；只有在「材料没提」这一种情况下不再自动补。
     * 要做「按商品生成问题」得走 insight 层，不在这条规则里解决。
     */
    private fun absenceDrafts(sessionId: String): List<DraftPoint> {
        val table = tableOf(sessionId) ?: return emptyList()
        if (table.groupKeys.isEmpty()) return emptyList()
        val out = ArrayList<DraftPoint>()
        for ((index, groupKey) in table.groupKeys.withIndex()) {
            if (groupKey.isBlank()) continue
            val title = table.titles.getOrNull(index).orEmpty()
            for (spec in ABSENCE_SPECS) {
                val row = table.rows.firstOrNull { it.dim == spec.tableDim } ?: continue
                val cell = row.cells.getOrNull(index) ?: continue
                if (cell.status != CellStatus.ABSENT) continue
                out += DraftPoint(
                    title = "「$title」${spec.tail}",
                    dim = spec.dim,
                    risk = spec.risk,
                    severity = 3,
                    suggestion = spec.question,
                    anchors = emptyList(),
                    groupKey = groupKey,
                    source = ConfirmedPoint.SOURCE_RULE_ABSENT,
                )
            }
        }
        return out
    }

    private fun save(sessionId: String, kept: List<DraftPoint>, rejections: List<Rejection>, preserveUnmatched: Boolean): CompareResult {
        var seq = store.nextSeq(sessionId)
        val points = kept.map { d ->
            ConfirmedPoint(
                pointId = "cp_%04d".format(seq++),
                sessionId = sessionId,
                title = d.title.trim(),
                dim = d.dim,
                risk = d.risk,
                severity = d.severity,
                suggestion = d.suggestion.trim(),
                status = ConfirmPointsStore.STATUS_PENDING,
                anchors = d.anchors,
                // 这条点属于哪个商品：A 的「商品详情页」按它分组展示；跨组点在前面已经被拒。
                groupKey = d.groupKey ?: d.anchors.firstNotNullOfOrNull { groupOf(it.materialId) },
                // 规则缺席点属于某个具体商品，锚点为空不代表「未归类」；模型点的锚点
                // 全落在未归类材料上时才没有分组约束——必须让 A 显式标出来。
                scope = when {
                    d.groupKey != null -> ConfirmedPoint.SCOPE_IN_GROUP
                    d.anchors.all { groupOf(it.materialId).isNullOrEmpty() } -> ConfirmedPoint.SCOPE_UNGROUPED
                    else -> ConfirmedPoint.SCOPE_IN_GROUP
                },
                source = d.source,
            )
        }
        store.save(sessionId, points, preserveUnmatched = preserveUnmatched)
        // 回读盘上的结果：重跑时同一个问题会复用旧 `cp_` 号，返回新号会让 A 手上打开着的详情页跳空
        return CompareResult(sessionId, store.load(sessionId), rejections)
    }

    /** 只放 `verify_input` 里该有字段：模型不需要 `finding_id` / `version` / `state`。 */
    private fun buildPayload(sessionId: String, findings: List<Finding>): String {
        val signal = profiles.signals(sessionId)
        val profile = JSONObject().apply {
            put("top_dims", JSONArray(signal.topDims))
            put("skipped_dims", JSONArray(signal.skippedDims))
            put("wrong_dims", JSONArray(signal.wrongDims))
        }
        val items = findings.map { f ->
            JSONObject().apply {
                put("type", f.type)
                put("statement", f.statement)
                put("impact", f.impact)
                put("refs", JSONArray(f.refs.map { it.toPayloadJson() }))
            }
        }
        return JSONObject().apply {
            put("session_id", sessionId)
            put("findings", JSONArray(items))
            put("profile", profile)
            put("scene", scene)
        }.toString()
    }

    private fun com.emptor.engine.verify.Ref.toPayloadJson(): JSONObject = when (this) {
        is MaterialRef -> JSONObject().apply {
            put("kind", "material")
            put("material_id", materialId)
            put("quote", quote)
            put("box", box?.let { JSONArray(it) } ?: JSONObject.NULL)
        }
        is com.emptor.engine.verify.WebRef -> JSONObject().apply {
            put("kind", "web")
            put("url", url)
            put("quote", quote)
        }
    }

    /** ④ 校验过的出处集合：模型只能从这里挑锚点。 */
    private fun allowedRefs(findings: List<Finding>): Set<String> =
        findings.flatMap { it.refs }
            .filterIsInstance<MaterialRef>()
            .map { ConfirmRules.refKey(it.materialId, it.quote, it.box) }
            .toSet()

    private fun parseDrafts(json: String): List<DraftPoint> {
        val root = JSONObject(json)
        val arr = root.optJSONArray("confirm_points") ?: throw IllegalArgumentException("缺 confirm_points")
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val anchorsArr = o.optJSONArray("anchors") ?: JSONArray()
            val anchors = (0 until anchorsArr.length()).map { j ->
                val a = anchorsArr.getJSONObject(j)
                DraftAnchor(
                    materialId = a.optString("material_id", ""),
                    box = a.optJSONArray("box")?.let { b -> (0 until b.length()).map { b.getDouble(it) } },
                    quote = a.optString("quote", ""),
                )
            }
            DraftPoint(
                title = o.optString("title", ""),
                dim = o.optString("dim", ""),
                risk = o.optString("risk", ""),
                severity = o.optInt("severity", 0),
                suggestion = o.optString("suggestion", ""),
                anchors = anchors,
            )
        }
    }

    companion object {
        const val SCENE_UNKNOWN = "UNKNOWN"
        const val SCENE_INDIVIDUAL = "INDIVIDUAL"
        const val SCENE_MERCHANT = "MERCHANT"

        /**
         * E-03：只补这四个维度——它们缺了直接影响「能不能买」。
         *
         * `tableDim` 是分组表的六维（PRICE/SHIPPING/…），`dim` 是确认点自己的六维
         * （WHO/WHAT/COND/UNTIL/MONEY/BASIS）——两套枚举不能混用，混了会被判官当「维度不在枚举内」丢掉。
         */
        private data class AbsenceSpec(
            val tableDim: String,
            val dim: String,
            val risk: String,
            val tail: String,
            val question: String,
        )

        private val ABSENCE_SPECS = listOf(
            AbsenceSpec("PRICE", "MONEY", "MONEY", "的价格还没写", "这个商品的最终到手价是多少？"),
            AbsenceSpec("SHIPPING", "MONEY", "MONEY", "的运费还没写", "运费怎么算？包邮还是到付？"),
            AbsenceSpec("RETURNS", "COND", "REFUND", "的退换还没写", "退换货怎么规定的？几天内可以退？"),
        )
    }
}
