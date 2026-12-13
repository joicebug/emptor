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
 * - 每个会话级维度在每组里是不是都有且只有一条 check；
 * - `PRESENT` 的 `quote` 是不是真的落在该材料已抽到的原文里；
 * - `ABSENT` 有没有偷偷带出处（拿别处的证据冒充「没写」）。
 *
 * ## 两级结果：`errors` 与 `notices`
 *
 * 这一版按 review 收口：
 * - **errors**：结构错、出处错、组编造——这些是「必须退回/不能当真」的；
 * - **notices**：长度超一点、`UNVERIFIABLE` 没写原因——**只记数，不判错**。
 *
 * 为什么不把长度和 UNVERIFIABLE 判成错：
 * - `schema` 的口径是 `name ≤ 30`、`ask ≤ 80`，提示词 §2 是 10/40。两份文档口径不同时，
 *   判官不该单方面把「合规但偏长」判成错，否则模型写 15 字会出现「过 schema、被校验器拒」；
 * - `insight.md` §2.2 明写 `UNVERIFIABLE`「一般不用你写，D 核不上 quote 时会自己降级」，
 *   模型给空 `UNVERIFIABLE` 是合规的，判错等于跟提示词打架。
 *
 * 长度与 UNVERIFIABLE 的口径若最终要收紧，应先改 schema 或提示词，再改这里——顺序不能反。
 *
 * 调用方式：D 在 `PrecautionService.assemble(...)` 之后调一次，**errors 只记失败、不阻塞主链路、不重调模型**。
 */
