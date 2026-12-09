package com.emptor.app

import com.emptor.app.capture.CapturePageProgress
import com.emptor.app.capture.isDistinctSnapshot
import com.emptor.app.capture.matchesManualRead
import com.emptor.app.ui.products.GroupDirectoryRow
import com.emptor.app.ui.products.canCompareGroups
import com.emptor.app.ui.products.comparisonUnavailableText
import com.emptor.collect.capture.CaptureBox
import com.emptor.collect.capture.CaptureNode
import com.emptor.collect.capture.CaptureTree
import com.emptor.collect.service.CaptureFrame
import org.junit.Assert.*
import org.junit.Test

class DeviceFeedbackPresentationTest {
    @Test fun lateReadCallbackMustMatchManualSessionTargetAndWindow() {
        assertTrue(matchesManualRead("s", "shop", false, "s", "shop", true))
        assertFalse(matchesManualRead("old", "shop", false, "s", "shop", true))
        assertFalse(matchesManualRead("s", "other", false, "s", "shop", true))
        assertFalse(matchesManualRead("s", "shop", true, "s", "shop", true))
        assertFalse(matchesManualRead("s", "shop", false, "s", "shop", false))
        assertFalse(matchesManualRead(null, "shop", false, null, "shop", true))
    }

    @Test fun identicalPreviewDoesNotDiscardDifferentProductDetails() {
        fun frame(detail: String, at: Long): CaptureFrame {
            val root = CaptureNode("text", "", "商品标题", "", CaptureBox(0.0, 0.0, 100.0, 100.0), false,
                children = listOf(CaptureNode("text", "", detail, "", CaptureBox(0.0, 20.0, 100.0, 40.0), false)))
            return CaptureFrame(CaptureTree(root), at, "相同预览")
        }
        val a = frame("规格 A", 1)
        assertTrue(isDistinctSnapshot(null, a))
        assertFalse(isDistinctSnapshot(a, frame("规格 A", 2)))
        assertTrue(isDistinctSnapshot(a, frame("规格 B", 3)))
    }

    @Test fun pendingAndFailedSnapshotsAreNotReportedAsSaved() {
        assertEquals(2, CapturePageProgress(5, 2, 1).pending)
        assertEquals(0, CapturePageProgress(0, 0, 0).pending)
        assertEquals(0, CapturePageProgress(3, 2, 1).pending)
    }

    @Test fun ungroupedDoesNotCreateComparisonAndHasActionableExplanation() {
        val unresolved = GroupDirectoryRow("UNGROUPED", "", 9, 0)
        val a = GroupDirectoryRow("a", "商品 A", 3, 0)
        val b = GroupDirectoryRow("b", "商品 B", 2, 0)
        assertFalse(canCompareGroups(listOf(unresolved)))
        assertFalse(canCompareGroups(listOf(a, a, unresolved)))
        assertTrue(comparisonUnavailableText(listOf(a, unresolved)).contains("另有 9 份未归类材料"))
        assertTrue(comparisonUnavailableText(listOf(a)).contains("补充另一件商品"))
        assertTrue(canCompareGroups(listOf(a, b, unresolved)))
    }
}
