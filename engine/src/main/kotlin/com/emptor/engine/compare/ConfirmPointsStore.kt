package com.emptor.engine.compare

import com.emptor.engine.store.EngineFailure
import com.emptor.engine.store.ErrorCode
import com.emptor.engine.verify.CitationValidator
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

    private val normalizer = CitationValidator()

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

    fun nextSeq(sessionId: String): Int {
        val file = fileOf(sessionId)
        val previousMax = if (file.isFile) JSONObject(file.readText(Charsets.UTF_8)).optInt("last_seq") else 0
        return maxOf(previousMax, load(sessionId).maxOfOrNull { it.pointId.removePrefix("cp_").toIntOrNull() ?: 0 } ?: 0) + 1
    }

    /**
     * 落一轮结果。
     *
     * **待办整批替换、历史原样保留**（P34）：上一轮还没人处理的 `PENDING` 点如果本轮不再产出，
     * 说明那条问题已经不在材料里了——留着会让首屏出现两条一模一样的问题、`unconfirmed_count` 翻倍。
     * 用户已经处理过的点（`CONFIRMED`/`SKIPPED`/`FALSE_POSITIVE`/`SUPPLEMENTED`）不重开、不删除：
     * 那是「用户已经答过的题」，重跑不该把它变回未答。
     *
     * 同一个问题（`dim` + 首个锚点引用相同）在本轮复用旧 `cp_` 号，A 打开着的详情页不会跳号。
     */
    fun save(sessionId: String, points: List<ConfirmedPoint>, completeRound: Boolean = false,
        preserveUnmatched: Boolean = false): List<ConfirmedPoint> {
        if (points.isEmpty() && !completeRound) return load(sessionId)
        val lastSeq = maxOf(nextSeq(sessionId) - 1,
            points.maxOfOrNull { it.pointId.removePrefix("cp_").toIntOrNull() ?: 0 } ?: 0)
        val previous = load(sessionId)
        val decided = previous.filter { it.status != STATUS_PENDING }
        val decidedKeys = decided.map { key(it) }.toSet()
        val oldPending = previous.filter { it.status == STATUS_PENDING }.associateBy { key(it) }

        val fresh = points.asSequence()
            .filter { key(it) !in decidedKeys }
            .map { it.copy(pointId = oldPending[key(it)]?.pointId ?: it.pointId) }
            .distinctBy { key(it) }
            .toList()

        val freshKeys = fresh.map(::key).toSet()
        val retained = if (preserveUnmatched) oldPending.values.filter { key(it) !in freshKeys } else emptyList()
        val all = decided + fresh + retained
        val root = JSONObject().apply {
            put("session_id", sessionId)
            put("last_seq", lastSeq)
            put("confirm_points", JSONArray(all.map { it.toJson() }))
        }
        write(sessionId, root)
        return all
    }

    /** 去重用的「这是同一个问题」判据：维度 + 首个锚点引用（归一化后）。 */
    private fun key(p: ConfirmedPoint): String =
        p.dim + "|" + normalizer.normalize(p.anchors.firstOrNull()?.quote ?: p.title)

    /** 用户动作：只改状态，不动内容。找不到返回 null，由调用方报 `E_NOT_FOUND`。 */
    fun updateStatus(sessionId: String, pointId: String, status: String): ConfirmedPoint? {
        if (status !in STATUSES) {
            throw EngineFailure(ErrorCode.INVALID_ACTION, "不认识的动作：$status")
        }
        val points = load(sessionId)
        val target = points.firstOrNull { it.pointId == pointId } ?: return null
        // 只允许「待办 → 任意」与「重复提交同一状态」（A 连点两下不该报错）；
        // 已处理过的点不能再改成另一种结论——要改先把它改回 PENDING（P38）。
        if (target.status != STATUS_PENDING && target.status != status) {
            throw EngineFailure(
                ErrorCode.INVALID_ACTION,
                "确认点 $pointId 已经是 ${target.status}，不能再改成 $status；要改先撤销",
            )
        }
        val updated = target.copy(status = status)
        val root = JSONObject().apply {
            put("session_id", sessionId)
            put("last_seq", nextSeq(sessionId) - 1)
            put("confirm_points", JSONArray(points.map { if (it.pointId == pointId) updated else it }.map { it.toJson() }))
        }
        write(sessionId, root)
        return updated
    }

    private fun write(sessionId: String, root: JSONObject) {
        val file = fileOf(sessionId)
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, ".confirm-${System.nanoTime()}.json")
        tmp.writeText(root.toString(2), Charsets.UTF_8)
        try {
            java.nio.file.Files.move(tmp.toPath(), file.toPath(),
                java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        } finally { tmp.delete() }
    }

    /** 解出某个 `point_id` 属于哪个会话——`recordAction` 只拿到 id。 */
    fun sessionOf(pointId: String): String? {
        val root = File(materialsDir, "materials")
        if (!root.isDirectory) return null
        return root.listFiles()
            ?.filter { it.isDirectory }
            ?.filter { dir ->
                val f = File(dir, "confirm_points.json")
                // 解析后比 point_id 字段，不用整串 contains：引用文字里也可能出现 "cp_0001"（P38）
                f.isFile && runCatching { load(dir.name).any { it.pointId == pointId } }.getOrDefault(false)
            }
            ?.singleOrNull()?.name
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
            groupKey = o.optString("group_key").takeIf { it.isNotEmpty() },
            scope = o.optString("scope", ConfirmedPoint.SCOPE_IN_GROUP)
                .ifBlank { ConfirmedPoint.SCOPE_IN_GROUP },
            source = o.optString("source", ConfirmedPoint.SOURCE_MODEL)
                .ifBlank { ConfirmedPoint.SOURCE_MODEL },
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
    put("group_key", groupKey ?: "")
    put("scope", scope)
    put("source", source)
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
