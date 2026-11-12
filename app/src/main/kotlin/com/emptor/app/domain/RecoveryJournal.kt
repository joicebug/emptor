package com.emptor.app.domain

import android.content.Context

/**
 * Local recovery journal: persists only IDs created by D, never material bytes or inferred status.
 * Restoring an ID does not imply the server still has the session or job.
 */
data class PendingJobRef(val sessionId: String, val jobId: String)

interface RecoveryJournal {
    fun lastSessionId(): String?
    fun pendingJob(): PendingJobRef?
    fun saveSession(sessionId: String)
    fun savePendingJob(record: PendingJobRef)
    fun clearPendingJob(jobId: String)
}

class PrivateRecoveryJournal(context: Context) : RecoveryJournal {
    private val prefs = context.applicationContext.getSharedPreferences(
        "emptor_recovery_v1", Context.MODE_PRIVATE,
    )

    override fun lastSessionId(): String? = prefs.getString("session_id", null)
        ?.takeIf(String::isNotBlank)

    override fun pendingJob(): PendingJobRef? {
        val session = prefs.getString("job_session_id", null)?.takeIf(String::isNotBlank)
        val job = prefs.getString("job_id", null)?.takeIf(String::isNotBlank)
        return if (session != null && job != null) PendingJobRef(session, job) else null
    }

    override fun saveSession(sessionId: String) {
        require(sessionId.isNotBlank())
        prefs.edit().putString("session_id", sessionId).apply()
    }

    override fun savePendingJob(record: PendingJobRef) {
        require(record.sessionId.isNotBlank() && record.jobId.isNotBlank())
        prefs.edit().putString("job_session_id", record.sessionId)
            .putString("job_id", record.jobId).apply()
    }

    override fun clearPendingJob(jobId: String) {
        if (pendingJob()?.jobId == jobId) {
            prefs.edit().remove("job_session_id").remove("job_id").apply()
        }
    }
}

/** Deterministic test journal; no Android context or fake D results required. */
class MemoryRecoveryJournal : RecoveryJournal {
    private var session: String? = null
    private var job: PendingJobRef? = null
    override fun lastSessionId() = session
    override fun pendingJob() = job
    override fun saveSession(sessionId: String) {
        require(sessionId.isNotBlank())
        session = sessionId
    }
    override fun savePendingJob(record: PendingJobRef) {
        require(record.sessionId.isNotBlank() && record.jobId.isNotBlank())
        job = record
    }
    override fun clearPendingJob(jobId: String) {
        if (job?.jobId == jobId) job = null
    }
}
