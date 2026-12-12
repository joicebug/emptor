package com.emptor.engine.precaution

import org.json.JSONArray
import org.json.JSONObject

/**
 * Precaution（购前须知 · 提示层）的内存形态，对应 `contracts/schemas/precaution.schema.json`。
 *
 * 与确认点的分工：这东西**只是提示**——不进 findings、不计入待确认、不进证据包。
 * 会话级只列「这类商品该看什么」，商品级才落到「本商品写了什么 / 没写什么」。
 *
 * 模型输出里维度只有 `name`，`dim_id` 由 D 按顺序分配（`sd_0001`…），
 * 与 `contracts/README.md` §12 的口径一致：id 归 D，模型不许自己编。
 */
data class PrecautionSource(
    val kind: String,
    val tier: String? = null,
    val url: String? = null,
    val title: String? = null,
    val quote: String? = null,
    val fetchedAt: String? = null,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("kind", kind)
        tier?.let { put("tier", it) }
        url?.let { put("url", it) }
        title?.let { put("title", it) }
        quote?.let { put("quote", it) }
        fetchedAt?.let { put("fetched_at", it) }
    }

    companion object {
        const val COMMON = "COMMON"
        const val SEARCHED = "SEARCHED"
        const val UNVERIFIED = "UNVERIFIED"
        val KINDS = setOf(COMMON, SEARCHED, UNVERIFIED)
        val TIERS = setOf("OFFICIAL", "THIRD_PARTY")

        fun parse(o: JSONObject): PrecautionSource = PrecautionSource(
            kind = o.optString("kind"),
            tier = o.optString("tier").takeIf { it.isNotEmpty() },
            url = o.optString("url").takeIf { it.isNotEmpty() },
            title = o.optString("title").takeIf { it.isNotEmpty() },
            quote = o.optString("quote").takeIf { it.isNotEmpty() },
            fetchedAt = o.optString("fetched_at").takeIf { it.isNotEmpty() },
        )
    }
}

/** 会话级参数：一条「这类商品该看什么」，不针对具体商品。 */
data class SessionDimension(
    val dimId: String,
    val name: String,
    val why: String,
    val ask: String? = null,
    val source: PrecautionSource,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("dim_id", dimId)
        put("name", name)
        put("why", why)
        ask?.let { put("ask", it) }
        put("source", source.toJson())
    }
}

data class Requirement(
    val metric: String,
    val requiredValue: String,
    val requiredNum: Double? = null,
    val actualValue: String? = null,
    val actualNum: Double? = null,
    val unit: String? = null,
    val verdict: String,
    val note: String? = null,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("metric", metric)
        put("required_value", requiredValue)
        requiredNum?.let { put("required_num", it) }
        put("actual_value", actualValue ?: JSONObject.NULL)
        put("actual_num", actualNum ?: JSONObject.NULL)
        unit?.let { put("unit", it) }
        put("verdict", verdict)
        note?.let { put("note", it) }
    }

    companion object {
        val VERDICTS = setOf("MEETS", "BELOW", "UNKNOWN")

        fun parse(o: JSONObject): Requirement = Requirement(
            metric = o.optString("metric"),
            requiredValue = o.optString("required_value"),
            requiredNum = o.optDoubleOrNull("required_num"),
            actualValue = o.optStringOrNull("actual_value"),
            actualNum = o.optDoubleOrNull("actual_num"),
            unit = o.optString("unit").takeIf { it.isNotEmpty() },
            verdict = o.optString("verdict"),
            note = o.optString("note").takeIf { it.isNotEmpty() },
        )
    }
}

/** 商品级逐项：本商品在这个参数上写了什么（PRESENT）、没写（ABSENT）、还是写了但核不了。 */
data class PrecautionCheck(
    val dimId: String,
    val status: String,
    val materialId: String? = null,
    val quote: String? = null,
    val box: List<Double>? = null,
    val actualValue: String? = null,
    val issue: String? = null,
    val requirement: Requirement? = null,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("dim_id", dimId)
        put("status", status)
        materialId?.let { put("material_id", it) }
        quote?.let { put("quote", it) }
        box?.let { put("box", JSONArray(it)) }
        put("actual_value", actualValue ?: JSONObject.NULL)
        put("issue", issue ?: JSONObject.NULL)
        requirement?.let { put("requirement", it.toJson()) }
    }

    companion object {
        const val PRESENT = "PRESENT"
        const val ABSENT = "ABSENT"
        const val UNVERIFIABLE = "UNVERIFIABLE"
        val STATUSES = setOf(PRESENT, ABSENT, UNVERIFIABLE)
    }
}

/** 品类清单之外、本商品额外发现的一项（不进 dimensions，只挂在这个商品上）。 */
data class ExtraCheck(
    val name: String,
    val status: String,
    val issue: String? = null,
    val why: String? = null,
    val source: PrecautionSource,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("name", name)
        put("status", status)
        issue?.let { put("issue", it) }
        why?.let { put("why", it) }
        put("source", source.toJson())
    }
}

data class GroupPrecaution(
    val groupKey: String,
    val checks: List<PrecautionCheck>,
    val extraChecks: List<ExtraCheck> = emptyList(),
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("group_key", groupKey)
        put("checks", JSONArray(checks.map { it.toJson() }))
        put("extra_checks", JSONArray(extraChecks.map { it.toJson() }))
    }
}

