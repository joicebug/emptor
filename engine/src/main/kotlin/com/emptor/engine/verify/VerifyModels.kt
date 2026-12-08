package com.emptor.engine.verify

import com.emptor.engine.analyze.PointsDoc
import org.json.JSONArray
import org.json.JSONObject

/**
 * ④ 查证的中转结构。
 *
 * 谁产出：模型按 `prompts/verify.md` 出 `candidates`（只有线索）。
 * 谁消费：[Verifier] 拿程序能判的部分逐条复核，过了才变成 [Finding]。
 *
 * 契约状态：`verify_input` / `candidates` 目前都是 D 内部结构（见 `docs/plan/待决问题.md` P13），
 * 不写进 `contracts/schemas/`——B 的提示词一改结构，先改这里，等稳定了再升契约。
 */
data class WebSource(
    val url: String,
    val fetchedAt: Long,
    val snapshotSha256: String?,
    val status: String,
    val text: String?,
) {

    fun toJson(): JSONObject = JSONObject().apply {
        put("url", url)
        put("fetched_at", fetchedAt)
        put("snapshot_sha256", snapshotSha256 ?: JSONObject.NULL)
        put("status", status)
        put("text", text ?: "")
    }

    companion object {
        const val OK = "OK"
        const val EMPTY = "EMPTY"
        const val FAILED = "FAILED"

        fun parse(o: JSONObject): WebSource = WebSource(
            url = o.optString("url", ""),
            fetchedAt = o.optLong("fetched_at", 0L),
            snapshotSha256 = o.optString("snapshot_sha256", "").takeIf { it.isNotBlank() },
            status = o.optString("status", FAILED),
            text = if (o.isNull("text")) null else o.optString("text", ""),
        )

        fun parseList(arr: JSONArray?): List<WebSource> =
            (0 until (arr?.length() ?: 0)).map { parse(arr!!.getJSONObject(it)) }
    }
}

/** 一条出处。`kind` 只有这两种，与 `finding.schema.json` 的 `$defs` 对齐。 */
sealed interface Ref {
    val quote: String
}

data class MaterialRef(
    val materialId: String,
    override val quote: String,
    val box: List<Double>?,
) : Ref {
    fun toJson(): JSONObject = JSONObject().apply {
        put("kind", "material")
        put("material_id", materialId)
        put("quote", quote)
        put("box", box?.let { JSONArray(it) } ?: JSONObject.NULL)
    }
}

data class WebRef(
    val url: String,
    val fetchedAt: Long,
    val snapshotSha256: String,
    override val quote: String,
) : Ref {
    fun toJson(): JSONObject = JSONObject().apply {
        put("kind", "web")
        put("url", url)
        put("fetched_at", fetchedAt)
        put("snapshot_sha256", snapshotSha256)
        put("quote", quote)
    }
}

/** 模型给的「候选」：type 只是建议标签，过不了校验就整条作废。 */
data class Candidate(
    val type: String,
    val statement: String,
    val impact: String,
    val grade: String,
    val refs: List<Ref>,
) {
    companion object {

        /** 解析 `{"candidates":[…]}`；结构不对抛 [IllegalArgumentException]，由调用方决定要不要重试。 */
        fun parseArray(raw: String): List<Candidate> {
            val root = JSONObject(raw)
            val arr = root.optJSONArray("candidates")
                ?: throw IllegalArgumentException("缺少 candidates 数组")
            return (0 until arr.length()).map { parseOne(arr.getJSONObject(it)) }
        }

        private fun parseOne(o: JSONObject): Candidate {
            val refsArr = o.optJSONArray("refs") ?: JSONArray()
            val refs = (0 until refsArr.length()).map { i ->
                val r = refsArr.getJSONObject(i)
                when (r.optString("kind")) {
                    "material" -> MaterialRef(
                        materialId = r.optString("material_id", ""),
                        quote = r.optString("quote", ""),
                        box = r.optJSONArray("box")?.let { a -> (0 until a.length()).map { a.getDouble(it) } },
                    )

                    "web" -> WebRef(
                        url = r.optString("url", ""),
                        fetchedAt = r.optLong("fetched_at", 0L),
                        snapshotSha256 = r.optString("snapshot_sha256", ""),
                        quote = r.optString("quote", ""),
                    )

                    else -> throw IllegalArgumentException("未知 ref.kind：${r.optString("kind")}")
                }
            }
            return Candidate(
                type = o.optString("type", ""),
                statement = o.optString("statement", ""),
                impact = o.optString("impact", ""),
                grade = o.optString("grade", ""),
                refs = refs,
            )
        }
    }
}

