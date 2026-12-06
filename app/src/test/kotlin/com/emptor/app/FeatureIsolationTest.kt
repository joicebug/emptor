package com.emptor.app

import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import com.emptor.app.domain.ActiveSession
import com.emptor.app.domain.FeatureEvents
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
import com.emptor.engine.api.SummaryItem
import com.emptor.engine.api.SummaryState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.joinAll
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class, DelicateCoroutinesApi::class, ExperimentalStdlibApi::class)
class FeatureIsolationTest {
    private class FakeEngine : EngineApi {
        val summaryReads = AtomicInteger()
        val materialReads = AtomicInteger()
        val point = ConfirmPoint(
            "cp1", "ses_A", "待确认事项", "COND", "MONEY", 1,
            "请确认一下", "PENDING", emptyList(),
        )
        override fun createSession(title: String) = EngineResult.Ok("ses_created")
        override fun setScreenRead(sessionId: String, enabled: Boolean) = EngineResult.Ok(Unit)
        override fun getMaterials(sessionId: String): EngineResult<List<MaterialInfo>> {
            materialReads.incrementAndGet()
            return EngineResult.Ok(listOf(
                MaterialInfo("m_" + sessionId, "IMAGE", "CHAT", 0L, 1, "PROMOTED"),
            ))
        }
        override fun getSessionSummary(sessionId: String): EngineResult<SessionSummary> {
            summaryReads.incrementAndGet()
            return EngineResult.Ok(SessionSummary(
                sessionId, SummaryState.READY, 1, false,
                listOf(SummaryItem("cp1", "待确认事项", "MONEY", 1, "请确认一下")),
            ))
        }
        override fun getPointDetail(pointId: String) = EngineResult.Ok(point)
        override fun listPoints(sessionId: String) = EngineResult.Ok(listOf(point))
        override fun getMaterialText(materialId: String) = EngineResult.Ok("4500包邮")
        override fun getMaterialLines(materialId: String): com.emptor.engine.api.EngineResult<com.emptor.engine.api.MaterialLines> = com.emptor.engine.api.EngineResult.Err("E_NOT_FOUND", "")
        override fun listUnverifiedLeads(sessionId: String) =
            EngineResult.Ok(emptyList<com.emptor.engine.api.UnverifiedLead>())
        override fun getAnchorImage(materialId: String, box: List<Double>?) =
            EngineResult.Ok(AnchorImage("/tmp/fake.png", box))
        override suspend fun submitMaterials(sessionId: String, items: List<SubmitItem>) =
            EngineResult.Ok("job1")
        override fun recordAction(pointId: String, action: String) =
            EngineResult.Ok(point.copy(status = action))
        override fun getJobStatus(jobId: String) =
            EngineResult.Ok(JobStatus(jobId, JobState.DONE))
    }

    @Test
    fun sessionIdentityChangesResetIndependentFeatureData() = runBlocking {
        val main = newSingleThreadContext("feature-isolation-main")
        Dispatchers.setMain(main)
        val store = ViewModelStore()
        val jobs = mutableListOf<Job>()
        try {
            val active = ActiveSession()
            val events = FeatureEvents()
            val engine = FakeEngine()
            val decisions = DecisionViewModel(engine, active, events)
            val materials = MaterialsViewModel(engine, active, events)
            val sessions = SessionViewModel(engine, active)
            store.put("decisions", decisions)
            store.put("materials", materials)
            store.put("sessions", sessions)
            jobs += listOfNotNull(decisions.viewModelScope.coroutineContext[Job],
                materials.viewModelScope.coroutineContext[Job], sessions.viewModelScope.coroutineContext[Job])

            assertNull(sessions.ui.value.sessionId)
            withContext(main) { active.activate("ses_A") }
            withTimeout(4_000L) {
                decisions.ui.first {
                    it.summary.status == UiStatus.READY &&
                        it.summary.value?.sessionId == "ses_A"
                }
                materials.ui.first {
                    it.materials.status == UiStatus.READY &&
                        it.materials.value?.firstOrNull()?.materialId == "m_ses_A"
                }
            }

            withContext(main) { decisions.loadPoint("cp1") }
            withTimeout(4_000L) { decisions.ui.first { it.detail.status == UiStatus.READY } }
            withContext(main) { active.activate("ses_B") }
            withTimeout(4_000L) {
                decisions.ui.first { it.summary.value?.sessionId == "ses_B" }
                materials.ui.first {
                    it.materials.value?.firstOrNull()?.materialId == "m_ses_B"
                }
                sessions.ui.first { it.sessionId == "ses_B" }
            }
            assertNull(decisions.ui.value.pointId)
            assertNull(materials.ui.value.previewMaterial)
            assertEquals("ses_B", sessions.ui.value.sessionId)
        } finally {
            store.clear()
            jobs.joinAll()
            Dispatchers.resetMain()
            main.close()
        }
    }

    @Test
    fun completedMaterialsJobNotifiesDecisionsWithoutCrossViewModelCall() = runBlocking {
        val main = newSingleThreadContext("feature-isolation-main")
        Dispatchers.setMain(main)
        val store = ViewModelStore()
        val jobs = mutableListOf<Job>()
        try {
            val active = ActiveSession()
            val events = FeatureEvents()
            val engine = FakeEngine()
            val decisions = DecisionViewModel(engine, active, events)
            val materials = MaterialsViewModel(engine, active, events)
            store.put("decisions", decisions)
            store.put("materials", materials)
            jobs += listOfNotNull(decisions.viewModelScope.coroutineContext[Job], materials.viewModelScope.coroutineContext[Job])
            withContext(main) { active.activate("ses_A") }
            withTimeout(4_000L) {
                decisions.ui.first { it.summary.status == UiStatus.READY }
                materials.ui.first { it.materials.status == UiStatus.READY && it.intakeReady && it.taskRecoveryVerified && it.analysis.status == com.emptor.app.ui.UiStatus.READY }
            }
            val before = engine.summaryReads.get()
            withContext(main) { materials.submitText("真实文字") }
            withTimeout(4_000L) {
                materials.ui.first { it.job?.value?.state == JobState.DONE }
                decisions.ui.first { engine.summaryReads.get() > before && it.points.status == UiStatus.READY }
            }
            assertTrue(engine.summaryReads.get() > before)
            assertEquals("ses_A", active.id.value)
        } finally {
            store.clear()
            jobs.joinAll()
            Dispatchers.resetMain()
            main.close()
        }
    }
}