data class UseCase(val raw: String, val tags: List<String> = emptyList()) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("raw", raw)
        put("tags", JSONArray(tags))
    }
}

data class Precaution(
    val sessionId: String,
    val dimensions: List<SessionDimension>,
    val groups: List<GroupPrecaution>,
    val useCase: UseCase? = null,
    val schemaVersion: String = SCHEMA_VERSION,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("schema_version", schemaVersion)
        put("session_id", sessionId)
        useCase?.let { put("use_case", it.toJson()) }
        put("session_dimensions", JSONArray(dimensions.map { it.toJson() }))
        put("groups", JSONArray(groups.map { it.toJson() }))
    }

    companion object {
        const val SCHEMA_VERSION = "1.0"

        /**
         * 模型回包 → 契约形态。
         *
         * 模型只在 `dimensions[].name` 与 `checks[].dim_name` 上说话；`dim_id` 由这里按顺序分配，
         * `checks` 靠名字映射回 `dim_id`。映射不上的 `dim_name` 记为错误——那不是「少一条」，
         * 是模型在自造维度，必须退回重试，不能静默丢。
         */
        fun parse(root: JSONObject, sessionId: String): ParseResult {
            val errors = ArrayList<String>()
            val dimsJson = root.optJSONArray("dimensions") ?: JSONArray()
            val dims = ArrayList<SessionDimension>()
            for (i in 0 until dimsJson.length()) {
                val o = dimsJson.optJSONObject(i) ?: continue
                val name = o.optString("name").trim()
                if (name.isEmpty()) {
                    errors += "dimensions[$i].name 为空"
                    continue
                }
                dims += SessionDimension(
                    dimId = "sd_%04d".format(i + 1),
                    name = name,
                    why = o.optString("why").trim(),
                    ask = o.optString("ask").takeIf { it.isNotBlank() },
                    source = o.optJSONObject("source")?.let { PrecautionSource.parse(it) }
                        ?: PrecautionSource(PrecautionSource.COMMON),
                )
            }
            val byName = dims.associateBy { it.name }

            val groupsJson = root.optJSONArray("groups") ?: JSONArray()
            val groups = ArrayList<GroupPrecaution>()
            for (i in 0 until groupsJson.length()) {
                val g = groupsJson.optJSONObject(i) ?: continue
                val key = g.optString("group_key").trim()
                if (key.isEmpty()) {
                    errors += "groups[$i].group_key 为空"
                    continue
                }
                val checks = ArrayList<PrecautionCheck>()
                val checksJson = g.optJSONArray("checks") ?: JSONArray()
                for (j in 0 until checksJson.length()) {
                    val c = checksJson.optJSONObject(j) ?: continue
                    val dimName = c.optString("dim_name").trim()
                    val dim = byName[dimName]
                    if (dim == null) {
                        errors += "$key.checks[$j].dim_name「$dimName」不在会话级 dimensions 里"
                        continue
                    }
                    checks += PrecautionCheck(
                        dimId = dim.dimId,
                        status = c.optString("status"),
                        materialId = c.optString("material_id").takeIf { it.isNotBlank() },
                        quote = c.optString("quote").takeIf { it.isNotBlank() },
                        box = c.optJSONArray("box")?.let { a -> (0 until a.length()).map { a.optDouble(it) } },
                        actualValue = c.optStringOrNull("actual_value"),
                        issue = c.optStringOrNull("issue"),
                        requirement = c.optJSONObject("requirement")?.let { Requirement.parse(it) },
                    )
                }
                val extras = ArrayList<ExtraCheck>()
                val extrasJson = g.optJSONArray("extra_checks") ?: JSONArray()
                for (j in 0 until extrasJson.length()) {
                    val e = extrasJson.optJSONObject(j) ?: continue
                    extras += ExtraCheck(
                        name = e.optString("name").trim(),
                        status = e.optString("status"),
                        issue = e.optStringOrNull("issue"),
                        why = e.optStringOrNull("why"),
                        source = e.optJSONObject("source")?.let { PrecautionSource.parse(it) }
                            ?: PrecautionSource(PrecautionSource.COMMON),
                    )
                }
                groups += GroupPrecaution(key, checks, extras)
            }

            val useCase = root.optJSONObject("use_case")?.let {
                UseCase(
                    raw = it.optString("raw"),
                    tags = it.optJSONArray("tags")?.let { a -> (0 until a.length()).map { k -> a.optString(k) } }
                        ?: emptyList(),
                )
            }
            return ParseResult(
                Precaution(sessionId = sessionId, dimensions = dims, groups = groups, useCase = useCase),
                errors,
            )
        }
    }
}

data class ParseResult(val precaution: Precaution, val errors: List<String>)

private fun JSONObject.optStringOrNull(key: String): String? {
    if (!has(key) || isNull(key)) return null
    val v = optString(key)
    return v.ifBlank { null }
}

private fun JSONObject.optDoubleOrNull(key: String): Double? {
    if (!has(key) || isNull(key)) return null
    val d = optDouble(key, Double.NaN)
    return if (d.isNaN()) null else d
}
