package com.emptor.engine.store

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/** 一次送料任务。`DONE` 现在的含义是「材料已全部入库」，分析接入后才会含义前移。 */
data class Job(
    val jobId: String,
    val sessionId: String,
    val state: String,          // QUEUED / RUNNING / DONE / FAILED
    val error: String? = null,  // FAILED 时给错误码，A 只做兜底展示
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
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
        do {
            jobId = newJobId(now)
        } while (rows.any { it.jobId == jobId })
        val job = Job(jobId = jobId, sessionId = sessionId, state = STATE_QUEUED, createdAt = now, updatedAt = now)
        // 只留最近 50 条，任务表不是审计日志
        write((rows + job).takeLast(MAX_ROWS))
        return job
    }

    @Synchronized
    fun get(jobId: String): Job? = read().firstOrNull { it.jobId == jobId }

    @Synchronized
    fun running(jobId: String, now: Long = System.currentTimeMillis()): Job =
        update(jobId) { it.copy(state = STATE_RUNNING, updatedAt = now) }

    @Synchronized
    fun done(jobId: String, now: Long = System.currentTimeMillis()): Job =
        update(jobId) { it.copy(state = STATE_DONE, error = null, updatedAt = now) }

    @Synchronized
    fun failed(jobId: String, code: String, now: Long = System.currentTimeMillis()): Job =
        update(jobId) { it.copy(state = STATE_FAILED, error = code, updatedAt = now) }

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
                    ),
                )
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
                    .put("updated_at", row.updatedAt),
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