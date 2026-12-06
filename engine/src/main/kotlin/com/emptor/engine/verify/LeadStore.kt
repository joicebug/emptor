package com.emptor.engine.verify

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 未核实线索的落盘（L 类）。
 *
 * **每轮覆盖**：线索反映的是「这一轮模型说了什么对不上」，不是历史档案。
 * 和 findings.json 分开存也是这个原因——它们是两种东西，混在一起迟早有人当成一种。
 */
class LeadStore(private val root: File) {

    /** 和 `confirm_points.json` 同目录：按会话清理/导出时不会漏掉线索。 */
    private fun fileOf(sessionId: String) = File(File(root, sessionId), "leads.json")

    fun load(sessionId: String): List<UnverifiedLead> {
        val file = fileOf(sessionId)
        if (!file.isFile) return emptyList()
        return runCatching {
            JSONObject(file.readText(Charsets.UTF_8)).getJSONArray("leads").mapObjects { o ->
                UnverifiedLead(
                    leadId = o.optString("lead_id"),
                    sessionId = sessionId,
                    verifyRunId = o.optString("verify_run_id"),
                    kind = o.optString("kind", UnverifiedLead.KIND_SPEC),
                    hard = o.optString("hard", UnverifiedLead.HARD),
                    reason = o.optString("reason"),
                    claimedType = o.optString("claimed_type"),
                    statement = o.optString("statement"),
                    impact = o.optString("impact"),
                    refs = o.optJSONArray("refs")?.mapObjects { r ->
                        LeadRef(
                            materialId = r.optString("material_id"),
                            quote = r.optString("quote"),
                            url = r.optString("url"),
                        )
                    } ?: emptyList(),
                    detail = o.optString("detail"),
                    scope = o.optString("scope", UnverifiedLead.SCOPE_IN_GROUP),
                    groupKeys = o.optJSONArray("group_keys")?.mapObjects { it.toString() } ?: emptyList(),
                    createdAt = o.optLong("created_at", 0),
                )
            }
        }.getOrDefault(emptyList())
    }

    /** 每轮覆盖；`runId` 一并写盘，便于回看「这轮判不过的是哪几条」。 */
    fun save(sessionId: String, runId: String, leads: List<UnverifiedLead>) {
        val file = fileOf(sessionId)
        file.parentFile?.mkdirs()
        val doc = JSONObject().apply {
            put("schema_version", SCHEMA_VERSION)
            put("session_id", sessionId)
            put("verify_run_id", runId)
            put("generated_at", System.currentTimeMillis() / 1000)
            // 每条线索的 `verify_run_id` 以本次 `runId` 为准：调用方可能复用了旧对象，
            // 文档头和条目里的轮次必须一致，否则回看时对不上。
            put("leads", JSONArray(leads.map { it.copy(verifyRunId = runId).toJson() }))
        }
        // 原子写：先写临时文件再挪过去。线索写失败不该把整轮查证打挂，由调用方降级成提示。
        // 用 `Files.move(REPLACE_EXISTING)` 而不是 `renameTo`：后者在目标已存在时返回 false。
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeText(doc.toString(2), Charsets.UTF_8)
        val moved = runCatching {
            java.nio.file.Files.move(
                tmp.toPath(),
                file.toPath(),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING,
            )
            true
        }.getOrDefault(false)
        if (!moved) {
            tmp.delete()
            throw IllegalStateException("leads.json 写入失败：${file.path}")
        }
    }

    private inline fun <T> JSONArray.mapObjects(f: (JSONObject) -> T): List<T> =
        (0 until length()).map { f(getJSONObject(it)) }

    private companion object {
        const val SCHEMA_VERSION = "1.0"
    }
}