/** 校验通过后交给 ⑤ 的结论（`contracts/schemas/finding.schema.json` 1.0，D 内部结构）。 */
data class Finding(
    val findingId: String,
    val sessionId: String,
    val version: Int,
    val type: String,
    val statement: String,
    val impact: String,
    val state: String = ACTIVE,
    val refs: List<Ref>,
    val carriedFrom: String? = null,
) {

    fun toJson(): JSONObject = JSONObject().apply {
        put("finding_id", findingId)
        put("session_id", sessionId)
        put("version", version)
        put("type", type)
        put("statement", statement)
        put("impact", impact)
        put("state", state)
        put("refs", JSONArray(refs.map { if (it is MaterialRef) it.toJson() else (it as WebRef).toJson() }))
        if (carriedFrom != null) put("carried_from", carriedFrom)
    }

    companion object {
        const val ACTIVE = "ACTIVE"
        const val SUPERSEDED = "SUPERSEDED"
        const val EXCLUDED = "EXCLUDED"

        fun id(seq: Int): String = "fd_%04d".format(seq)
    }
}

/** 一条被丢掉的候选。丢弃必须留痕：`rejected_ref` 计数进会话统计，不是静默吞掉。 */
data class Rejection(
    val reason: String,
    val statement: String,
    val detail: String,
)

/**
 * 降级线索里的一条引用：模型当时想引用哪份材料的哪句话，或哪一个网页。
 *
 * 为什么不直接放 [Ref]：`MaterialRef`/`WebRef` 带着 box、快照哈希这些 D 自己填的字段，
 * 而线索的用途只有一个——让用户点过去自己看原文。多余的字段反而会让人以为它「已验证」。
 */
data class LeadRef(
    val materialId: String = "",
    val quote: String = "",
    val url: String = "",
) {
    fun toJson(): JSONObject = JSONObject().apply {
        if (materialId.isNotEmpty()) put("material_id", materialId)
        if (quote.isNotEmpty()) put("quote", quote)
        if (url.isNotEmpty()) put("url", url)
    }
}

/**
 * 「候选说得像真的，但出处对不上」的降级线索（L 类，2026-12-07）。
 *
 * 它和 [Finding] 的关系：Finding 是「已核实」，Lead 是「未核实、需要用户自己看」。
 * **两者绝不能混**——Lead 不进 findings.json、不进 ⑤ 的减法、不计入 `verifiedComplete`，
 * 否则「待办为 0」会变成「都核完了」，那是比跨商品误报更贵的错。
 */
data class UnverifiedLead(
    val leadId: String,
    val sessionId: String,
    val verifyRunId: String,
    /** [KIND_SPEC]：材料内引文对不上；[KIND_WEB]：网页引文对不上。 */
    val kind: String,
    /** 两类引文缺失现在都按 [SOFT] 处理：抽取会截断/改标点，硬判「编造」会误伤真实候选。 */
    val hard: String,
    val reason: String,
    val claimedType: String,
    val statement: String,
    val impact: String,
    val refs: List<LeadRef>,
    val detail: String,
    /** 分组上下文：`IN_GROUP` / `UNGROUPED` / `CROSS_GROUP`（跨组只作背景，默认折叠）。 */
    val scope: String = SCOPE_IN_GROUP,
    val groupKeys: List<String> = emptyList(),
    val createdAt: Long = 0,
) {
    val crossGroup: Boolean get() = scope == SCOPE_CROSS_GROUP

    fun toJson(): JSONObject = JSONObject().apply {
        put("lead_id", leadId)
        put("verify_run_id", verifyRunId)
        put("kind", kind)
        put("hard", hard)
        put("reason", reason)
        put("claimed_type", claimedType)
        put("statement", statement)
        put("impact", impact)
        put("refs", JSONArray(refs.map { it.toJson() }))
        put("detail", detail)
        put("scope", scope)
        put("group_keys", JSONArray(groupKeys))
        put("created_at", createdAt)
    }

    companion object {
        const val KIND_SPEC = "SPEC"
        const val KIND_WEB = "WEB"
        const val HARD = "HARD"
        const val SOFT = "SOFT"

        const val SCOPE_IN_GROUP = "IN_GROUP"
        const val SCOPE_UNGROUPED = "UNGROUPED"
        const val SCOPE_CROSS_GROUP = "CROSS_GROUP"

        fun id(seq: Int): String = "ld_%04d".format(seq)
    }
}

