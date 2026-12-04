package com.emptor.app

import com.emptor.app.domain.ActiveSession
import com.emptor.app.domain.FeatureEvents
import com.emptor.app.ui.UiStatus
import com.emptor.app.ui.materials.MaterialsViewModel
import com.emptor.app.ui.session.SessionViewModel
import com.emptor.engine.api.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Real D implementation and temporary disk, no external model/network, no production records. */
class OfflineDialogueIntegrationTest {
    @get:Rule val tmp = TemporaryFolder()

    @OptIn(ExperimentalCoroutinesApi::class, DelicateCoroutinesApi::class, ExperimentalStdlibApi::class)
    @Test
    fun actualEngineAcceptsTextAndPreservesOriginalAndEndedSession() = runBlocking {
        val main = newSingleThreadContext("offline-dialogue-main")
        Dispatchers.setMain(main)
        val models = TestViewModels()
        val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val engine = EngineApiImpl(tmp.root, uriReader = { null }, scope = engineScope, modelConfigured = { false })
            val active = ActiveSession()
            val sessions = models.track(SessionViewModel(engine,active))
            val materials = models.track(MaterialsViewModel(engine,active,FeatureEvents()))
            withContext(main) { sessions.createSession("离线集成测试") }
            val id = withTimeout(8000) { sessions.ui.first { it.sessionId != null && !it.changing } }.sessionId!!
            withTimeout(8000) { materials.ui.first { it.intakeReady && it.taskRecoveryVerified && it.analysis.status == UiStatus.READY } }
            val original = "测试原文：报价 4500 元，运费到付。"
            withContext(main) {
                materials.updateTextDraft(original)
                materials.submitText(original)
            }
            val result = withTimeout(12000) { materials.ui.first {
                it.job?.value?.state == JobState.DONE && it.materials.status == UiStatus.READY &&
                    it.recoverableJob == null && it.analysis.value?.phase == AnalysisPhase.MODEL_REQUIRED
            } }
            val row = result.materials.value!!.single()
            assertEquals("TEXT", row.kind)
            assertEquals(original, materials.readDialogueText(id,row.materialId).value)
            assertEquals("", result.textDraft)
            assertEquals(AnalysisPhase.MODEL_REQUIRED,result.analysis.value!!.phase)
            assertEquals("本次新增 1 份 · 已存在 0 份",result.receiptText)
            val previousJob=result.job?.value?.jobId
            withContext(main) { materials.submitText(original) }
            val duplicate=withTimeout(12000) { materials.ui.first {
                it.job?.value?.jobId != previousJob && it.job?.value?.state==JobState.DONE &&
                    it.recoverableJob==null && it.materials.status==UiStatus.READY &&
                    it.receiptText=="本次新增 0 份 · 已存在 1 份"
            } }
            assertEquals(listOf(row.materialId),duplicate.job?.value?.duplicates)
            assertEquals(1,duplicate.materials.value!!.size)
            assertTrue(duplicate.pendingShare.isEmpty())
            assertTrue(engine.endSession(id) is EngineResult.Ok)
            assertTrue(engine.submitMaterials(id,listOf(SubmitItem("TEXT",text="不得写入历史交易"))) is EngineResult.Err)
            assertEquals(1,(engine.getMaterials(id) as EngineResult.Ok).data.size)
            assertEquals(original,(engine.getMaterialText(row.materialId) as EngineResult.Ok).data)
        } finally {
            models.close()
            engineScope.coroutineContext[Job]?.cancelAndJoin()
            Dispatchers.resetMain()
            main.close()
        }
    }
}
