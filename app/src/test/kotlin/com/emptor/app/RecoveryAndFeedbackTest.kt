package com.emptor.app

import com.emptor.app.data.PointAction
import com.emptor.app.domain.ActiveSession
import com.emptor.app.domain.FeatureEvents
import com.emptor.app.domain.MemoryRecoveryJournal
import com.emptor.app.domain.PendingJobRef
import com.emptor.app.ui.UiStatus
import com.emptor.app.ui.decision.DecisionViewModel
import com.emptor.app.ui.materials.MaterialsViewModel
import com.emptor.app.ui.session.SessionViewModel
import com.emptor.engine.api.AnchorImage
import com.emptor.engine.api.ConfirmPoint
import com.emptor.engine.api.EngineApi
import com.emptor.engine.api.EngineResult
import com.emptor.engine.api.JobState
import com.emptor.engine.api.JobStatus
import com.emptor.engine.api.MaterialInfo
import com.emptor.engine.api.SessionSummary
import com.emptor.engine.api.SubmitItem
import com.emptor.engine.api.SummaryState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.newSingleThreadContext
import kotlinx.coroutines.withContext
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class, DelicateCoroutinesApi::class, ExperimentalStdlibApi::class)
class RecoveryAndFeedbackTest {
    private class FakeEngine : EngineApi {
        var statusResult: EngineResult<JobStatus> = EngineResult.Err(
            "E_NOT_CONNECTED", "internal",
        )
        var actionResult: EngineResult<ConfirmPoint> = EngineResult.Err(
            "E_NOT_CONNECTED", "internal",
        )
        var actionCalls = 0
        var jobCalls = 0

        val pendingPoint = ConfirmPoint(
            "cp-1", "ses-1", "确认交易条件", "COND", "MONEY", 2,
            "请确认具体条款", "PENDING", emptyList(), groupKey = "g_test",
        )
        override fun createSession(title: String): EngineResult<String> =
            EngineResult.Ok("ses-1")
        override fun setScreenRead(sessionId: String, enabled: Boolean): EngineResult<Unit> =
            EngineResult.Ok(Unit)
        override fun getMaterials(sessionId: String): EngineResult<List<MaterialInfo>> =
            EngineResult.Ok(emptyList())
        override fun listUnverifiedLeads(
            sessionId: String,
        ): EngineResult<List<com.emptor.engine.api.UnverifiedLead>> = EngineResult.Ok(emptyList())
        override fun getSessionSummary(sessionId: String): EngineResult<SessionSummary> =
            EngineResult.Ok(SessionSummary(sessionId, SummaryState.EMPTY, 0, false, emptyList()))
        override fun getPointDetail(pointId: String): EngineResult<ConfirmPoint> =
            EngineResult.Ok(pendingPoint)
        override fun listPoints(sessionId: String): EngineResult<List<ConfirmPoint>> =
            EngineResult.Ok(listOf(pendingPoint))
        override fun getMaterialText(materialId: String): EngineResult<String> =
            EngineResult.Ok("4500包邮")
        override fun getMaterialLines(materialId: String): com.emptor.engine.api.EngineResult<com.emptor.engine.api.MaterialLines> = com.emptor.engine.api.EngineResult.Err("E_NOT_FOUND", "")
        override fun getAnchorImage(materialId: String, box: List<Double>?): EngineResult<AnchorImage> =
            EngineResult.Err("E_NO_IMAGE", "missing")
        override suspend fun submitMaterials(
            sessionId: String, items: List<SubmitItem>,
        ): EngineResult<String> = EngineResult.Ok("job-1")
        override fun recordAction(pointId: String, action: String): EngineResult<ConfirmPoint> {
            actionCalls++
            return actionResult
        }
        override fun getJobStatus(jobId: String): EngineResult<JobStatus> {
            jobCalls++
            return statusResult
        }
    }

