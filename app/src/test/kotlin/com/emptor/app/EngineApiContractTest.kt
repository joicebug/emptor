package com.emptor.app

import com.emptor.app.ui.UiStatus
import com.emptor.engine.api.EngineApi
import com.emptor.engine.api.SummaryState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineApiContractTest {
    @Test
    fun onlyFourFrozenEngineMethods() {
        assertEquals(
            setOf(
                "getSessionSummary",
                "getPointDetail",
                "getAnchorImage",
                "submitMaterials",
            ),
            EngineApi::class.java.declaredMethods.map { it.name }.toSet(),
        )
    }

    @Test
    fun uiAndSummaryStatesFollowContracts() {
        assertEquals(
            listOf("LOADING", "EMPTY", "ERROR", "READY"),
            UiStatus.entries.map { it.name },
        )
        assertEquals(listOf("EMPTY", "READY"), SummaryState.entries.map { it.name })
    }

    @Test
    fun textAnchorsMayHaveNullBoxInCurrentFixture() {
        // §5.1 三元组与仓库 P1 的 TEXT/null 冲突仍由 D 裁决，A 不改协议。
        val anchor = com.emptor.engine.api.Anchor("mt_0003", null, "运费到付")
        assertTrue(anchor.box == null)
    }
}
