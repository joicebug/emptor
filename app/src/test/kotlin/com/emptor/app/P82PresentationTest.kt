package com.emptor.app

import com.emptor.app.ui.components.leadScopeLabel
import com.emptor.app.ui.components.longImageAnchorScroll
import com.emptor.app.ui.components.relativeImageRect
import com.emptor.app.ui.decision.evidenceQuoteRange
import com.emptor.app.ui.products.*
import com.emptor.app.ui.session.sessionDisplayTitles
import com.emptor.engine.api.*
import org.junit.Assert.*
import org.junit.Test
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.test.resetMain

class P82PresentationTest {
    @Test fun verifiedTextQuoteMapsToOriginalCharacters() {
        val original = "前文\n  价 格：１２３ 元\n后文"
        val range = requireNotNull(evidenceQuoteRange(original, "价格:123元"))
        assertEquals("价 格：１２３ 元", original.substring(range))
        assertNull(evidenceQuoteRange(original, "价格:456元"))
        assertNull(evidenceQuoteRange(original, "  "))
    }

    @Test fun longImageAnchorUsesOriginalPixelsAndBoundedScroll() {
        val rect = requireNotNull(relativeImageRect(listOf(100.0, 4800.0, 500.0, 5400.0), 1000, 6000))
        assertEquals(.8f, rect.top, .0001f)
        assertEquals(.1f, rect.height, .0001f)
        assertEquals(800, longImageAnchorScroll(rect.top, 1000))
        assertEquals(0, longImageAnchorScroll(0f, 1000))
        assertEquals(1000, longImageAnchorScroll(1f, 1000))
        assertEquals(0, longImageAnchorScroll(.8f, 0))
    }

    @Test fun missingOrUnanalyzedCellNeverProducesAnchor() {
        val cell = ComparisonCell("价格", materialId="m", quote="原文", status=CellStatus.PRESENT, box=listOf(1.0, 2.0, 3.0, 4.0))
        assertNotNull(comparisonAnchor(cell))
        assertNull(comparisonAnchor(cell.copy(status=CellStatus.ABSENT)))
        assertNull(comparisonAnchor(cell.copy(status=CellStatus.UNANALYZED)))
        assertNull(comparisonAnchor(cell.copy(quote="")))
        assertNull(comparisonAnchor(cell.copy(materialId=null)))
        assertNotEquals(comparisonText(cell.copy(status=CellStatus.ABSENT)), comparisonText(cell.copy(status=CellStatus.UNANALYZED)))
    }

    @Test fun leadLabelsDistinguishCrossProductAndUngrouped() {
        assertEquals("跨商品，需人工复核", leadScopeLabel("CROSS_GROUP"))
        assertEquals("未归类材料", leadScopeLabel("UNGROUPED"))
        assertNull(leadScopeLabel("SAME_GROUP"))
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class, kotlinx.coroutines.DelicateCoroutinesApi::class, ExperimentalStdlibApi::class)
    @Test fun leadRefreshIsSessionScopedAndUnverifiedAnchorNeverRequestsBox() = kotlinx.coroutines.runBlocking {
        val main = kotlinx.coroutines.newSingleThreadContext("lead-test-main")
        kotlinx.coroutines.Dispatchers.setMain(main)
        val models = TestViewModels()
        try {
            val active = com.emptor.app.domain.ActiveSession("s1")
            val boxes = java.util.concurrent.CopyOnWriteArrayList<List<Double>?>()
            val api = object : EngineApi by com.emptor.app.fixture.AwaitingEngineApi() {
                override fun listUnverifiedLeads(sessionId: String): EngineResult<List<UnverifiedLead>> =
                    EngineResult.Ok(listOf(UnverifiedLead(sessionId, "VALUE", "", "", "线索", "", listOf(LeadRef("m", "转述")), "", "CROSS_GROUP", emptyList(), 1)))
                override fun getAnchorImage(materialId: String, box: List<Double>?): EngineResult<AnchorImage> {
                    boxes.add(box)
                    return EngineResult.Err("E_NO_IMAGE", "")
                }
                override fun getMaterialText(materialId: String): EngineResult<String> = EngineResult.Ok("原文")
            }
            val vm = kotlinx.coroutines.withContext(main) { models.track(com.emptor.app.ui.decision.DecisionViewModel(api, active, com.emptor.app.domain.FeatureEvents())) }
            kotlinx.coroutines.withTimeout(5000) { vm.ui.first { it.leads.value?.firstOrNull()?.leadId == "s1" } }
            assertEquals("s1", vm.ui.value.leadSessionId)
            kotlinx.coroutines.withContext(main) {
                vm.loadAnchor(Anchor("m", listOf(1.0, 2.0, 3.0, 4.0), "转述"), verified = false)
            }
            kotlinx.coroutines.withTimeout(5000) { vm.ui.first { it.anchorText.value == "原文" } }
            assertFalse(vm.ui.value.anchorVerified)
            assertNull(vm.ui.value.anchor?.box)
            kotlinx.coroutines.withContext(main) { vm.refreshForPull(evidence = true) }
            assertEquals(listOf<List<Double>?>(null, null), boxes.toList())
            kotlinx.coroutines.withContext(main) { active.activate("s2") }
            kotlinx.coroutines.withTimeout(5000) { vm.ui.first { it.leads.value?.firstOrNull()?.leadId == "s2" } }
            assertEquals("s2", vm.ui.value.leadSessionId)
            assertNull(vm.ui.value.anchor)
        } finally {
            models.close()
            kotlinx.coroutines.Dispatchers.resetMain()
            main.close()
        }
    }

    @Test fun blankAndDuplicateTitlesDoNotRepeatTime() {
        assertEquals("未命名交易", sessionDisplayTitles(listOf(SessionInfo("a", "", 1000)))["a"])
        val titles = sessionDisplayTitles(listOf(SessionInfo("a", "交易", 1000), SessionInfo("b", "交易", 1000)))
        assertEquals(setOf("交易 #1", "交易 #2"), titles.values.toSet())
    }
}
