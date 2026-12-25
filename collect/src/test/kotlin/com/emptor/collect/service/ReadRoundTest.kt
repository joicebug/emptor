package com.emptor.collect.service

import org.junit.Assert.*
import org.junit.Test

class ReadRoundTest {
    private val session = "ses_20261225_1"
    private val pkg = "sample.shop"
    private val options = AutoCaptureOptions(true, setOf(pkg))

    @Test fun invalidationSurvivesSameSessionRestartAndSecondPlatform() {
        for (mode in listOf(null, options)) {
            val old = ReadRound(session, pkg, mode)
            assertFalse(old.accepts(null, pkg, options))
            assertFalse(old.accepts(session + "x", pkg, options))
            assertFalse(old.accepts(session, "another.shop", options))
            old.invalidate()
            assertFalse(old.accepts(session, pkg, options))
            assertTrue(ReadRound(session, pkg, mode).accepts(session, pkg, options))
            assertTrue(ReadRound(session, "another.shop", null).accepts(session, "another.shop", options))
        }
    }

    @Test fun revocationAndChangedAllowListRejectPendingWork() {
        val round = ReadRound(session, pkg, options)
        assertFalse(round.accepts(session, pkg, options.copy(enabled = false)))
        assertFalse(round.accepts(session, pkg, options.copy(apps = emptySet())))
    }

    @Test fun duplicatesAndOptionChanges() {
        val round = ReadRound(session, pkg, null)
        assertTrue(round.distinct("A", true))
        assertFalse(round.distinct("A", true))
        assertTrue(round.distinct("B", true))
        assertTrue(round.distinct("A", true))
    }

    @Test fun navigationSkeletonDoesNotHideARealOffer() {
        assertTrue(navigationOnly(sequenceOf("首页", "购物车", "立即购买")))
        assertFalse(navigationOnly(sequenceOf("首页", "购物车", "已选：蓝色")))
        assertFalse(navigationOnly(sequenceOf("收藏", "199 元")))
    }

    @Test fun lastClickResetsSettleTime() {
        val schedule = SampleSchedule()
        for (time in listOf(0L, 190L, 285L)) schedule.request(time, true, SampleTrigger.CLICK)
        assertEquals(585L, schedule.due)
    }

    @Test fun privateScreensAndOrderInformation() {
        for (label in listOf("手机号登录", "支付密码", "按住说话", "确认支付")) assertTrue(privateText(label))
        for (name in listOf("shop.LoginActivity", "ChattingUI", "CashierActivity")) assertTrue(privateClass(name))
        assertFalse(privateText("已支付 199 元"))
        assertFalse(privateText("支持微信支付"))
    }
}
