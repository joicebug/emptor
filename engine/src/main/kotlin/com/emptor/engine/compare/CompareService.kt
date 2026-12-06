package com.emptor.engine.compare

import com.emptor.engine.analyze.ModelClient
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
) {

    private val findingsStore = FindingsStore(materialsDir)
    private val store = ConfirmPointsStore(materialsDir)

    suspend fun compare(sessionId: String, preserveUnmatched: Boolean = false): CompareResult {
        val active = findingsStore.load(sessionId).filter { it.state == Finding.ACTIVE }
        if (active.isEmpty()) return CompareResult(sessionId, emptyList(), emptyList())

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
            val (sanitized, ruleRejections) = rules.sanitize(drafts, allowed)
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
        store.save(sessionId, emptyList(), completeRound = true)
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
                groupKey = d.anchors.firstNotNullOfOrNull { groupOf(it.materialId) },
                // 锚点全落在未归类材料上时，这条点没有分组约束——必须让 A 显式标出来。
                scope = if (d.anchors.all { groupOf(it.materialId).isNullOrEmpty() }) {
                    ConfirmedPoint.SCOPE_UNGROUPED
                } else {
                    ConfirmedPoint.SCOPE_IN_GROUP
                },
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
    }
}
