package com.emptor.app

import com.emptor.app.domain.ActiveSession
import com.emptor.app.domain.FeatureEvents
import com.emptor.app.fixture.AwaitingEngineApi
import com.emptor.app.ui.decision.DecisionSection
import com.emptor.app.ui.decision.DecisionViewModel
import com.emptor.app.ui.materials.MaterialsSection
import com.emptor.app.ui.materials.MaterialsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.newSingleThreadContext
import kotlinx.coroutines.withContext
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Internal left navigation cannot mutate the other feature or the active session. */
@OptIn(ExperimentalCoroutinesApi::class, DelicateCoroutinesApi::class, ExperimentalStdlibApi::class)
class FeatureSidebarSectionTest {
    @Test
    fun eachFeatureSelectsOnlyItsOwnSubpage() = runBlocking {
        val main = newSingleThreadContext("sidebar-main")
        Dispatchers.setMain(main)
        val models = TestViewModels()
        try {
            val active = ActiveSession()
            val events = FeatureEvents()
            val api = AwaitingEngineApi()
            val decisions = models.track(DecisionViewModel(api, active, events))
            val materials = models.track(MaterialsViewModel(api, active, events))
            withTimeout(3000L) { materials.ui.first { it.intakeReady } }
            assertEquals(DecisionSection.OVERVIEW, decisions.ui.value.selectedSection)
            assertEquals(MaterialsSection.ADD, materials.ui.value.selectedSection)

            withContext(main) { decisions.selectSection(DecisionSection.EVIDENCE) }
            assertEquals(DecisionSection.EVIDENCE, decisions.ui.value.selectedSection)
            assertEquals(MaterialsSection.ADD, materials.ui.value.selectedSection)

            withContext(main) { materials.selectSection(MaterialsSection.LIST) }
            assertEquals(MaterialsSection.LIST, materials.ui.value.selectedSection)
            assertEquals(DecisionSection.EVIDENCE, decisions.ui.value.selectedSection)

            withContext(main) { active.activate("test-session") }
            withTimeout(3000L) { materials.ui.first { it.taskRecoveryVerified } }
            assertEquals(DecisionSection.EVIDENCE, decisions.ui.value.selectedSection)
            assertEquals(MaterialsSection.LIST, materials.ui.value.selectedSection)
            assertEquals("test-session", active.id.value)

            withContext(main) {
                decisions.selectSection(DecisionSection.FEEDBACK)
                materials.selectSection(MaterialsSection.ADD)
            }
            assertEquals(DecisionSection.FEEDBACK, decisions.ui.value.selectedSection)
            assertEquals(MaterialsSection.ADD, materials.ui.value.selectedSection)
        } finally {
            // Cancel both infinite StateFlow subscriptions before restoring Main.
            models.close()
            Dispatchers.resetMain()
            main.close()
        }
    }

    @Test
    fun eachSidebarHasFourDistinctFunctionalDestinations() {
        assertEquals(4, DecisionSection.entries.size)
        // 材料页从四格收成两格（添加 / 清单）：处理进度与重新核对并进「添加」页底部，
        // 文字输入并进「添加」里的输入方式——三格是用户点出来的冗余
        assertEquals(2, MaterialsSection.entries.size)
        assertEquals(
            DecisionSection.entries.size,
            DecisionSection.entries.map { it.navItem().id }.distinct().size,
        )
        assertEquals(
            MaterialsSection.entries.size,
            MaterialsSection.entries.map { it.navItem().id }.distinct().size,
        )
        assertTrue(DecisionSection.entries.all { it.label.isNotBlank() && it.hint.isNotBlank() })
        assertTrue(MaterialsSection.entries.all { it.label.isNotBlank() && it.hint.isNotBlank() })
    }
}
