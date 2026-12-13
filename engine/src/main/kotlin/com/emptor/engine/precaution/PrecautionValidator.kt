package com.emptor.engine.precaution

import com.emptor.engine.api.Precaution
import com.emptor.engine.api.PrecautionCheck
import com.emptor.engine.api.PrecautionExtraCheck
import com.emptor.engine.api.PrecautionSource
import com.emptor.engine.verify.CitationValidator

/**
 * Precaution 的结构判官：**只判结构与出处，不改内容、不调模型**。
 *
 * 为什么需要它：`precaution.schema.json` 只能约束形状，管不了这几件事——
 * - 模型回包的组是不是本会话真有的组（编一个 `group_key` 也会过 schema）；
 * - 每个会话级维度在每组里是不是都有一条 check（少一条不会报格式错，但界面上会缺项）；
 * - `PRESENT` 的 `quote` 是不是真的落在该材料已抽到的原文里；
 * - `ABSENT` 有没有偷偷带出处（拿别处的证据冒充「没写」）。
 *
 * 调用方式（见 `docs/plan/Precaution_B分支待修清单.md` §四）：D 在 `assemble` 之后调一次，
 * **失败只记 `failures`，不阻塞 ⑤ 主链路、不重新调模型**——提示层是加分项，不能因为它把核对拖死。
 *
 * 长度上限取 `prompts/insight.md` §2 的口径（`name` ≤ 10 字、`ask` ≤ 40 字），不是 schema 的 30/80。
 */