    @Test
    fun persistedIdentifiersAreDGeneratedAndNotConfusedWithJobCompletion() = runBlocking {
        val main = newSingleThreadContext("recovery-test-main")
        Dispatchers.setMain(main)
        val models = TestViewModels()
        try {
            val journal = MemoryRecoveryJournal()
            journal.saveSession("ses-1")
            journal.savePendingJob(PendingJobRef("ses-1", "job-1"))
            val engine = FakeEngine()
            val active = ActiveSession()
            val session = withContext(main) { models.track(SessionViewModel(engine, active, journal)) }
            assertNull(active.id.value)
            assertEquals("ses-1", session.ui.value.recoverableSessionId)

            withContext(main) { session.restoreSavedSession() }
            assertEquals("ses-1", active.id.value)
            assertNull(session.ui.value.sessionNotice)

            val materials = withContext(main) { models.track(MaterialsViewModel(engine, active, FeatureEvents(), journal)) }
            withTimeout(4000L) { materials.ui.first { it.taskRecoveryVerified } }
            assertEquals("job-1", materials.ui.value.recoverableJob?.jobId)
            assertNull(materials.ui.value.job) // nothing is assumed from the stored job ID
            withContext(main) { materials.retryPendingJob() }
            withTimeout(4000L) {
                materials.ui.first { it.job?.status == UiStatus.ERROR }
            }
            assertEquals("job-1", journal.pendingJob()?.jobId)
            assertEquals(1, engine.jobCalls)

            engine.statusResult = EngineResult.Ok(JobStatus("job-1", JobState.DONE))
            withContext(main) { materials.retryPendingJob() }
            withTimeout(4000L) {
                materials.ui.first { it.job?.value?.state == JobState.DONE && it.recoverableJob == null }
            }
            assertNull(journal.pendingJob())
            assertNull(materials.ui.value.recoverableJob)
        } finally {
            models.close()
            Dispatchers.resetMain()
            main.close()
        }
    }

    @Test
    fun feedbackOnlyChangesAfterConfirmedEngineResultIncludingSupplemented() = runBlocking {
        val main = newSingleThreadContext("recovery-test-main")
        Dispatchers.setMain(main)
        val models = TestViewModels()
        try {
            val engine = FakeEngine()
            val model = withContext(main) { models.track(DecisionViewModel(engine, ActiveSession("ses-1"), FeatureEvents())) }
            withTimeout(4000L) {
                model.ui.first { it.summary.value?.sessionId == "ses-1" }
            }
            withContext(main) { model.loadPoint("cp-1") }
            withTimeout(4000L) {
                model.ui.first { it.detail.status == UiStatus.READY }
            }
            withContext(main) { model.recordAction("cp-1", PointAction.SUPPLEMENTED) }
            withTimeout(4000L) {
                model.ui.first { it.actionError }
            }
            assertEquals("PENDING", model.ui.value.detail.value?.status)
            assertFalse(model.ui.value.actionSubmitting)
            assertEquals(1, engine.actionCalls)

            engine.actionResult = EngineResult.Ok(engine.pendingPoint.copy(status = "SUPPLEMENTED"))
            withContext(main) { model.recordAction("cp-1", PointAction.SUPPLEMENTED) }
            withTimeout(4000L) {
                model.ui.first { it.detail.value?.status == "SUPPLEMENTED" }
            }
            assertEquals(2, engine.actionCalls)
            assertFalse(model.ui.value.actionError)
            assertTrue(model.ui.value.actionNotice!!.contains("已记录"))
        } finally {
            models.close()
            Dispatchers.resetMain()
            main.close()
        }
    }

    @Test
    fun forgettingLocalJobNeverClaimsTheBackendWasCancelled() {
        val journal = MemoryRecoveryJournal()
        journal.savePendingJob(PendingJobRef("ses-1", "job-1"))
        journal.clearPendingJob("other-job")
        assertEquals("job-1", journal.pendingJob()?.jobId)
        journal.clearPendingJob("job-1")
        assertNull(journal.pendingJob())
    }
}
