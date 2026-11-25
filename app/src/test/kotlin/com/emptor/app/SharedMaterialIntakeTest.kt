package com.emptor.app

import com.emptor.app.domain.ActiveSession
import com.emptor.app.domain.FeatureEvents
import com.emptor.app.ui.materials.MaterialsSection
import com.emptor.app.ui.materials.MaterialsViewModel
import com.emptor.engine.api.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SharedMaterialIntakeTest {
    private class FakeEngine : EngineApi {
        var submitted: List<SubmitItem> = emptyList()
        override fun createSession(title: String) = EngineResult.Ok("ses_1")
        override fun setScreenRead(sessionId: String, enabled: Boolean) = EngineResult.Ok(Unit)
        override fun getMaterials(sessionId: String) = EngineResult.Ok(emptyList<MaterialInfo>())
        override fun getSessionSummary(sessionId: String) = EngineResult.Ok(
            SessionSummary(sessionId, SummaryState.EMPTY, 0, false, emptyList()),
        )
        override fun getPointDetail(pointId: String): EngineResult<ConfirmPoint> =
            EngineResult.Err("E_NOT_FOUND", "")
        override fun listPoints(sessionId: String): EngineResult<List<ConfirmPoint>> =
            EngineResult.Ok(emptyList())
        override fun getMaterialText(materialId: String): EngineResult<String> =
            EngineResult.Err("E_NOT_FOUND", "")
        override fun getAnchorImage(materialId: String, box: List<Double>?): EngineResult<AnchorImage> =
            EngineResult.Err("E_NO_IMAGE", "")
        override suspend fun submitMaterials(sessionId: String, items: List<SubmitItem>): EngineResult<String> {
            submitted = items
            return EngineResult.Ok("job_1")
        }
        override fun recordAction(pointId: String, action: String): EngineResult<ConfirmPoint> =
            EngineResult.Err("E_NOT_FOUND", "")
        override fun getJobStatus(jobId: String) = EngineResult.Ok(JobStatus(jobId, JobState.DONE))
    }

    @Test fun incomingShareWaitsForExplicitSessionAndSubmission() = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val models = TestViewModels()
        try {
            val active = ActiveSession()
            val engine = FakeEngine()
            val model = models.track(MaterialsViewModel(engine, active, FeatureEvents()))
            val share = listOf(SubmitItem("IMAGE", uri = "content://share/1", trigger = "USER_SHARE"))
            model.receiveSharedItems(share)
            assertEquals(share, model.ui.value.pendingShare)
            assertEquals(MaterialsSection.ADD, model.ui.value.selectedSection)
            assertTrue(engine.submitted.isEmpty())

            active.activate("ses_1")
            withTimeout(3000L) { model.ui.first { it.pendingShare == share } }
            assertTrue(engine.submitted.isEmpty())
            model.submitPendingShare()
            assertEquals(MaterialsSection.TASKS, model.ui.value.selectedSection)
            withTimeout(3000L) { model.ui.first { it.pendingShare.isEmpty() && it.submission?.value == "job_1" } }
            assertEquals(share, engine.submitted)
        } finally {
            models.close()
            Dispatchers.resetMain()
        }
    }
}
