package com.emptor.capture

import com.emptor.collect.capture.CaptureBox
import com.emptor.collect.capture.CaptureNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoCaptureOptionsTest {
    @Test fun onlySelectedAppsAreEligibleAfterEnabling() {
        val defaults = AutoCaptureOptions()
        assertFalse(defaults.acceptsWindow(TAOBAO, "Shopping"))
        val enabled = defaults.copy(enabled = true, apps = setOf(TAOBAO))
        assertTrue(enabled.acceptsWindow(TAOBAO, "Shopping"))
        assertFalse(enabled.acceptsWindow(IDLE_FISH, "Shopping"))
        assertFalse(enabled.acceptsWindow("com.android.settings", "Settings"))
    }

    @Test fun miniProgramEligibilityRequiresBothHostAndMiniProgramActivity() {
        val activity = "com.tencent.mm.plugin.appbrand.ui.AppBrandUI00"
        val enabled = AutoCaptureOptions(true, setOf(WECHAT, ALIPAY), setOf("示例商城"))
        assertTrue(enabled.acceptsWindow(WECHAT, activity))
        assertFalse(enabled.acceptsWindow(WECHAT, "com.tencent.mm.ui.LauncherUI"))
        assertFalse(enabled.acceptsWindow(WECHAT, "com.tencent.mm.plugin.appbrand.ui.AppBrandUISettings"))
        assertFalse(enabled.acceptsWindow(ALIPAY, activity))
        assertFalse(enabled.acceptsWindow("com.example.other", activity))
        assertFalse(enabled.copy(wechatMiniPrograms = emptySet()).acceptsWindow(WECHAT, activity))
        assertEquals("$WECHAT/示例商城", AutoTarget(WECHAT, "示例商城").sessionTarget)
    }

    @Test fun sameTextAtDifferentCoordinatesHasTheSameFingerprint() {
        val node = CaptureNode("TextView", "price", "价格 49 元", "", CaptureBox(1.0, 1.0, 10.0, 10.0), false)
        assertEquals(frameFingerprint(node), frameFingerprint(node.copy(box = CaptureBox(5.0, 5.0, 10.0, 10.0))))
        assertNotEquals(frameFingerprint(node), frameFingerprint(node.copy(text = "价格 59 元")))
    }
}
