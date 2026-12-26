package com.emptor.app

import com.emptor.app.domain.ActiveSession
import com.emptor.app.domain.FeatureEvents
import com.emptor.app.domain.MemoryPendingMaterialStore
import com.emptor.app.domain.PendingMaterials
import com.emptor.app.domain.IntakeBatch
import com.emptor.app.ui.materials.MaterialsSection
import com.emptor.app.ui.materials.MaterialsViewModel
import com.emptor.engine.api.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.newSingleThreadContext
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class, DelicateCoroutinesApi::class, ExperimentalStdlibApi::class)
class SharedMaterialIntakeTest {
    private class FakeEngine : EngineApi {
        var submitted: List<SubmitItem> = emptyList()
        var terminalState = JobState.DONE
        override fun createSession(title: String) = EngineResult.Ok("ses_1")
        override fun setScreenRead(sessionId: String, enabled: Boolean) = EngineResult.Ok(Unit)
        override fun getMaterials(sessionId: String) = EngineResult.Ok(emptyList<MaterialInfo>())
        override fun listUnverifiedLeads(
            sessionId: String,
        ): EngineResult<List<com.emptor.engine.api.UnverifiedLead>> = EngineResult.Ok(emptyList())
        override fun getSessionSummary(sessionId: String) = EngineResult.Ok(
            SessionSummary(sessionId, SummaryState.EMPTY, 0, false, emptyList()),
        )
        override fun getPointDetail(pointId: String): EngineResult<ConfirmPoint> =
            EngineResult.Err("E_NOT_FOUND", "")
        override fun listPoints(sessionId: String): EngineResult<List<ConfirmPoint>> =
            EngineResult.Ok(emptyList())
        override fun getMaterialText(materialId: String): EngineResult<String> =
            EngineResult.Err("E_NOT_FOUND", "")
        override fun getMaterialLines(materialId: String): com.emptor.engine.api.EngineResult<com.emptor.engine.api.MaterialLines> = com.emptor.engine.api.EngineResult.Err("E_NOT_FOUND", "")
        override fun getAnchorImage(materialId: String, box: List<Double>?): EngineResult<AnchorImage> =
            EngineResult.Err("E_NO_IMAGE", "")
        override suspend fun submitMaterials(sessionId: String, items: List<SubmitItem>): EngineResult<String> {
            submitted = items
            return EngineResult.Ok("job_1")
        }
        override fun recordAction(pointId: String, action: String): EngineResult<ConfirmPoint> =
            EngineResult.Err("E_NOT_FOUND", "")
        override fun getJobStatus(jobId: String) = EngineResult.Ok(JobStatus(jobId, terminalState))
    }

    @Test fun incomingShareWaitsForExplicitSessionAndSubmission() = runBlocking {
        val main = newSingleThreadContext("intake-test-main")
        Dispatchers.setMain(main)
        val models = TestViewModels()
        try { withContext(main) {
            val active = ActiveSession()
            val engine = FakeEngine()
            val model = models.track(MaterialsViewModel(engine, active, FeatureEvents()))
            val share = listOf(SubmitItem("IMAGE", uri = "content://share/1", trigger = "USER_SHARE"))
            model.receiveSharedItems(share)
            withTimeout(3000L) { model.ui.first { it.pendingShare == share && it.preparingImages == 0 } }
            assertEquals(share, model.ui.value.pendingShare)
            assertEquals(MaterialsSection.ADD, model.ui.value.selectedSection)
            assertTrue(engine.submitted.isEmpty())

            active.activate("ses_1")
            yield()
            withTimeout(3000L) { model.ui.first { it.pendingShare == share } }
            assertTrue(engine.submitted.isEmpty())
            withTimeout(3000L) { model.ui.first { it.intakeReady && it.taskRecoveryVerified && it.analysis.status == com.emptor.app.ui.UiStatus.READY } }
            model.submitPendingShare()
            assertEquals(MaterialsSection.ADD, model.ui.value.selectedSection)
            withTimeout(3000L) { model.ui.first { it.pendingShare.isEmpty() && it.submission?.value == "job_1" } }
            assertEquals(share.map { it.copy(stageOnly = true) }, engine.submitted)
        } } finally {
            models.close()
            Dispatchers.resetMain()
            main.close()
        }
    }