class PrecautionValidator(
    private val citations: CitationValidator = CitationValidator(),
) {

    /** 判官结果：`errors` 必须处理；`notices` 只记录，不改变结论。 */
    data class Report(
        val errors: List<String> = emptyList(),
        val notices: List<String> = emptyList(),
    ) {
        val ok: Boolean get() = errors.isEmpty()
    }

    /**
     * @param knownGroupKeys 本会话已经存在的商品组；不在里面的组直接判错。
     * @param quotesOf 某材料已抽到的原文片段（points 的 quote）。
     * @param kindOf 材料形态（IMAGE / TEXT / A11Y_TREE），用于判 `TEXT` 不许带坐标。
     */
    fun validate(
        precaution: Precaution,
        knownGroupKeys: Set<String>,
        quotesOf: (materialId: String) -> List<String>,
        kindOf: (materialId: String) -> String?,
    ): Report {
        val errors = ArrayList<String>()
        val notices = ArrayList<String>()
        val dims = precaution.sessionDimensions

        if (dims.size !in 3..5) errors += "会话级 dimensions 必须是 3–5 条，实际 ${dims.size}"
        if (dims.map { it.dimId }.toSet().size != dims.size) errors += "dim_id 有重复"
        if (dims.map { it.name }.toSet().size != dims.size) errors += "dimensions 里有重名参数"
        dims.forEach { d ->
            if (d.dimId.isBlank()) errors += "dimension 的 dim_id 为空"
            if (d.name.isBlank()) {
                errors += "${d.dimId}: name 为空"
            } else {
                if (d.name.length > MAX_NAME) notices += "${d.dimId}: name 超过 $MAX_NAME 字（提示词 §2）——${d.name}"
                if (d.name.length > MAX_NAME_SCHEMA) errors += "${d.dimId}: name 超过 schema 上限 ${MAX_NAME_SCHEMA} 字"
            }
            if (d.why.isBlank()) errors += "${d.dimId}: why 必填"
            if (d.why.length > 200) errors += "${d.dimId}: why 超过 200 字"
            d.ask?.let {
                if (it.length > MAX_ASK) notices += "${d.dimId}: ask 超过 $MAX_ASK 字（提示词 §2）"
                if (it.length > MAX_ASK_SCHEMA) errors += "${d.dimId}: ask 超过 schema 上限 $MAX_ASK_SCHEMA 字"
            }
            val sourceReport = validateSource(d.dimId, d.source)
            errors += sourceReport.errors
            notices += sourceReport.notices
        }

        if (precaution.groups.isEmpty()) errors += "groups 为空"
        if (precaution.groups.size > 8) errors += "groups 超过 8 个"

        val dimIds = dims.map { it.dimId }
        val dimNames = dims.map { it.name }.toSet()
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
                val r = validateCheck(g.groupKey, c, quotesOf, kindOf)
                errors += r.errors
                notices += r.notices
            }
            val missing = dimIds.filter { it !in seen }
            if (missing.isNotEmpty()) {
                errors += "${g.groupKey}: 缺少 ${missing.joinToString("、")} 的 check（每个维度每组都要有一条）"
            }

            g.extraChecks.forEachIndexed { i, e ->
                if (i >= MAX_EXTRA) errors += "${g.groupKey}: extra_checks 最多 $MAX_EXTRA 条"
                if (e.name.isNotBlank() && e.name in dimNames) {
                    errors += "${g.groupKey}: extra_check「${e.name}」与会话级维度重名（提示词 §2.3）"
                }
                val r = validateExtra(g.groupKey, e, quotesOf, kindOf)
                errors += r.errors
                notices += r.notices
            }
        }
        return Report(errors, notices)
    }

    private fun validateSource(where: String, s: PrecautionSource?): Report {
        if (s == null) return Report(errors = listOf("$where: source 缺失"))
        val errors = ArrayList<String>()
        if (s.kind !in KINDS) {
            errors += "$where: source.kind 非法：${s.kind}"
            return Report(errors)
        }
        when (s.kind) {
            SEARCHED -> {
                if (s.tier == null || s.tier !in TIERS) errors += "$where: SEARCHED 必须有 tier"
                if (s.url.isNullOrBlank()) errors += "$where: SEARCHED 必须有 url"
                if (s.quote.isNullOrBlank()) errors += "$where: SEARCHED 必须有 quote"
            }
            UNVERIFIED -> if (s.url.isNullOrBlank()) errors += "$where: UNVERIFIED 必须有 url"
        }
        return Report(errors)
    }

    private fun validateCheck(
        groupKey: String,
        c: PrecautionCheck,
        quotesOf: (String) -> List<String>,
        kindOf: (String) -> String?,
    ): Report {
        val where = "$groupKey/${c.dimId}"
        val errors = ArrayList<String>()
        val notices = ArrayList<String>()
        if (c.status !in STATUSES) {
            return Report(errors = listOf("$where: status 非法：${c.status}"))
        }
        when (c.status) {
            PRESENT -> {
                val r = validatePresent(where, c.materialId, c.quote, c.box, quotesOf, kindOf)
                errors += r.errors
                notices += r.notices
            }
            ABSENT -> if (c.materialId != null || c.quote != null || c.box != null) {
                errors += "$where: ABSENT 不许带 material_id / quote / box"
            }
            // 提示词 §2.2 明写 UNVERIFIABLE 一般由 D 在核不上时降级给出，模型给空的也合法——
            // 这里只记一条提示，不判错（判错会与提示词口径打架）。
            UNVERIFIABLE -> if (c.issue.isNullOrBlank() && c.quote.isNullOrBlank()) {
                notices += "$where: UNVERIFIABLE 没写原因（提示词 §2.2 允许，D 可自行降级）"
            }
        }
        c.requirement?.let { r ->
            val e = require(r)
            errors += e.errors
            notices += e.notices
        }
        return Report(errors, notices)
    }

    private fun require(r: com.emptor.engine.api.PrecautionRequirement): Report {
        val errors = ArrayList<String>()
        if (r.metric.isBlank() || r.requiredValue.isBlank()) {
            errors += "requirement 的 metric / required_value 必填"
        }
        if (r.verdict !in VERDICTS) errors += "requirement.verdict 非法：${r.verdict}"
        if (r.verdict != "UNKNOWN" && r.actualNum == null) {
            errors += "verdict=${r.verdict} 时必须有 actual_num"
        }
        return Report(errors)
    }

    private fun validateExtra(
        groupKey: String,
        e: PrecautionExtraCheck,
        quotesOf: (String) -> List<String>,
        kindOf: (String) -> String?,
    ): Report {
        val where = "$groupKey/extra「${e.name}」"
        val errors = ArrayList<String>()
        val notices = ArrayList<String>()
        if (e.name.isBlank()) errors += "$where: name 为空"
        else {
            if (e.name.length > MAX_NAME) notices += "$where: name 超过 $MAX_NAME 字"
            if (e.name.length > MAX_NAME_SCHEMA) errors += "$where: name 超过 schema 上限 $MAX_NAME_SCHEMA 字"
        }
        if (e.status !in STATUSES) {
            return Report(errors = errors + "$where: status 非法：${e.status}", notices = notices)
        }
        if (e.status == PRESENT) {
            val r = validatePresent(where, e.materialId, e.quote, e.box, quotesOf, kindOf)
            errors += r.errors
            notices += r.notices
        }
        val sourceReport = validateSource(where, e.source)
        errors += sourceReport.errors
        notices += sourceReport.notices
        return Report(errors, notices)
    }

    private fun validatePresent(
        where: String,
        materialId: String?,
        quote: String?,
        box: List<Double>?,
        quotesOf: (String) -> List<String>,
        kindOf: (String) -> String?,
    ): Report {
        if (materialId.isNullOrBlank() || quote.isNullOrBlank()) {
            return Report(errors = listOf("$where: PRESENT 必须带 material_id 与 quote"))
        }
        val errors = ArrayList<String>()
        if (!citations.quoteExists(quote, quotesOf(materialId))) {
            errors += "$where: quote 在该材料已抽到的原文里找不到——$quote"
        }
        if (kindOf(materialId) == "TEXT" && box != null) {
            errors += "$where: TEXT 材料的 box 必须为 null"
        }
        box?.let { b ->
            when {
                b.size != 4 -> errors += "$where: box 必须是 4 个数"
                b.any { it < 0.0 || it > 100.0 } -> errors += "$where: box 超出 0–100"
                b[2] <= b[0] || b[3] <= b[1] -> errors += "$where: box 面积必须大于 0"
            }
        }
        return Report(errors)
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

        /** 提示词 §2 的口径：超了只记提示。 */
        const val MAX_NAME = 10
        const val MAX_ASK = 40

        /** schema 的硬上限：超了才是结构错。 */
        const val MAX_NAME_SCHEMA = 30
        const val MAX_ASK_SCHEMA = 80

        const val MAX_EXTRA = 2
    }
}
