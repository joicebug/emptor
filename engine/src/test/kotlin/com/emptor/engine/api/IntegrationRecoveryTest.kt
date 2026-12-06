package com.emptor.engine.api

import com.emptor.engine.analyze.ModelConfig
import com.emptor.engine.analyze.DirTextSource
import com.emptor.engine.analyze.PromptRepository
import com.emptor.engine.compare.CompareService
import com.emptor.engine.compare.ConfirmPointsStore
import com.emptor.engine.compare.ConfirmRules
import com.emptor.engine.compare.ConfirmedPoint
import com.emptor.engine.compare.DraftAnchor
import com.emptor.engine.store.SessionStore
import com.emptor.engine.store.JobStore
import kotlinx.coroutines.*
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class IntegrationRecoveryTest {
    @get:Rule val temp = TemporaryFolder()
    private fun <T> ok(result: EngineResult<T>): T = (result as EngineResult.Ok<T>).data

    @Test fun offlineInputStaysPendingAndHistoryIsReadOnly() = runBlocking {
        val api = EngineApiImpl(temp.root, { null }, runtimePipeline = { null }, modelConfigured = { false })
        val id = ok(api.createSession("交易"))
        assertEquals(AnalysisPhase.NO_MATERIALS, ok(api.getAnalysisStatus(id)).phase)
        val job = ok(api.submitMaterials(id, listOf(SubmitItem("TEXT", text = "运费条件"))))
        withTimeout(5000) {
            while (ok(api.getJobStatus(job)).state in listOf(JobState.QUEUED, JobState.RUNNING)) delay(10)
        }
        val status = ok(api.getAnalysisStatus(id))
        assertEquals(AnalysisPhase.MODEL_REQUIRED, status.phase)
        // 语义已拆：pendingCount 是「待确认的确认点数」，needsAnalysisCount 才是「还没分析的材料数」
        assertEquals(0, status.pendingCount)
        assertEquals(1, status.needsAnalysisCount)
        assertEquals("STAGING", ok(api.getMaterials(id)).single().state)
        assertEquals(1, ok(api.getJobStatus(job)).skipped.size)
        assertEquals(job, ok(api.listJobs(id)).single().jobId)
        ok(api.endSession(id))
        assertNotNull(ok(api.listSessions()).single().endedAt)
        assertTrue(ok(api.getAnalysisStatus(id)).ended)
        assertEquals("E_SESSION_ENDED", (api.submitMaterials(id, listOf(SubmitItem("TEXT", text = "其他"))) as EngineResult.Err).code)
        assertEquals("E_SESSION_ENDED", (api.setScreenRead(id, true) as EngineResult.Err).code)
    }

    @Test fun queuedJobBlocksDuplicateSubmissionAndEnd() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        try {
            val api = EngineApiImpl(temp.root, { null }, scope = scope)
            val first = ok(api.createSession("甲"))
            val second = ok(api.createSession("乙"))
            ok(api.submitMaterials(first, listOf(SubmitItem("TEXT", text = "甲"))))
            assertEquals("E_JOB_BUSY", (api.submitMaterials(second, listOf(SubmitItem("TEXT", text = "乙"))) as EngineResult.Err).code)
            assertEquals("E_JOB_BUSY", (api.endSession(first) as EngineResult.Err).code)
            testScheduler.advanceUntilIdle()
            ok(api.endSession(first))
        } finally { scope.cancel() }
    }

    @Test fun scopedPointsCannotReadOrUpdateAnotherSession() {
        val root = temp.root
        val reader = CompareService(root, null, PromptRepository(DirTextSource(root)), ConfirmRules(emptyList()))
        val api = EngineApiImpl(root, { null }, compare = reader)
        val a = ok(api.createSession("甲"))
        val b = ok(api.createSession("乙"))
        val store = ConfirmPointsStore(root)
        fun point(sid: String, title: String, id: String = "cp_0001") = ConfirmedPoint(id, sid, title,
            "COND", "MONEY", 2, "请确认条件", "PENDING", listOf(DraftAnchor("mt_0001", null, title)))
        store.save(a, listOf(point(a, "甲的条件")))
        store.save(b, listOf(point(b, "乙的条件")))
        assertEquals("甲的条件", ok(api.getPointDetail(a, "cp_0001")).title)
        assertEquals("乙的条件", ok(api.getPointDetail(b, "cp_0001")).title)
        assertTrue(api.getPointDetail("cp_0001") is EngineResult.Err)
        ok(api.recordAction(b, "cp_0001", "CONFIRMED"))
        assertEquals("PENDING", ok(api.getPointDetail(a, "cp_0001")).status)
        assertEquals("CONFIRMED", ok(api.getPointDetail(b, "cp_0001")).status)
        store.save(a, emptyList())
        assertEquals(1, store.load(a).size)
        store.save(a, listOf(point(a, "新条件", "cp_0002")), preserveUnmatched = true)
        assertEquals(2, store.load(a).size)
        reader.resolveEmptyRound(a)
        assertTrue(store.load(a).isEmpty())
        assertEquals(3, store.nextSeq(a))
        reader.resolveEmptyRound(b)
        assertEquals("CONFIRMED", store.load(b).single().status)
    }

    @Test fun sameMillisecondIdsRemainUnique() {
        val sessions = SessionStore(temp.root)
        val a = sessions.create("甲", 1700000000000L)
        val b = sessions.create("乙", 1700000000000L)
        assertNotEquals(a.sessionId, b.sessionId)
        val jobs = JobStore(temp.root)
        assertNotEquals(jobs.create(a.sessionId, 1700000000000L).jobId,
            jobs.create(a.sessionId, 1700000000000L).jobId)
    }

    @Test fun runtimeConfigRejectsCleartextAndInjection() {
        val good = ModelConfig("https://example.com/v1/", "test-only-key", "model")
        assertTrue(good.runtimeValid())
        assertEquals("https://example.com/v1/chat/completions", good.endpoint)
        assertFalse(good.copy(baseUrl = "http://example.com/v1").runtimeValid())
        assertFalse(good.copy(baseUrl = "https://user@example.com/v1").runtimeValid())
        assertFalse(good.copy(apiKey = "x\ny").runtimeValid())
        assertFalse(good.copy(apiKey = "").runtimeValid())
    }
}
