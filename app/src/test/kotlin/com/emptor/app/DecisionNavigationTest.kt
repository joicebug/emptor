package com.emptor.app

import com.emptor.app.domain.ActiveSession
import com.emptor.app.domain.FeatureEvents
import com.emptor.app.fixture.AwaitingEngineApi
import com.emptor.app.ui.UiStatus
import com.emptor.app.ui.decision.DecisionViewModel
import com.emptor.app.ui.materials.MaterialsViewModel
import com.emptor.app.ui.navigation.AppNavigator
import com.emptor.app.ui.navigation.AppPage
import com.emptor.app.ui.navigation.MainTab
import com.emptor.app.ui.navigation.dockTabForPosition
import com.emptor.app.ui.session.SessionViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DecisionNavigationTest {
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun emptySessionHasNoFakeMaterialsOrDecisions() = runBlocking {
        // JVM Android stubs do not have Looper.getMainLooper; ViewModel's scope
        // requires an explicit Main dispatcher even when no session exists.
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val models = TestViewModels()
        try {
            val active = ActiveSession()
            val events = FeatureEvents()
            val engine = AwaitingEngineApi()
            val decision = models.track(DecisionViewModel(engine, active, events))
            val materials = models.track(MaterialsViewModel(engine, active, events))
            val session = models.track(SessionViewModel(engine, active))

            assertNull(active.id.value)
            assertEquals(UiStatus.EMPTY, decision.ui.value.summary.status)
            assertEquals(UiStatus.EMPTY, materials.ui.value.materials.status)
            assertNull(session.ui.value.sessionId)

            materials.submitText("实际文字")
            assertEquals(UiStatus.ERROR, materials.ui.value.submission?.status)
            // Error from Materials must not change Decision or the active session.
            assertEquals(UiStatus.EMPTY, decision.ui.value.summary.status)
            assertNull(active.id.value)
        } finally {
            models.close()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun dockTabsAreNavigationNotBusinessStates() {
        assertEquals(listOf("DECISIONS", "MATERIALS", "SESSION"), MainTab.entries.map { it.name })
        assertEquals(listOf("LOADING", "EMPTY", "ERROR", "READY"), UiStatus.entries.map { it.name })
    }

    @Test
    fun draggedThumbSnapsToNearestDockTabAndClampsEdges() {
        assertEquals(MainTab.DECISIONS, dockTabForPosition(-1.4f))
        assertEquals(MainTab.DECISIONS, dockTabForPosition(0.49f))
        assertEquals(MainTab.MATERIALS, dockTabForPosition(0.51f))
        assertEquals(MainTab.MATERIALS, dockTabForPosition(1.49f))
        assertEquals(MainTab.SESSION, dockTabForPosition(1.51f))
        assertEquals(MainTab.SESSION, dockTabForPosition(4f))
    }

    @Test
    fun navigationIsIndependentFromSessionAndFeatureStates() {
        val active = ActiveSession()
        active.activate("ses_actual_from_D")
        val nav = AppNavigator()
        assertEquals(MainTab.DECISIONS, nav.tab)
        assertFalse(nav.canGoBack)

        nav.openPoint("cp_actual_from_D")
        nav.openEvidence()
        assertEquals(AppPage.Evidence, nav.page)
        assertTrue(nav.back())
        assertEquals(AppPage.Point("cp_actual_from_D"), nav.page)
        nav.selectTab(MainTab.MATERIALS)
        assertEquals(MainTab.MATERIALS, nav.tab)
        assertEquals(AppPage.Root, nav.page)
        nav.selectTab(MainTab.SESSION)
        nav.selectTab(MainTab.DECISIONS)
        assertEquals(AppPage.Root, nav.page)
        assertEquals("ses_actual_from_D", active.id.value)
    }

    @Test
    fun separateProductOpensCreationWithoutChangingActiveSession() {
        val active = ActiveSession()
        active.activate("ses_original")
        val nav = AppNavigator()
        nav.openNewProductSession()
        assertEquals(MainTab.SESSION, nav.tab)
        assertEquals(AppPage.SessionNewProduct, nav.page)
        assertEquals("ses_original", active.id.value)
        assertTrue(nav.back())
        assertEquals(AppPage.Root, nav.page)
        assertEquals("ses_original", active.id.value)
    }

    @Test
    fun groupedEvidenceCanOpenFromDecisionRoot() {
        val nav = AppNavigator()
        nav.openEvidence()
        assertEquals(AppPage.Evidence, nav.page)
        nav.back()
        assertEquals(AppPage.Root, nav.page)
    }

    @Test
    fun decisionAndMaterialsOwnDifferentChildRoutes() {
        val nav = AppNavigator()
        nav.openPoint("cp_from_D")
        assertEquals(AppPage.Point("cp_from_D"), nav.page)
        nav.openEvidence()
        assertEquals(AppPage.Evidence, nav.page)
        nav.back()
        assertEquals(AppPage.Point("cp_from_D"), nav.page)
        nav.back()
        assertEquals(AppPage.Root, nav.page)

        nav.openMaterial("mt_01")
        assertEquals(MainTab.MATERIALS, nav.tab)
        assertEquals(AppPage.Material("mt_01"), nav.page)
        nav.back()
        assertEquals(MainTab.MATERIALS, nav.tab)
        assertEquals(AppPage.Root, nav.page)

        nav.openSessionPermissions()
        assertEquals(MainTab.SESSION, nav.tab)
        assertEquals(AppPage.SessionPermissions, nav.page)
        nav.back()
        assertEquals(MainTab.SESSION, nav.tab)
        assertEquals(AppPage.Root, nav.page)
    }
}
