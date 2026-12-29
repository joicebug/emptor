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
    @Test fun chatToolsReturnToOriginalTab() {
        val nav = AppNavigator()
        fun check(expected: AppPage) {
            assertEquals(MainTab.CHAT, nav.tab)
            assertEquals(expected, nav.page)
            assertTrue(nav.back())
            assertEquals(MainTab.CHAT, nav.tab)
            assertEquals(AppPage.Root, nav.page)
            assertFalse(nav.canGoBack)
        }
        nav.openJourneyPurchases()
        check(AppPage.JourneyPurchases())
        nav.openJourneyPreferences()
        check(AppPage.JourneyPreferences())
        nav.openNewProductSession()
        check(AppPage.SessionNewProduct)
        nav.openChatModel()
        check(AppPage.SessionModel)
    }

    @Test fun citationReturnsToChat() {
        val nav = AppNavigator()
        nav.openSessionChat()
        nav.openCitation("m", "99元")
        assertEquals(AppPage.Material("m","99元"),nav.page)
        assertTrue(nav.back())
        assertEquals(AppPage.TradeDialogue,nav.page)
    }

    @Test fun onlyScreenshotNamesAreReplaced() {
        val raw = "「01530c80a020fe6e.png」和 ABCDEF123456.WEBP · 订单 123456789012"
        assertEquals("「截图材料」和 截图材料 · 订单 123456789012",
            com.emptor.app.ui.components.displayMaterialText(raw))
    }

    @Test
    fun chatOriginSurvivesEditingAndDirectoryKeepsItsOwnStack() {
        val nav = AppNavigator()
        nav.openSessionChat()
        nav.openJourneyIntent("a")
        assertTrue(nav.back())
        assertEquals(AppPage.TradeDialogue, nav.page)
        assertTrue(nav.back())
        assertEquals(MainTab.CHAT, nav.tab)
        assertEquals(AppPage.Root, nav.page)
        assertFalse(nav.canGoBack)
        nav.openSession("a")
        nav.openDialogue()
        nav.back()
        assertEquals(AppPage.SessionDetail("a"), nav.page)
        assertEquals(MainTab.DECISIONS, nav.tab)
    }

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
        assertEquals(listOf("聊天", "商品会话管理", "设置"), MainTab.entries.map { it.label })
        assertEquals(listOf("LOADING", "EMPTY", "ERROR", "READY"), UiStatus.entries.map { it.name })
    }

    @Test
    fun draggedThumbSnapsToNearestDockTabAndClampsEdges() {
        assertEquals(MainTab.CHAT, dockTabForPosition(-1.4f))
        assertEquals(MainTab.CHAT, dockTabForPosition(0.49f))
        assertEquals(MainTab.DECISIONS, dockTabForPosition(0.51f))
        assertEquals(MainTab.DECISIONS, dockTabForPosition(1.49f))
        assertEquals(MainTab.SESSION, dockTabForPosition(1.51f))
        assertEquals(MainTab.SESSION, dockTabForPosition(4f))
    }

    @Test
    fun switchingTabsDoesNotChangeActiveSession() {
        val active = ActiveSession()
        active.activate("ses_actual_from_D")
        val nav = AppNavigator()
        assertEquals(MainTab.CHAT, nav.tab)
        assertFalse(nav.canGoBack)
        nav.openSession("ses_actual_from_D")
        nav.openLegacyReview()
        nav.openPoint("cp_actual_from_D")
        nav.openEvidence()
        assertTrue(nav.back())
        assertEquals(AppPage.Point("cp_actual_from_D"), nav.page)
        nav.selectTab(MainTab.SESSION)
        assertEquals(AppPage.Root, nav.page)
        nav.selectTab(MainTab.DECISIONS)
        assertEquals(AppPage.Root, nav.page)
        assertEquals("ses_actual_from_D", active.id.value)
    }

    @Test
    fun creationStaysInReviewTabWithoutChangingActiveSession() {
        val active = ActiveSession()
        active.activate("ses_original")
        val nav = AppNavigator()
        nav.selectTab(MainTab.DECISIONS)
        nav.openNewProductSession()
        assertEquals(MainTab.DECISIONS, nav.tab)
        assertEquals(AppPage.SessionNewProduct, nav.page)
        assertEquals("ses_original", active.id.value)
        assertTrue(nav.back())
        assertEquals(AppPage.Root, nav.page)
        assertEquals("ses_original", active.id.value)
    }

    @Test
    fun sessionIntakeAndReviewPreserveBackStack() {
        val nav = AppNavigator()
        nav.openSession("ses_real")
        nav.openLegacyReview()
        nav.openPoint("cp_from_D")
        nav.openEvidence()
        nav.back()
        assertEquals(AppPage.Point("cp_from_D"), nav.page)
        nav.back()
        assertEquals(AppPage.LegacyReview, nav.page)
        nav.back()
        assertEquals(AppPage.SessionDetail("ses_real"), nav.page)
        nav.openMaterials()
        nav.openMaterial("mt_01")
        assertEquals(MainTab.DECISIONS, nav.tab)
        nav.back()
        assertEquals(AppPage.SessionMaterials, nav.page)
        nav.back()
        nav.openSessionPermissions()
        assertEquals(MainTab.DECISIONS, nav.tab)
        assertEquals(AppPage.SessionPermissions, nav.page)
        nav.back()
        assertEquals(AppPage.SessionDetail("ses_real"), nav.page)
        nav.back()
        assertEquals(AppPage.Root, nav.page)
    }

    @Test
    fun captureReturnKeepsSameSessionAndDoesNotDuplicatePreview() {
        val nav = AppNavigator()
        nav.openSession("ses_capture")
        nav.openDialogue()
        nav.openSessionPermissions()
        nav.returnToCapture("ses_capture")
        assertEquals(AppPage.SessionPermissions, nav.page)
        nav.back()
        assertEquals(AppPage.TradeDialogue, nav.page)
        nav.selectTab(MainTab.SESSION)
        nav.openArchive()
        nav.returnToCapture("ses_capture")
        assertEquals(MainTab.DECISIONS, nav.tab)
        assertEquals(AppPage.SessionPermissions, nav.page)
        nav.back()
        assertEquals(AppPage.SessionDetail("ses_capture"), nav.page)
    }

    @Test
    fun reselectingCurrentTabReturnsToDirectory() {
        val nav = AppNavigator()
        nav.openSession("ses_real")
        nav.openMaterials()
        nav.selectTab(MainTab.DECISIONS)
        assertEquals(AppPage.Root, nav.page)
        assertTrue(nav.canGoBack)
        nav.selectTab(MainTab.CHAT)
        assertEquals(AppPage.Root, nav.page)
        assertFalse(nav.canGoBack)
    }

    @Test
    fun personalArchiveIsSeparateFromBusinessActions() {
        val nav = AppNavigator()
        nav.openArchive()
        assertEquals(MainTab.SESSION, nav.tab)
        assertEquals(AppPage.Archive, nav.page)
        nav.back()
        assertEquals(AppPage.Root, nav.page)
        nav.openSessionModel()
        assertEquals(AppPage.SessionModel, nav.page)
        nav.back()
        assertEquals(AppPage.Root, nav.page)
        nav.back()
        assertEquals(MainTab.CHAT, nav.tab)
    }

    @Test
    fun myJourneyEntriesStayInMyTabAndBackToRoot() {
        val nav = AppNavigator()
        nav.selectTab(MainTab.SESSION)
        nav.openJourneyPurchases()
        assertEquals(MainTab.SESSION, nav.tab)
        assertEquals(AppPage.JourneyPurchases(), nav.page)
        assertTrue(nav.back())
        assertEquals(AppPage.Root, nav.page)

        nav.openJourneyPreferences()
        assertEquals(MainTab.SESSION, nav.tab)
        assertEquals(AppPage.JourneyPreferences(), nav.page)
        assertTrue(nav.back())
        assertEquals(AppPage.Root, nav.page)

        nav.openJourneyPurchase("pu_1")
        assertEquals(MainTab.SESSION, nav.tab)
        assertEquals(AppPage.JourneyPurchase("pu_1"), nav.page)
        assertTrue(nav.back())
        assertEquals(AppPage.Root, nav.page)

        // 从核对页进入时仍走核对栈，不改变既有入口行为。
        nav.selectTab(MainTab.DECISIONS)
        nav.openJourneyPurchases()
        assertEquals(MainTab.DECISIONS, nav.tab)
        assertEquals(AppPage.JourneyPurchases(), nav.page)
    }
}