data class VerifyResult(
    val findings: List<Finding>,
    val rejections: List<Rejection>,
    val rejectedRefs: Int,
    /** ③ 还没出点的材料：不是「没问题」，是「还没看」。 */
    val skipped: List<String> = emptyList(),
    /** 降级线索：引文对不上原文的候选。不进 findings，不计入「已核实」。 */
    val leads: List<UnverifiedLead> = emptyList(),
    /** 降级线索涉及的引用条数：与 `rejectedRefs` 分开，免得把「未核实」说成「丢弃」。 */
    val unverifiedRefs: Int = 0,
    /** 全局提示（不属于任何材料），如「线索写盘失败」。Pipeline 会并进 JobStatus.notices。 */
    val notices: List<String> = emptyList(),
) {
    val kept: Int get() = findings.size
    val dropped: Int get() = rejections.size
}

/** ④ 的输入（`verify.md` §2 的 `verify_input`）。 */
object VerifyPayload {

    fun build(
        sessionId: String,
        groups: List<Pair<com.emptor.engine.store.Material, PointsDoc?>>,
        sources: List<WebSource>,
        sessionTitle: String? = null,
        table: com.emptor.engine.api.GroupTable? = null,
    ): JSONObject = JSONObject().apply {
        put("session_id", sessionId)
        // ④ 的模型原先只知道「几份材料」，不知道「这单在比几个商品」——「手机」会话因此
        // 把 iPhone 5771 和 iPad 3999 当成同一商品的两处报价，让用户「先别付款」。
        // 加上会话名与分组表，跨商品误报在源头上就少了一类。
        if (!sessionTitle.isNullOrBlank()) put("session_title", sessionTitle)
        if (table != null && table.titles.isNotEmpty()) {
            put("session_groups", JSONArray(table.groupKeys.mapIndexed { index, key ->
                JSONObject().apply {
                    put("group_key", key)
                    put("title", table.titles.getOrNull(index) ?: "")
                    // 只给已确认的格子：未分析和没写都不进这里，免得模型把「没写」当事实。
                    put("known", JSONObject().apply {
                        for (row in table.rows) {
                            val cell = row.cells.getOrNull(index) ?: continue
                            if (cell.status == com.emptor.engine.api.CellStatus.PRESENT) {
                                cell.value?.let { put(row.dim, it) }
                            }
                        }
                    })
                }
            }))
        }
        put("groups", JSONArray(groups.map { (material, points) ->
            JSONObject().apply {
                put("material_id", material.materialId)
                // 同一 product_key 才算同一个商品；空串表示没归组（过渡期仍按老逻辑互相可比）
                put("product_key", material.productKey ?: "")
                put("page_kind", points?.pageKind ?: JSONObject.NULL)
                // B04：④ 判矛盾时要看「这话是谁说的」——USER_NOTE 不能当对方承诺
                put("provenance", material.provenance)
                // ④ 只该拿「可被第三方核对」的点：UNVERIFIABLE / MISSING / NONE 不是证据，
                // 混进 payload 会让模型把用户说明或空缺当成对方承诺（B02 联调）。
                put("points", points?.toJson()?.optJSONArray("points")?.let { all ->
                    JSONArray().apply {
                        for (i in 0 until all.length()) {
                            val point = all.optJSONObject(i) ?: continue
                            if (point.optString("state") == "VALUE") put(point)
                        }
                    }
                } ?: JSONArray())
                // P84：把「OCR 都读不清」的段落一起带给 ④。它不能当证据，但能解释
                // 「为什么这份材料没有某条信息」——否则模型会把看不清误判成对方没写。
                put("unreadable", points?.toJson()?.optJSONArray("unreadable") ?: JSONArray())
            }
        }))
        put("sources", JSONArray(sources.map { it.toJson() }))
    }
}