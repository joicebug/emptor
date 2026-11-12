package com.emptor.app

import com.emptor.app.data.PointAction
import com.emptor.app.ui.UiStatus
import com.emptor.engine.api.EngineApi
import com.emptor.engine.api.SummaryState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 与 GitHub origin/main v0.4 的九方法契约保持一致。 */
class EngineApiContractTest {
    @Test
    fun nineFrozenEngineMethods() {
        assertEquals(
            setOf("createSession", "setScreenRead", "getMaterials", "getSessionSummary",
                "getPointDetail", "getAnchorImage", "submitMaterials", "recordAction", "getJobStatus"),
            EngineApi::class.java.declaredMethods.map { it.name }.toSet(),
        )
    }

    @Test
    fun uiStatesAreNotBusinessOrJobStates() {
        assertEquals(listOf("LOADING", "EMPTY", "ERROR", "READY"), UiStatus.entries.map { it.name })
        assertEquals(listOf("EMPTY", "READY"), SummaryState.entries.map { it.name })
        assertEquals(setOf("CONFIRMED", "SKIPPED", "FALSE_POSITIVE", "SUPPLEMENTED"),
            PointAction.entries.map { it.name }.toSet())
    }

    @Test
    fun textAnchorsHaveNullBox() {
        val anchor = com.emptor.engine.api.Anchor("mt_0003", null, "运费到付")
        assertTrue(anchor.box == null)
    }
}
