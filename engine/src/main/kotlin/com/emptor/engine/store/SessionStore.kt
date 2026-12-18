package com.emptor.engine.store

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

/** 一个会话；`sessionId` 由 D 生成，C 和 A 都只透传。 */
data class Session(
    val sessionId: String,
    val title: String,
    val createdAt: Long,
    /** 读屏是独立开关，默认关；每次进入会话都要显式打开（项目约定 §2.3）。 */
    val screenRead: Boolean = false,
    val endedAt: Long? = null,
    /**
     * 用户删除交易的时间。软删除：行留在 `sessions.json` 里、材料与原文不动，
     * 只是不再出现在列表里，也不再接受新材料；本机没有任何自动清理，误删可手工恢复这一行。
     */
    val deletedAt: Long? = null,
)

/**
 * 会话表。会话是材料的容器：没有会话就不许入库（E_SESSION_MISSING）。
 *
 * 存储与 [MaterialStore] 一样先用一个 JSON 快照，第二步连同材料索引一起换 Room；
 * 公开签名（create / get / setScreenRead）不会变。
 */
class SessionStore(private val dir: File) {

    private val indexFile: File get() = File(dir, "sessions.json")

    /** 只在用户点「新建会话」时调；不做自动建会话。 */
    @Synchronized
    fun create(title: String, now: Long = System.currentTimeMillis()): Session {
        val rows = read()
        var sessionId: String
        var candidate = now
        do {
            sessionId = newSessionId(candidate++)
        } while (rows.any { it.sessionId == sessionId }) // 同一天同一秒内连点两次也不撞
        val session = Session(sessionId = sessionId, title = title.trim(), createdAt = now)
        write(rows + session)
        return session
    }

    @Synchronized
    fun get(sessionId: String): Session? = read().firstOrNull { it.sessionId == sessionId && it.deletedAt == null }

    /** 只返回未删除的会话；已删除的行仍在文件里，等误删恢复或手工清理。 */
    @Synchronized
    fun all(): List<Session> = read().filter { it.deletedAt == null }.sortedBy { it.createdAt }

    /**
     * 软删除：打上 `deletedAt`，材料与原文不动。重复删除幂等，不覆盖首次时间；
     * 会话从没存在过才报 E_SESSION_MISSING。
     */
    @Synchronized
    fun delete(sessionId: String, now: Long = System.currentTimeMillis()): Session {
        val rows = read()
        val target = rows.firstOrNull { it.sessionId == sessionId }
            ?: throw EngineFailure(ErrorCode.SESSION_MISSING, "会话不存在：$sessionId")
        val deleted = target.copy(screenRead = false, deletedAt = target.deletedAt ?: now)
        if (deleted != target) write(rows.map { if (it.sessionId == sessionId) deleted else it })
        return deleted
    }

    @Synchronized
    fun end(sessionId: String, now: Long = System.currentTimeMillis()) {
        val rows = read()
        val target = rows.firstOrNull { it.sessionId == sessionId && it.deletedAt == null }
            ?: throw EngineFailure(ErrorCode.SESSION_MISSING, "会话不存在")
        write(rows.map { if (it.sessionId == sessionId) target.copy(screenRead = false, endedAt = target.endedAt ?: now) else it })
    }

    /** 读屏开关；会话不存在报 E_SESSION_MISSING，不顺手建会话。 */
    @Synchronized
    fun setScreenRead(sessionId: String, enabled: Boolean): Session {
        val rows = read()
        val target = rows.firstOrNull { it.sessionId == sessionId && it.deletedAt == null }
            ?: throw EngineFailure(ErrorCode.SESSION_MISSING, "会话不存在：$sessionId")
        val updated = target.copy(screenRead = enabled)
        if (enabled && target.endedAt != null) throw EngineFailure(ErrorCode.SESSION_ENDED, "交易已结束")
        write(rows.map { if (it.sessionId == sessionId) updated else it })
        return updated
    }

    @Synchronized
    fun exists(sessionId: String): Boolean = read().any { it.sessionId == sessionId && it.deletedAt == null }

    /** `ses_<yyyyMMdd>_<6 位 base36>`；契约里 session_id 的正则就是按这个形状写的。 */
    private fun newSessionId(now: Long): String {
        val date = java.time.Instant.ofEpochMilli(now)
            .atZone(java.time.ZoneId.systemDefault())
            .toLocalDate()
            .toString()
            .replace("-", "")
        val suffix = (now % 2_176_782_336L).toString(36).lowercase(Locale.ROOT).padStart(6, '0').takeLast(6)
        return "ses_${date}_$suffix"
    }

    private fun read(): List<Session> {
        val file = indexFile
        if (!file.isFile) return emptyList()
        val root = runCatching { JSONObject(file.readText(Charsets.UTF_8)) }.getOrElse {
            throw EngineFailure(ErrorCode.SCHEMA_INVALID, "会话表损坏：sessions.json", it)
        }
        val array = root.optJSONArray("sessions") ?: return emptyList()
        return buildList {
            for (i in 0 until array.length()) {
                val row = array.optJSONObject(i) ?: continue
                add(
                    Session(
                        sessionId = row.optString("session_id"),
                        title = row.optString("title"),
                        createdAt = row.optLong("created_at"),
                        screenRead = row.optBoolean("screen_read", false),
                        endedAt = row.optLong("ended_at").takeIf { it > 0 },
                        deletedAt = row.optLong("deleted_at").takeIf { it > 0 },
                    ),
                )
            }
        }
    }

    private fun write(rows: List<Session>) {
        val array = JSONArray()
        rows.forEach { row ->
            array.put(
                JSONObject()
                    .put("session_id", row.sessionId)
                    .put("title", row.title)
                    .put("created_at", row.createdAt)
                    .put("screen_read", row.screenRead)
                    .put("ended_at", row.endedAt ?: JSONObject.NULL)
                    .put("deleted_at", row.deletedAt ?: JSONObject.NULL),
            )
        }
        dir.mkdirs()
        val tmp = File(dir, ".sessions-${System.nanoTime()}.json")
        tmp.writeText(JSONObject().put("sessions", array).toString(2), Charsets.UTF_8)
        if (!tmp.renameTo(indexFile)) {
            tmp.copyTo(indexFile, overwrite = true)
            tmp.delete()
        }
    }
}