    @Test fun incomingShareNeverAutomaticallySubmitsToExistingTransaction() = runBlocking {
        val main = newSingleThreadContext("intake-test-main")
        Dispatchers.setMain(main)
        val models = TestViewModels()
        try { withContext(main) {
            val active = ActiveSession("ses_1")
            val engine = FakeEngine()
            val model = models.track(MaterialsViewModel(engine, active, FeatureEvents()))
            val share = listOf(SubmitItem("TEXT", text = "test-only", trigger = "USER_SHARE"))
            model.receiveSharedItems(share)
            withTimeout(3000L) { model.ui.first { it.pendingShare == share && it.preparingImages == 0 } }
            assertEquals(share, model.ui.value.pendingShare)
            assertTrue(engine.submitted.isEmpty())
            active.activate("ses_2")
            yield()
            withTimeout(3000L) { model.ui.first { it.pendingShare == share } }
            assertTrue(engine.submitted.isEmpty())
            withTimeout(3000L) { model.ui.first { it.intakeReady && it.taskRecoveryVerified && it.analysis.status == com.emptor.app.ui.UiStatus.READY } }
            model.submitPendingShare()
            withTimeout(3000L) { model.ui.first { it.submission?.value == "job_1" } }
            assertEquals(share.map { it.copy(stageOnly = true) }, engine.submitted)
        } } finally {
            models.close()
            Dispatchers.resetMain()
            main.close()
        }
    }

    @Test fun stagedImagesKeepTheirTriggerAndAreReleasedOnlyOnCompletedJob() = runBlocking {
        val main = newSingleThreadContext("intake-test-main")
        Dispatchers.setMain(main)
        val models = TestViewModels()
        try { withContext(main) {
            val engine = FakeEngine()
            val released = kotlinx.coroutines.CompletableDeferred<List<String>>()
            val model = models.track(MaterialsViewModel(engine, ActiveSession("ses_1"), FeatureEvents(),
                stageImages = { listOf("content://private/staged") },
                releaseImages = { released.complete(it) }))
            model.prepareImages(listOf("content://sender/image"), "USER_CAPTURE")
            withTimeout(3000L) { model.ui.first { it.preparingImages == 0 && it.pendingShare.isNotEmpty() } }
            assertTrue(engine.submitted.isEmpty())
            assertTrue(!released.isCompleted)
            withTimeout(3000L) { model.ui.first { it.intakeReady && it.taskRecoveryVerified && it.analysis.status == com.emptor.app.ui.UiStatus.READY } }
            model.submitPendingShare()
            assertEquals(listOf("content://private/staged"), withTimeout(3000L) { released.await() })
            assertEquals(listOf(SubmitItem("IMAGE", uri = "content://private/staged", trigger = "USER_CAPTURE",
                provenance = "OBSERVED", stageOnly = true)), engine.submitted)
        } } finally {
            models.close()
            Dispatchers.resetMain()
            main.close()
        }
    }

    @Test fun failedJobReturnsStagedInputsForExplicitRetry() = runBlocking {
        val main = newSingleThreadContext("intake-test-main")
        Dispatchers.setMain(main)
        val models = TestViewModels()
        try { withContext(main) {
            val engine = FakeEngine().apply { terminalState = JobState.FAILED }
            val model = models.track(MaterialsViewModel(engine, ActiveSession("ses_1"), FeatureEvents()))
            val items = listOf(SubmitItem("IMAGE", uri = "content://private/staged", trigger = "USER_SHARE"))
            model.receiveSharedItems(items)
            withTimeout(3000L) { model.ui.first { it.pendingShare == items && it.preparingImages == 0 } }
            withTimeout(3000L) { model.ui.first { it.intakeReady && it.taskRecoveryVerified && it.analysis.status == com.emptor.app.ui.UiStatus.READY } }
            model.submitPendingShare()
            withTimeout(3000L) { model.ui.first { it.job?.value?.state == JobState.FAILED && it.pendingShare == items } }
            assertEquals(items, model.ui.value.pendingShare)
        } } finally {
            models.close()
            Dispatchers.resetMain()
            main.close()
        }
    }

    @Test fun processRecreationRestoresUnassignedAndSessionBoundInputsWithoutSending() = runBlocking {
        val main = newSingleThreadContext("intake-test-main")
        Dispatchers.setMain(main)
        val models = TestViewModels()
        try { withContext(main) {
            val store = MemoryPendingMaterialStore()
            val image = SubmitItem("IMAGE", uri = "content://private/staged")
            val text = SubmitItem("TEXT", text = "test-only")
            store.save(PendingMaterials(listOf(image), listOf(IntakeBatch("local-1", "ses_1", listOf(text)))))
            val active = ActiveSession("ses_2")
            val engine = FakeEngine()
            val model = models.track(MaterialsViewModel(engine, active, FeatureEvents(), pendingStore = store))
            withTimeout(3000L) { model.ui.first { it.intakeReady && it.pendingOtherSessions == 1 } }
            assertEquals(listOf(image), model.ui.value.pendingShare)
            assertTrue(engine.submitted.isEmpty())
            active.activate("ses_1")
            yield()
            withTimeout(3000L) { model.ui.first { it.uncertainSubmission && it.pendingShare.contains(text) } }
            assertEquals(listOf(image, text), model.ui.value.pendingShare)
            assertTrue(engine.submitted.isEmpty())
        } } finally {
            models.close()
            Dispatchers.resetMain()
            main.close()
        }
    }
}
