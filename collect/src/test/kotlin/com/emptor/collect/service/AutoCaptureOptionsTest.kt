package com.emptor.collect.service

import com.emptor.collect.capture.CaptureBox
import com.emptor.collect.capture.CaptureNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoCaptureOptionsTest {
    private val host = "com.emptor.app"
    private val shop = "com.taobao.taobao"
    private val otherShop = "com.taobao.idlefish"

    @Test fun automaticReadsCanStartFromIdleOnlyWithAnExplicitCurrentSession() {
        val enabled = AutoCaptureOptions(enabled = true, apps = setOf(shop))
        val session = "ses_20261201_c1"
        assertTrue(enabled.canStartAutomatically(session, manualReadActive = false))
        assertFalse(enabled.canStartAutomatically(session, manualReadActive = true))
        for (invalid in listOf(null, "", "../invalid")) {
            assertFalse(enabled.canStartAutomatically(invalid, manualReadActive = false))
        }
        assertFalse(enabled.copy(enabled = false).canStartAutomatically(session, false))
        assertFalse(enabled.copy(apps = emptySet()).canStartAutomatically(session, false))
    }

    @Test fun onlySelectedAppsAreEligibleAfterEnabling() {
        val defaults = AutoCaptureOptions(apps = setOf(shop))
        assertFalse(defaults.acceptsWindow(shop, "Shopping", host))
        val enabled = defaults.copy(enabled = true, apps = setOf(shop))
        assertTrue(enabled.acceptsWindow(shop, "Shopping", host))
        assertFalse(enabled.acceptsWindow(otherShop, "Shopping", host))
        assertFalse(enabled.copy(apps = setOf(host)).acceptsWindow(host, "Shopping", host))
        assertFalse(enabled.acceptsWindow("com.android.settings", "Settings", host))
    }

    @Test fun miniProgramEligibilityRequiresBothHostAndMiniProgramActivity() {
        val activity = "com.tencent.mm.plugin.appbrand.ui.AppBrandUI00"
        val enabled = AutoCaptureOptions(true, setOf(WECHAT, ALIPAY), setOf("示例商城"))
        assertTrue(enabled.acceptsWindow(WECHAT, activity, host))
        assertFalse(enabled.acceptsWindow(WECHAT, "com.tencent.mm.ui.LauncherUI", host))
        assertFalse(enabled.acceptsWindow(WECHAT, "com.tencent.mm.plugin.appbrand.ui.AppBrandUISettings", host))
        assertFalse(enabled.acceptsWindow(ALIPAY, activity, host))
        assertFalse(enabled.acceptsWindow("com.example.other", activity, host))
        assertFalse(enabled.copy(wechatMiniPrograms = emptySet()).acceptsWindow(WECHAT, activity, host))
        assertEquals("$WECHAT/示例商城", AutoTarget(WECHAT, "示例商城").sessionTarget)
    }

    @Test fun sameTextAtDifferentCoordinatesHasTheSameFingerprint() {
        val node = CaptureNode("TextView", "price", "价格 49 元", "", CaptureBox(1.0, 1.0, 10.0, 10.0), false)
        assertEquals(frameFingerprint(node), frameFingerprint(node.copy(box = CaptureBox(5.0, 5.0, 10.0, 10.0))))
        assertNotEquals(frameFingerprint(node), frameFingerprint(node.copy(selectionState = 2)))
        assertNotEquals(frameFingerprint(node), frameFingerprint(node.copy(text = "价格 59 元")))
    }

    @Test fun adjacentUiNoiseCanMergeButChangesInEvidenceCannot() {
        val target = AutoTarget("example.shop")
        val row = CaptureNode("TextView", "sku", "基础班 299 元 支持回放", "", CaptureBox(1.0, 1.0, 4.0, 4.0), false)
        fun key(node: CaptureNode, window: Int = 1, owner: AutoTarget = target) =
            frameKey(window, owner, com.emptor.collect.capture.CaptureTree(node))
        val overlay = row.copy(text = "返回顶部")
        val original = key(row)
        assertEquals(original, key(row.copy(text = "  基础班  299 元 支持回放", children = listOf(overlay))))
        assertNotEquals(original, key(row, 2))
        assertNotEquals(original, key(row, owner = AutoTarget(WECHAT, "另一家")))
        for (text in listOf("基础班 399 元 支持回放", "基础班 299 元 不支持回放", "进阶班 299 元 支持回放")) {
            assertNotEquals(original, key(row.copy(text = text)))
        }
        val round = ReadRound("ses_20261226_1", target.pkg, null)
        assertTrue(round.distinct(original, false))
        assertTrue(round.distinct(original, true))
        assertFalse(round.distinct(original, false))
    }
}
