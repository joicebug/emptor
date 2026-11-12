package com.emptor.app

import com.emptor.app.ui.DecisionViewModel
import com.emptor.app.ui.UiStatus
import com.emptor.app.ui.navigation.MainTab
import com.emptor.app.ui.navigation.dockTabForPosition
import com.emptor.engine.api.AnchorImage
import com.emptor.engine.api.ConfirmPoint
import com.emptor.engine.api.EngineApi
import com.emptor.engine.api.SessionSummary
import com.emptor.engine.api.SummaryItem
import com.emptor.engine.api.SummaryState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DecisionNavigationTest {
    private val engine = object : EngineApi {
        override fun getSessionSummary(sessionId: String) = SessionSummary(
            sessionId,
            SummaryState.READY,
            1,
            listOf(SummaryItem("p_1", "材料中的一个待确认点", "MONEY", 1, "请问这点怎么确认？")),
        )

        override fun getPointDetail(pointId: String) = ConfirmPoint(
            pointId = "p_1",
            sessionId = "s_1",
            title = "材料中的一个待确认点",
            dim = "COND",
            risk = "MONEY",
            severity = 1,
            suggestion = "请问这点怎么确认？",
            anchors = listOf(com.emptor.engine.api.Anchor("m_1", listOf(10.0,10.0,30.0,20.0), "原文")),
        )

        override fun getAnchorImage(materialId: String, box: List<Double>) =
            AnchorImage("/tmp/m_1.png", box)

        override suspend fun submitMaterials(sessionId: String, uris: List<String>) =
            error("Not connected")
    }

    @Test
    fun dockTabsAreOnlyUiNavigationNotBusinessResultStates() {
        assertEquals(
            listOf("DECISIONS", "MATERIALS", "SESSION"),
            MainTab.entries.map { it.name },
        )
        assertEquals(
            listOf("LOADING", "EMPTY", "ERROR", "READY"),
            UiStatus.entries.map { it.name },
        )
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
    fun tabSwitchClearsChildPageWithoutInventingDataState() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            // Only test synchronous UI navigation here. EngineApi load runs on Dispatchers.IO
            // and is covered by actual Pixel 7 emulator smoke tests, not mocked JVM Looper.
            val viewModel = DecisionViewModel(engine)
            assertEquals(UiStatus.EMPTY, viewModel.ui.value.summary.status)
            viewModel.openPoint("p_1")
            assertEquals("p_1", viewModel.ui.value.pointId)

            viewModel.selectTab(MainTab.MATERIALS)
            assertEquals(MainTab.MATERIALS, viewModel.ui.value.tab)
            assertNull(viewModel.ui.value.pointId)
            assertEquals(UiStatus.EMPTY, viewModel.ui.value.summary.status)

            viewModel.selectTab(MainTab.SESSION)
            assertEquals(MainTab.SESSION, viewModel.ui.value.tab)
            viewModel.selectTab(MainTab.DECISIONS)
            assertEquals(MainTab.DECISIONS, viewModel.ui.value.tab)
            assertEquals(UiStatus.EMPTY, viewModel.ui.value.summary.status)

            val stableRoot = viewModel.ui.value
            viewModel.selectTab(MainTab.DECISIONS)
            assertSame("Root reselect should not trigger a new state or recomposition", stableRoot, viewModel.ui.value)
        } finally {
            Dispatchers.resetMain()
        }
    }
}
