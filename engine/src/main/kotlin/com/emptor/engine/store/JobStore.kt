package com.emptor.engine.store

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/** 一次送料任务。`DONE` 现在的含义是「材料已全部入库并跑过分析」，分析失败会落到 `FAILED`。 */
data class Job(
    val jobId: String,
    val sessionId: String,
    val state: String,          // QUEUED / RUNNING / DONE / FAILED
    val error: String? = null,  // FAILED 时给错误码，A 只做兜底展示
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    /** 没被处理的材料：`materialId: 原因`。DONE 时也可能非空——「跑完了」不等于「全分析到了」。 */
    val skipped: List<String> = emptyList(),
    /** 读屏树被截断的材料 id：结论可能漏看，A 要提示用户。 */
    val truncated: List<String> = emptyList(),
    /**
     * 本批次里**字节已在索引里**、没有新增的材料 id（C02）。
     *
     * 与 [skipped] 的区别：这些材料不是没分析，是这次根本没重复入库，
     * A 用它提示「本次新增 0 份，已存在 1 份」，别让用户以为图丢了。
     */
    val duplicates: List<String> = emptyList(),
    /**
     * 本轮分组来源（AI / RULE_FALLBACK / RULE_UNKNOWN / RULE_ONLY / NONE）；没跑 pipeline 时 null。
     * 进入 RULE_FALLBACK 时材料原文仍保留，恢复后可 retryAnalysis，不会重复入库。
     */
    val groupingSource: String? = null,
)

/**
 * 任务表。`submitMaterials` 立刻返回 jobId，A 轮询 [get]。
 *
 * 任务本身**不做持久化失误的补偿**：进程被杀时停在 RUNNING 的任务，下次启动时
 * 由 [recoverInterrupted] 统一标成 FAILED（错误码 `E_INVALID_ACTION`），A 侧表现为
 * 「这次送料没成功，重送一次」。不假装成功，也不无限挂着转圈。
 */
class JobStore(private val dir: File) {

    private val indexFile: File get() = File(dir, "jobs.json")

    @Synchronized
    fun create(sessionId: String, now: Long = System.currentTimeMillis()): Job {
        val rows = read()
        var jobId: String
        var candidate = now
        do {
            jobId = newJobId(candidate++)
        } while (rows.any { it.jobId == jobId })
        val job = Job(jobId = jobId, sessionId = sessionId, state = STATE_QUEUED, createdAt = now, updatedAt = now)
        // 只留最近 50 条，任务表不是审计日志
        write((rows + job).takeLast(MAX_ROWS))
        return job
    }

    @Synchronized
    fun get(jobId: String): Job? = read().firstOrNull { it.jobId == jobId }

    @Synchronized
    fun forSession(sessionId: String): List<Job> = read().filter { it.sessionId == sessionId }

    @Synchronized
    fun hasActive(sessionId: String): Boolean = forSession(sessionId).any { it.state in listOf(STATE_QUEUED, STATE_RUNNING) }

    @Synchronized
    fun hasActive(): Boolean = read().any { it.state in listOf(STATE_QUEUED, STATE_RUNNING) }

    /** 删除会话时一并去掉它的任务行，避免留下孤儿任务；返回删掉的条数。 */
    @Synchronized
    fun deleteSession(sessionId: String): Int {
        val rows = read()
        val remaining = rows.filterNot { it.sessionId == sessionId }
        val removed = rows.size - remaining.size
        if (removed > 0) write(remaining)
        return removed
    }

    @Synchronized
    fun running(jobId: String, now: Long = System.currentTimeMillis()): Job =
        update(jobId) { it.copy(state = STATE_RUNNING, updatedAt = now) }

    @Synchronized
    fun done(
        jobId: String,
        skipped: List<String> = emptyList(),
        truncated: List<String> = emptyList(),
        duplicates: List<String> = emptyList(),
        groupingSource: String? = null,
        now: Long = System.currentTimeMillis(),
    ): Job = update(jobId) {
        it.copy(
            state = STATE_DONE,
            error = null,
            updatedAt = now,
            skipped = skipped,
            truncated = truncated,
            duplicates = duplicates,
            groupingSource = groupingSource,
        )
    }