class PrecautionValidator(
    private val citations: CitationValidator = CitationValidator(),
) {

    /**
     * @param knownGroupKeys 本会话已经存在的商品组（`groups.audit` 的 key 集合）；不在里面的组直接判错。
     * @param quotesOf 某材料已抽到的原文片段（points 的 quote）。
     * @param kindOf 材料形态（IMAGE / TEXT / A11Y_TREE），用于判 `TEXT` 不许带坐标。
     */
    fun validate(
        precaution: Precaution,
        knownGroupKeys: Set<String>,
        quotesOf: (materialId: String) -> List<String>,
        kindOf: (materialId: String) -> String?,
    ): List<String> {
        val errors = ArrayList<String>()
        val dims = precaution.sessionDimensions

        if (dims.size !in 3..5) errors += "会话级 dimensions 必须是 3–5 条，实际 ${dims.size}"
        if (dims.map { it.dimId }.toSet().size != dims.size) errors += "dim_id 有重复"
        if (dims.map { it.name }.toSet().size != dims.size) errors += "parameters 有重名"
        dims.forEach { d ->
            if (d.dimId.isBlank()) errors += "dimension 的 dim_id 为空"
            if (d.name.length > 10) errors += "${d.dimId}: name 超过 10 字（insight §2）——${d.name}"
            if (d.why.isBlank()) errors += "${d.dimId}: why 必填"
            if (d.why.length > 200) errors += "${d.dimId}: why 超过 200 字"
            d.ask?.let { if (it.length > 40) errors += "${d.dimId}: ask 超过 40 字（insight §2）" }
            errors += validateSource(d.dimId, d.source)
        }

        if (precaution.groups.isEmpty()) errors += "groups 为空"
        if (precaution.groups.size > 8) errors += "groups 超过 8 个"

        val dimIds = dims.map { it.dimId }
        precaution.groups.forEach { g ->
            if (g.groupKey !in knownGroupKeys) {
                errors += "未知 group_key：${g.groupKey}（不在本会话已有分组里）"
                return@forEach
            }
            if (g.product.title.isBlank()) errors += "${g.groupKey}: product.title 为空"

            val seen = HashSet<String>()
            g.checks.forEach { c ->
                if (c.dimId !in dimIds) {
                    errors += "${g.groupKey}: check 引用了不存在的 dim_id ${c.dimId}"
                    return@forEach
                }
                if (!seen.add(c.dimId)) errors += "${g.groupKey}: ${c.dimId} 重复出现"
                errors += validateCheck(g.groupKey, c, quotesOf, kindOf)
            }
            val missing = dimIds - seen
            if (missing.isNotEmpty()) {
                errors += "${g.groupKey}: 缺少 ${missing.joinToString("、")} 的 check（每个维度每组都要有一条）"
            }

            g.extraChecks.forEachIndexed { i, e ->
                if (i >= 2) errors += "${g.groupKey}: extra_checks 最多 2 条"
                errors += validateExtra(g.groupKey, e, quotesOf, kindOf)
            }
        }
        return errors
    }

    private fun validateSource(where: String, s: PrecautionSource?): List<String> {
        if (s == null) return listOf("$where: source 缺失")
        val out = ArrayList<String>()
        if (s.kind !in KINDS) {
            out += "$where: source.kind 非法：${s.kind}"
            return out
        }
        when (s.kind) {
            SEARCHED -> {
                if (s.tier == null || s.tier !in TIERS) out += "$where: SEARCHED 必须有 tier"
                if (s.url.isNullOrBlank()) out += "$where: SEARCHED 必须有 url"
                if (s.quote.isNullOrBlank()) out += "$where: SEARCHED 必须有 quote"
            }
            UNVERIFIED -> if (s.url.isNullOrBlank()) out += "$where: UNVERIFIED 必须有 url"
        }
        return out
    }

    private fun validateCheck(
        groupKey: String,
        c: PrecautionCheck,
        quotesOf: (String) -> List<String>,
        kindOf: (String) -> String?,
    ): List<String> {
        val where = "$groupKey/${c.dimId}"
        val out = ArrayList<String>()
        if (c.status !in STATUSES) {
            out += "$where: status 非法：${c.status}"
            return out
        }
        when (c.status) {
            PRESENT -> out += validatePresent(where, c.materialId, c.quote, c.box, quotesOf, kindOf)
            ABSENT -> if (c.materialId != null || c.quote != null || c.box != null) {
                out += "$where: ABSENT 不许带 material_id / quote / box"
            }
            UNVERIFIABLE -> if (c.issue.isNullOrBlank() && c.quote.isNullOrBlank()) {
                out += "$where: UNVERIFIABLE 至少要说清为什么核不了（issue 或 quote）"
            }
        }
        c.requirement?.let { r ->
            if (r.metric.isBlank() || r.requiredValue.isBlank()) {
                out += "$where: requirement 的 metric / required_value 必填"
            }
            if (r.verdict !in VERDICTS) out += "$where: requirement.verdict 非法：${r.verdict}"
            if (r.verdict != "UNKNOWN" && r.actualNum == null) {
                out += "$where: verdict=${r.verdict} 时必须有 actual_num"
            }
        }
        return out
    }

    private fun validateExtra(
        groupKey: String,
        e: PrecautionExtraCheck,
        quotesOf: (String) -> List<String>,
        kindOf: (String) -> String?,
    ): List<String> {
        val where = "$groupKey/extra「${e.name}」"
        val out = ArrayList<String>()
        if (e.name.isBlank()) out += "$where: name 为空"
        if (e.name.length > 10) out += "$where: name 超过 10 字"
        if (e.status !in STATUSES) {
            out += "$where: status 非法：${e.status}"
            return out
        }
        if (e.status == PRESENT) {
            out += validatePresent(where, e.materialId, e.quote, e.box, quotesOf, kindOf)
        }
        out += validateSource(where, e.source)
        return out
    }

    private fun validatePresent(
        where: String,
        materialId: String?,
        quote: String?,
        box: List<Double>?,
        quotesOf: (String) -> List<String>,
        kindOf: (String) -> String?,
    ): List<String> {
        val out = ArrayList<String>()
        if (materialId.isNullOrBlank() || quote.isNullOrBlank()) {
            return listOf("$where: PRESENT 必须带 material_id 与 quote")
        }
        if (!citations.quoteExists(quote, quotesOf(materialId))) {
            out += "$where: quote 在该材料已抽到的原文里找不到——$quote"
        }
        if (kindOf(materialId) == "TEXT" && box != null) {
            out += "$where: TEXT 材料的 box 必须为 null"
        }
        box?.let { b ->
            when {
                b.size != 4 -> out += "$where: box 必须是 4 个数"
                b.any { it < 0.0 || it > 100.0 } -> out += "$where: box 超出 0–100"
                b[2] <= b[0] || b[3] <= b[1] -> out += "$where: box 面积必须大于 0"
            }
        }
        return out
    }

    private companion object {
        const val PRESENT = "PRESENT"
        const val ABSENT = "ABSENT"
        const val UNVERIFIABLE = "UNVERIFIABLE"
        val STATUSES = setOf(PRESENT, ABSENT, UNVERIFIABLE)

        const val SEARCHED = "SEARCHED"
        const val UNVERIFIED = "UNVERIFIED"
        val KINDS = setOf("COMMON", SEARCHED, UNVERIFIED)
        val TIERS = setOf("OFFICIAL", "THIRD_PARTY")

        val VERDICTS = setOf("MEETS", "BELOW", "UNKNOWN")
    }
}
