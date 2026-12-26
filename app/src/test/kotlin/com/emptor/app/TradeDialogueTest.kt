package com.emptor.app

import com.emptor.app.ui.DataState
import com.emptor.app.ui.UiStatus
import com.emptor.app.ui.dialogue.DialogueIntake
import com.emptor.app.ui.navigation.AppNavigator
import com.emptor.app.ui.navigation.AppPage
import com.emptor.app.ui.dialogue.canSubmitDialogue
import com.emptor.app.ui.dialogue.orderedDialogueMaterials
import com.emptor.engine.api.AnalysisPhase
import com.emptor.engine.api.AnalysisStatus
import com.emptor.engine.api.JobState
import com.emptor.engine.api.JobStatus
import com.emptor.engine.api.MaterialInfo
import org.junit.Assert.*
import org.junit.Test
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.test.resetMain

class TradeDialogueTest {
    @Test fun retryChecksOnlyNewUserMessages() {
        fun turn(id: String, role: String) = com.emptor.engine.api.SessionChatMessage(id, "s", role, "预算500")
        val before = listOf(turn("1", "USER"), turn("2", "ASSISTANT"))
        assertFalse(com.emptor.app.ui.dialogue.containsSubmittedTurn(before, "2", "预算500"))
        assertFalse(com.emptor.app.ui.dialogue.containsSubmittedTurn(before + turn("3", "ASSISTANT"), "2", "预算500"))
        assertTrue(com.emptor.app.ui.dialogue.containsSubmittedTurn(before + turn("3", "USER"), "2", "预算500"))
    }


    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test
    fun originalTextReadUsesEngineAndRejectsOtherSessions() = kotlinx.coroutines.runBlocking {
        val dispatcher = kotlinx.coroutines.test.UnconfinedTestDispatcher()
        kotlinx.coroutines.Dispatchers.setMain(dispatcher)
        val models = TestViewModels()
        try {
            val active = com.emptor.app.domain.ActiveSession()
            val calls = java.util.concurrent.atomic.AtomicInteger()
            val engine = object : com.emptor.engine.api.EngineApi by com.emptor.app.fixture.AwaitingEngineApi() {
                override fun getMaterials(sessionId: String) = com.emptor.engine.api.EngineResult.Ok(
                    listOf(MaterialInfo("mt-local","TEXT","CHAT",1L,1,"PROMOTED")))
                override fun getMaterialText(materialId: String): com.emptor.engine.api.EngineResult<String> {
                    calls.incrementAndGet()
                    return com.emptor.engine.api.EngineResult.Ok("真实接口返回的原文")
                }
            }
            val vm = models.track(com.emptor.app.ui.materials.MaterialsViewModel(engine,active,com.emptor.app.domain.FeatureEvents()))
            active.activate("session-a")
            kotlinx.coroutines.withTimeout(5000) { vm.ui.first { it.materials.status == UiStatus.READY } }
            assertEquals(UiStatus.EMPTY,vm.readDialogueText("session-b","mt-local").status)
            assertEquals(UiStatus.EMPTY,vm.readDialogueText("session-a","mt-other").status)
            assertEquals(0,calls.get())
            assertEquals("真实接口返回的原文",vm.readDialogueText("session-a","mt-local").value)
            assertEquals(1,calls.get())
        } finally {
            models.close()
            kotlinx.coroutines.Dispatchers.resetMain()
        }
    }

    @Test
    fun timelineUsesEngineSequenceAndNeverShowsDeletedMaterials() {
        fun row(id:String,seq:Int,state:String="PROMOTED")=MaterialInfo(id,"TEXT","CHAT",seq.toLong(),seq,state)
        val actual=orderedDialogueMaterials(listOf(row("three",3),row("deleted",2,"DELETED"),row("one",1)))
        assertEquals(listOf("one","three"),actual.map{it.materialId})
    }
    @Test
    fun submissionRequiresLiveSessionAndReadyIntake() {
        val ready=DialogueIntake(textDraft="交易原文",intakeReady=true,taskRecoveryVerified=true,
            analysis=DataState(UiStatus.READY,AnalysisStatus(AnalysisPhase.NO_MATERIALS,0,0)))
        assertTrue(canSubmitDialogue(false,"ses",ready))
        assertFalse(canSubmitDialogue(true,"ses",ready))
        assertFalse(canSubmitDialogue(false,null,ready))
        assertFalse(canSubmitDialogue(false,"ses",ready.copy(textDraft=" ")))
        assertFalse(canSubmitDialogue(false,"ses",ready.copy(intakeReady=false)))
        assertFalse(canSubmitDialogue(false,"ses",ready.copy(uncertainSubmission=true)))
        assertFalse(canSubmitDialogue(false,"ses",ready.copy(taskRecoveryVerified=false)))
        assertFalse(canSubmitDialogue(false,"ses",ready.copy(recoverableJob=true)))
        assertFalse(canSubmitDialogue(false,"ses",ready.copy(analysis=DataState(UiStatus.ERROR))))
        assertFalse(canSubmitDialogue(false,"ses",ready.copy(job=DataState(UiStatus.ERROR))))
        assertFalse(canSubmitDialogue(false,"ses",ready.copy(job=DataState(UiStatus.READY,JobStatus("j",JobState.RUNNING)))))
        assertFalse(canSubmitDialogue(false,"ses",ready.copy(submission=DataState(UiStatus.LOADING))))
        assertFalse(canSubmitDialogue(false,"ses",ready.copy(analysis=DataState(UiStatus.READY,AnalysisStatus(AnalysisPhase.COMPLETE,1,0,ended=true)))))
    }
    @Test
    fun dialoguePreservesMaterialAndPointBackStack() {
        val nav=AppNavigator()
        nav.openSession("actual")
        nav.openDialogue()
        nav.openMaterial("m1")
        nav.back()
        assertEquals(AppPage.TradeDialogue,nav.page)
        nav.openPoint("p1")
        nav.openEvidence()
        nav.back()
        assertEquals(AppPage.Point("p1"),nav.page)
        nav.back()
        assertEquals(AppPage.TradeDialogue,nav.page)
        nav.back()
        assertEquals(AppPage.SessionDetail("actual"),nav.page)
    }
}
