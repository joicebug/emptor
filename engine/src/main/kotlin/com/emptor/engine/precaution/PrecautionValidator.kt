package com.emptor.engine.precaution

import com.emptor.engine.verify.CitationValidator

/**
 * Precaution 的判官：**只看结构与出处，不看措辞**。
 *
 * 这里补的是 schema 管不了的那一半（与 `tools/check_contracts.py` 的 Precaution 段同口径）：
 * - `checks` 必须与会话级 `dimensions` 一一对应，缺一条、多一条都不行；
 * - `PRESENT` 必须带 `material_id + quote`，且 quote 是该材料已抽到的原文片段（严格子串）；
 * - `ABSENT` 不许带任何出处（不许拿别处的证据冒充「没写」）；
 * - `box` 只有坐标、不携带语义，但必须落在 0–100 且面积 > 0；`TEXT` 材料必须为 null。
 *
 * 通过 = 空列表；不通过 = 逐条错误原因，调用方按 `E_SCHEMA_INVALID` 处理。
 */
class PrecautionValidator(
    private val citations: CitationValidator = CitationValidator(),
) {

    fun validate(
        precaution: Precaution,
        /** 某个材料已抽到的原文片段（points 的 quote）；落不回这里就是编的。 */
        quotesOf: (materialId: String) -> List<String>,
        /** 材料形态：IMAGE / TEXT / A11Y_TREE；查不到返回 null。 */
        kindOf: (materialId: String) -> String?,
    ): List<String> {
        val errors = ArrayList<String>()
        val dims = precaution.dimensions

        if (dims.size !in 3..5) errors += "会话级 dimensions 必须是 3–5 条，实际 ${dims.size}"
        if (dims.map { it.name }.toSet().size != dims.size) errors += "dimensions 里有重名参数"
        dims.forEach { d ->
            if (d.name.length > 30) errors += "${d.dimId}: name 超过 30 字"
            if (d.why.isBlank()) errors += "${d.dimId}: why 必填（要说清为什么看它）"
            if (d.why.length > 200) errors += "${d.dimId}: why 超过 200 字"
            d.ask?.let { if (it.length > 80) errors += "${d.dimId}: ask 超过 80 字" }
            errors += validateSource(d.dimId, d.source)
        }

        if (precaution.groups.isEmpty()) errors += "groups 为空（至少 1 个商品组）"
        if (precaution.groups.size > 8) errors += "groups 超过 8 个"

        val dimIds = dims.map { it.dimId }
        precaution.groups.forEach { g ->
            val seen = ArrayList<String>()
            g.checks.forEach { c ->
                if (c.dimId !in dimIds) {
                    errors += "${g.groupKey}: check 引用了不存在的 dim_id ${c.dimId}"
                    return@forEach
                }
                if (c.dimId in seen) errors += "${g.groupKey}: ${c.dimId} 重复出现"
                seen += c.dimId
                errors += validateCheck(g.groupKey, c, quotesOf, kindOf)
            }
            val missing = dimIds - seen.toSet()
            if (missing.isNotEmpty()) {
                errors += "${g.groupKey}: 缺少 ${missing.joinToString("、")} 的 check（每个参数每组都要有一条）"
            }
            g.extraChecks.forEach { e ->
                if (e.name.isBlank()) errors += "${g.groupKey}: extra_check.name 为空"
                if (e.status !in PrecautionCheck.STATUSES) {
                    errors += "${g.groupKey}: extra_check「${e.name}」status 非法：${e.status}"
                }
                errors += validateSource("${g.groupKey}/${e.name}", e.source)
            }
        }
        return errors
    }

    private fun validateSource(where: String, s: PrecautionSource): List<String> {
        val out = ArrayList<String>()
        if (s.kind !in PrecautionSource.KINDS) {
            out += "$where: source.kind 非法：${s.kind}"
            return out
        }
        when (s.kind) {
            PrecautionSource.SEARCHED -> {
                if (s.tier == null || s.tier !in PrecautionSource.TIERS) out += "$where: SEARCHED 必须有 tier"
                if (s.url.isNullOrBlank()) out += "$where: SEARCHED 必须有 url"
                if (s.quote.isNullOrBlank()) out += "$where: SEARCHED 必须有 quote"
            }
            PrecautionSource.UNVERIFIED -> {
                if (s.url.isNullOrBlank()) out += "$where: UNVERIFIED 必须有 url"
            }
        }
        return out
    }

    private fun validateCheck(
        groupKey: String,
        c: PrecautionCheck,
        quotesOf: (String) -> List<String>,
        kindOf: (String) -> String?,
    ): List<String> {
        val out = ArrayList<String>()
        val where = "$groupKey/${c.dimId}"
        if (c.status !in PrecautionCheck.STATUSES) {
            out += "$where: status 非法：${c.status}"
            return out
        }
        when (c.status) {
            PrecautionCheck.PRESENT -> {
                val materialId = c.materialId
                val quote = c.quote
                if (materialId.isNullOrBlank() || quote.isNullOrBlank()) {
                    out += "$where: PRESENT 必须带 material_id 与 quote"
                } else {
                    if (!quotesOf(materialId).let { texts -> citations.quoteExists(quote, texts) }) {
                        out += "$where: quote 在该材料已抽到的原文里找不到——$quote"
                    }
                    if (kindOf(materialId) == "TEXT" && c.box != null) {
                        out += "$where: TEXT 材料的 box 必须为 null"
                    }
                    c.box?.let { box ->
                        if (box.size != 4) out += "$where: box 必须是 4 个数"
                        else if (box.any { it < 0.0 || it > 100.0 }) out += "$where: box 超出 0–100"
                        else if (box[2] <= box[0] || box[3] <= box[1]) out += "$where: box 面积必须大于 0"
                    }
                }
            }
            PrecautionCheck.ABSENT -> {
                if (c.materialId != null || c.quote != null || c.box != null) {
                    out += "$where: ABSENT 不许带 material_id / quote / box"
                }
            }
            PrecautionCheck.UNVERIFIABLE -> {
                if (c.issue.isNullOrBlank() && c.quote.isNullOrBlank()) {
                    out += "$where: UNVERIFIABLE 至少要说清为什么核不了（issue 或 quote）"
                }
            }
        }
        c.requirement?.let { r ->
            if (r.metric.isBlank() || r.requiredValue.isBlank()) {
                out += "$where: requirement 的 metric / required_value 必填"
            }
            if (r.verdict !in Requirement.VERDICTS) out += "$where: requirement.verdict 非法：${r.verdict}"
            if (r.verdict != "UNKNOWN" && r.actualNum == null) {
                out += "$where: verdict=${r.verdict} 时必须有 actual_num"
            }
        }
        return out
    }
}
