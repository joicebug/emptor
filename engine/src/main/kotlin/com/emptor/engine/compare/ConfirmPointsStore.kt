package com.emptor.engine.compare

import com.emptor.engine.store.EngineFailure
import com.emptor.engine.store.ErrorCode
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * ⑤ 的落盘：`materials/<session_id>/confirm_points.json`，与 `points.json`、`findings.json` 同目录。
 *
 * 重跑策略与 ④ 一致：**不覆盖历史**。上一轮的点保留，`cp_` 号继续往后发，新的一轮写进同一个文件，
 * 由 `status` 与 `point_id` 区分先后；A 只读当前 PENDING 的那批。
 *
 * `status` 只有用户动作能改（`recordAction`），A 不能自己写。
 */
class ConfirmPointsStore(private val materialsDir: File) {

    fun load(sessionId: String): List<ConfirmedPoint> {
        val file = fileOf(sessionId)
        if (!file.isFile) return emptyList()
        val root = try {
            JSONObject(file.readText(Charsets.UTF_8))
        } catch (e: Exception) {
            throw EngineFailure(ErrorCode.SCHEMA_INVALID, "confirm_points.json 读不出来：$sessionId", e)
        }
        val arr = root.optJSONArray("confirm_points") ?: JSONArray()
        return (0 until arr.length()).map { parse(arr.getJSONObject(it)) }
    }

    fun nextSeq(sessionId: String): Int =
        (load(sessionId).map { it.pointId.removePrefix("cp_").toIntOrNull() ?: 0 }.maxOrNull() ?: 0) + 1

    /** 追加一轮结果；同 `point_id` 不会重复写（重跑时会发新号）。 */
    fun save(sessionId: String, points: List<ConfirmedPoint>) {
        if (points.isEmpty()) return
        val all = load(sessionId).filter { old -> points.none { it.pointId == old.pointId } } + points
        val root = JSONObject().apply {
            put("session_id", sessionId)
            put("confirm_points", JSONArray(all.map { it.toJson() }))
        }
        val file = fileOf(sessionId)
        file.parentFile?.mkdirs()
        file.writeText(root.toString(2), Charsets.UTF_8)
    }

    /** 用户动作：只改状态，不动内容。找不到返回 null，由调用方报 `E_NOT_FOUND`。 */
    fun updateStatus(sessionId: String, pointId: String, status: String): ConfirmedPoint? {
        if (status !in STATUSES) {
            throw EngineFailure(ErrorCode.INVALID_ACTION, "不认识的动作：$status")
        }
        val points = load(sessionId)
        val target = points.firstOrNull { it.pointId == pointId } ?: return null
        val updated = target.copy(status = status)
        val root = JSONObject().apply {
            put("session_id", sessionId)
            put("confirm_points", JSONArray(points.map { if (it.pointId == pointId) updated else it }.map { it.toJson() }))
        }
        fileOf(sessionId).writeText(root.toString(2), Charsets.UTF_8)
        return updated
    }

    /** 解出某个 `point_id` 属于哪个会话——`recordAction` 只拿到 id。 */
    fun sessionOf(pointId: String): String? {
        val root = File(materialsDir, "materials")
        if (!root.isDirectory) return null
        return root.listFiles()
            ?.filter { it.isDirectory }
            ?.firstOrNull { dir ->
                val f = File(dir, "confirm_points.json")
                f.isFile && f.readText(Charsets.UTF_8).contains("\"$pointId\"")
            }
            ?.name
    }

    fun fileOf(sessionId: String): File = File(File(materialsDir, "materials/$sessionId"), "confirm_points.json")

    private fun parse(o: JSONObject): ConfirmedPoint {
        val arr = o.optJSONArray("anchors") ?: JSONArray()
        val anchors = (0 until arr.length()).map { i ->
            val a = arr.getJSONObject(i)
            DraftAnchor(
                materialId = a.optString("material_id", ""),
                box = a.optJSONArray("box")?.let { b -> (0 until b.length()).map { b.getDouble(it) } },
                quote = a.optString("quote", ""),
            )
        }
        return ConfirmedPoint(
            pointId = o.optString("point_id", ""),
            sessionId = o.optString("session_id", ""),
            title = o.optString("title", ""),
            dim = o.optString("dim", ""),
            risk = o.optString("risk", ""),
            severity = o.optInt("severity", 1),
            suggestion = o.optString("suggestion", ""),
            status = o.optString("status", STATUS_PENDING),
            anchors = anchors,
        )
    }

    companion object {
        const val STATUS_PENDING = "PENDING"
        val STATUSES = listOf("PENDING", "CONFIRMED", "SKIPPED", "FALSE_POSITIVE", "SUPPLEMENTED")
    }
}

internal fun ConfirmedPoint.toJson(): JSONObject = JSONObject().apply {
    put("point_id", pointId)
    put("session_id", sessionId)
    put("title", title)
    put("dim", dim)
    put("risk", risk)
    put("severity", severity)
    put("suggestion", suggestion)
    put("status", status)
    put(
        "anchors",
        JSONArray(
            anchors.map { a ->
                JSONObject().apply {
                    put("material_id", a.materialId)
                    put("box", a.box?.let { JSONArray(it) } ?: JSONObject.NULL)
                    put("quote", a.quote)
                }
            },
        ),
    )
}