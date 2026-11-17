package com.emptor.engine.verify

import com.emptor.engine.store.EngineFailure
import com.emptor.engine.store.ErrorCode
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * ④ 的落盘：`materials/<session_id>/findings.json`，与材料、`points.json` 同目录。
 *
 * 为什么按会话存而不是按材料：矛盾天生跨材料（聊天说包邮、商品页说运费到付）。
 *
 * 重跑策略：**不覆盖历史**。旧的一轮整体标 `SUPERSEDED`，新一轮重发 `fd_` 号并 `version+1`；
 * 想撤回某条就标 `EXCLUDED`（`finding.schema.json` 的 `state` 只有这三档）。
 */
class FindingsStore(private val materialsDir: File) {

    fun load(sessionId: String): List<Finding> {
        val file = fileOf(sessionId)
        if (!file.isFile) return emptyList()
        val root = try {
            JSONObject(file.readText(Charsets.UTF_8))
        } catch (e: Exception) {
            throw EngineFailure(ErrorCode.SCHEMA_INVALID, "findings.json 读不出来：$sessionId", e)
        }
        val arr = root.optJSONArray("findings") ?: JSONArray()
        return (0 until arr.length()).map { parse(arr.getJSONObject(it)) }
    }

    fun nextSeq(sessionId: String): Int {
        val max = load(sessionId)
            .map { it.findingId.removePrefix("fd_").toIntOrNull() ?: 0 }
            .maxOrNull() ?: 0
        return max + 1
    }

    fun nextVersion(sessionId: String): Int =
        (load(sessionId).map { it.version }.maxOrNull() ?: 0) + 1

    /** 把上一轮的 ACTIVE 标成 SUPERSEDED，再把本轮结果写进去。 */
    fun save(sessionId: String, previous: List<Finding>, fresh: List<Finding>) {
        val superseded = previous.map {
            if (it.state == Finding.ACTIVE) it.copy(state = Finding.SUPERSEDED) else it
        }
        val all = superseded + fresh
        val root = JSONObject().apply {
            put("session_id", sessionId)
            put("version", fresh.map { it.version }.maxOrNull() ?: (superseded.map { it.version }.maxOrNull() ?: 1))
            put("findings", JSONArray(all.map { it.toJson() }))
        }
        val file = fileOf(sessionId)
        file.parentFile?.mkdirs()
        file.writeText(root.toString(2), Charsets.UTF_8)
    }

    fun fileOf(sessionId: String): File = File(File(materialsDir, "materials/$sessionId"), "findings.json")

    private fun parse(o: JSONObject): Finding {
        val arr = o.optJSONArray("refs") ?: JSONArray()
        val refs = (0 until arr.length()).map { i ->
            val r = arr.getJSONObject(i)
            if (r.optString("kind") == "web") {
                WebRef(
                    url = r.optString("url", ""),
                    fetchedAt = r.optLong("fetched_at", 0L),
                    snapshotSha256 = r.optString("snapshot_sha256", ""),
                    quote = r.optString("quote", ""),
                )
            } else {
                MaterialRef(
                    materialId = r.optString("material_id", ""),
                    quote = r.optString("quote", ""),
                    box = r.optJSONArray("box")?.let { a -> (0 until a.length()).map { a.getDouble(it) } },
                )
            }
        }
        return Finding(
            findingId = o.optString("finding_id", ""),
            sessionId = o.optString("session_id", ""),
            version = o.optInt("version", 1),
            type = o.optString("type", ""),
            statement = o.optString("statement", ""),
            impact = o.optString("impact", ""),
            state = o.optString("state", Finding.ACTIVE),
            refs = refs,
            carriedFrom = o.optString("carried_from", "").takeIf { it.isNotBlank() },
        )
    }
}