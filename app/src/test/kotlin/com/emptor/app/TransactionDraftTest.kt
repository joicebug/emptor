package com.emptor.app

import com.emptor.app.domain.ActiveSession
import com.emptor.app.domain.FeatureEvents
import com.emptor.app.domain.MemoryTransactionDraftStore
import com.emptor.app.fixture.AwaitingEngineApi
import com.emptor.app.ui.materials.MaterialsViewModel
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

class TransactionDraftTest {
    @Test
    fun clearingSubmittedContentDoesNotDeleteNewerOrOtherDrafts() {
        val store = MemoryTransactionDraftStore()
        store.write("a","sent")
        store.write("b","other")
        store.write("a","newer")
        store.clearIfEqual("a","sent")
        assertEquals("newer",store.read("a"))
        store.clearIfEqual("a","newer")
        assertEquals("",store.read("a"))
        assertEquals("other",store.read("b"))
    }

    @OptIn(ExperimentalCoroutinesApi::class, DelicateCoroutinesApi::class, ExperimentalStdlibApi::class)
    @Test
    fun draftSurvivesSwitchAndViewModelRecreation() = runBlocking {
        val main = newSingleThreadContext("draft-main")
        Dispatchers.setMain(main)
        val store = MemoryTransactionDraftStore()
        val models = TestViewModels()
        try {
            val active = ActiveSession()
            val engine = AwaitingEngineApi()
            val vm = withContext(main) { models.track(MaterialsViewModel(engine,active,FeatureEvents(),draftStore=store)) }
            withContext(main) { active.activate("a") }
            withTimeout(5000) { vm.ui.first { it.intakeReady && it.taskRecoveryVerified } }
            withContext(main) { vm.updateTextDraft("first draft") }
            withContext(main) { active.activate("b") }
            withTimeout(5000) { vm.ui.first { it.textDraft.isEmpty() && it.taskRecoveryVerified } }
            withContext(main) { vm.updateTextDraft("second draft") }
            withContext(main) { active.activate("a") }
            withTimeout(5000) { vm.ui.first { it.textDraft=="first draft" } }
            val recreated = withContext(main) { models.track(MaterialsViewModel(engine,active,FeatureEvents(),draftStore=store)) }
            withTimeout(5000) { recreated.ui.first { it.textDraft=="first draft" } }
            assertEquals("second draft",store.read("b"))
        } finally {
            models.close()
            Dispatchers.resetMain()
            main.close()
        }
    }
}
