package com.emptor.engine.analyze

import com.emptor.engine.store.EngineFailure
import com.emptor.engine.store.ErrorCode
import org.json.JSONArray
import org.json.JSONObject

/**
 * 接口③ 的内存形态（`contracts/schemas/points.schema.json` 1.0）。
 *
 * 点里**没有 id**：`point_id` 由 D 在去重后分配（`contracts/README.md`「明确不加」），
 * 模型不许生成 id，否则同一处原文在不同轮次会拿到不同 id。
 */
data class Point(
    val dim: String,
    val state: String,
    val valueRaw: String?,
    val quote: String?,
    val box: List<Double>?,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("dim", dim)
        put("state", state)
        put("value_raw", valueRaw ?: JSONObject.NULL)
        put("quote", quote ?: JSONObject.NULL)
        put("box", box?.let { JSONArray(it) } ?: JSONObject.NULL)
    }
}

data class Unreadable(
    val box: List<Double>?,
    val why: String,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("box", box?.let { JSONArray(it) } ?: JSONObject.NULL)
        put("why", why)
    }
}

data class PointsDoc(
    val materialId: String,
    val pageKind: String,
    val points: List<Point>,
    val unreadable: List<Unreadable>,
    val schemaVersion: String = SCHEMA_VERSION,
) {

    fun toJson(): JSONObject = JSONObject().apply {
        put("schema_version", schemaVersion)
        put("material_id", materialId)
        put("page_kind", pageKind)
        put("points", JSONArray(points.map { it.toJson() }))
        put("unreadable", JSONArray(unreadable.map { it.toJson() }))
    }

    fun toJsonString(): String = toJson().toString()

    /** 同一处原文被重复抽成同一个维度时只留第一条：下游按 (dim, quote) 计数，重复会让「没确认的事」看起来更多。 */
    fun deduped(): PointsDoc {
        val seen = HashSet<String>()
        val kept = points.filter { seen.add("${it.dim}\u0000${it.quote.orEmpty()}") }
        return if (kept.size == points.size) this else copy(points = kept)
    }

    companion object {
        const val SCHEMA_VERSION = "1.0"

        val DIMS = setOf("WHO", "WHAT", "COND", "UNTIL", "MONEY", "BASIS")
        val STATES = setOf("VALUE", "NONE", "MISSING", "UNVERIFIABLE")
        val PAGE_KINDS = setOf("PRODUCT", "CHAT", "PAYMENT", "OTHER")

        /** 从模型输出解析。结构错误不在这里判——先过 [SchemaValidator]，这里只负责取值。 */
        fun parse(root: JSONObject): PointsDoc {
            val points = root.optJSONArray("points") ?: JSONArray()
            val unreadable = root.optJSONArray("unreadable") ?: JSONArray()
            return PointsDoc(
                materialId = root.optString("material_id"),
                pageKind = root.optString("page_kind", PAGE_KINDS.first()),
                points = (0 until points.length()).map { index ->
                    val point = points.getJSONObject(index)
                    Point(
                        dim = point.optString("dim"),
                        state = point.optString("state"),
                        valueRaw = point.textOrNull("value_raw"),
                        quote = point.textOrNull("quote"),
                        box = point.boxOrNull("box"),
                    )
                },
                unreadable = (0 until unreadable.length()).map { index ->
                    val item = unreadable.getJSONObject(index)
                    Unreadable(box = item.boxOrNull("box"), why = item.optString("why"))
                },
                schemaVersion = root.optString("schema_version", SCHEMA_VERSION),
            )
        }

        fun parse(json: String): PointsDoc = try {
            parse(JSONObject(json))
        } catch (broken: Exception) {
            throw EngineFailure(ErrorCode.SCHEMA_INVALID, "point JSON 解析失败：${broken.message}", broken)
        }
    }
}

internal fun JSONObject.textOrNull(name: String): String? =
    if (!has(name) || isNull(name)) null else optString(name)

internal fun JSONObject.boxOrNull(name: String): List<Double>? {
    val array = optJSONArray(name) ?: return null
    if (array.length() != 4) return null
    return (0 until 4).map { array.optDouble(it) }
}