    @Synchronized
    fun failed(
        jobId: String,
        code: String,
        groupingSource: String? = null,
        now: Long = System.currentTimeMillis(),
    ): Job = update(jobId) {
        it.copy(state = STATE_FAILED, error = code, groupingSource = groupingSource, updatedAt = now)
    }

    /** 进程重启后调用：所有还挂在 QUEUED / RUNNING 的任务都算没做完。 */
    @Synchronized
    fun recoverInterrupted(now: Long = System.currentTimeMillis()): Int {
        val rows = read()
        val interrupted = rows.filter { it.state == STATE_QUEUED || it.state == STATE_RUNNING }
        if (interrupted.isEmpty()) return 0
        val patched = rows.map {
            if (it.state == STATE_QUEUED || it.state == STATE_RUNNING) {
                it.copy(state = STATE_FAILED, error = ErrorCode.INVALID_ACTION, updatedAt = now)
            } else {
                it
            }
        }
        write(patched)
        return interrupted.size
    }

    private fun update(jobId: String, block: (Job) -> Job): Job {
        val rows = read()
        val target = rows.firstOrNull { it.jobId == jobId }
            ?: throw EngineFailure(ErrorCode.NOT_FOUND, "任务不存在：$jobId")
        val next = block(target)
        write(rows.map { if (it.jobId == jobId) next else it })
        return next
    }

    private fun newJobId(now: Long): String {
        val date = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDate().toString().replace("-", "")
        val suffix = (now % 2_176_782_336L).toString(36).lowercase(Locale.ROOT).padStart(6, '0').takeLast(6)
        return "job_${date}_$suffix"
    }

    private fun read(): List<Job> {
        val file = indexFile
        if (!file.isFile) return emptyList()
        val root = runCatching { JSONObject(file.readText(Charsets.UTF_8)) }.getOrElse {
            throw EngineFailure(ErrorCode.SCHEMA_INVALID, "任务表损坏：jobs.json", it)
        }
        val array = root.optJSONArray("jobs") ?: return emptyList()
        return buildList {
            for (i in 0 until array.length()) {
                val row = array.optJSONObject(i) ?: continue
                add(
                    Job(
                        jobId = row.optString("job_id"),
                        sessionId = row.optString("session_id"),
                        state = row.optString("state"),
                        error = row.optString("error").takeIf { it.isNotEmpty() },
                        createdAt = row.optLong("created_at"),
                        updatedAt = row.optLong("updated_at"),
                        skipped = row.optJSONArray("skipped").toStringList(),
                        truncated = row.optJSONArray("truncated").toStringList(),
                        duplicates = row.optJSONArray("duplicates").toStringList(),
                        groupingSource = row.optString("grouping_source").takeIf { it.isNotEmpty() },
                    ),
                )
            }
        }
    }

    private fun JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        return buildList {
            for (i in 0 until length()) {
                val value = optString(i)
                if (value.isNotEmpty()) add(value)
            }
        }
    }

    private fun write(rows: List<Job>) {
        val array = JSONArray()
        rows.forEach { row ->
            array.put(
                JSONObject()
                    .put("job_id", row.jobId)
                    .put("session_id", row.sessionId)
                    .put("state", row.state)
                    .put("error", row.error ?: "")
                    .put("created_at", row.createdAt)
                    .put("updated_at", row.updatedAt)
                    .put("skipped", JSONArray(row.skipped))
                    .put("truncated", JSONArray(row.truncated))
                    .put("duplicates", JSONArray(row.duplicates))
                    .put("grouping_source", row.groupingSource ?: ""),
            )
        }
        dir.mkdirs()
        val tmp = File(dir, ".jobs-${System.nanoTime()}.json")
        tmp.writeText(JSONObject().put("jobs", array).toString(2), Charsets.UTF_8)
        if (!tmp.renameTo(indexFile)) {
            tmp.copyTo(indexFile, overwrite = true)
            tmp.delete()
        }
    }

    companion object {
        const val STATE_QUEUED = "QUEUED"
        const val STATE_RUNNING = "RUNNING"
        const val STATE_DONE = "DONE"
        const val STATE_FAILED = "FAILED"

        private const val MAX_ROWS = 50
    }
}
