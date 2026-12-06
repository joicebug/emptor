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

    private fun fileOf(sessionId: String) = File(File(root, "leads"), "$sessionId.leads.json")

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
            put("leads", JSONArray(leads.map { it.toJson() }))
        }
        file.writeText(doc.toString(2), Charsets.UTF_8)
    }

    private inline fun <T> JSONArray.mapObjects(f: (JSONObject) -> T): List<T> =
        (0 until length()).map { f(getJSONObject(it)) }

    private companion object {
        const val SCHEMA_VERSION = "1.0"
    }
}