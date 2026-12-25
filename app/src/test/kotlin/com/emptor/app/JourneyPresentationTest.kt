package com.emptor.app


import com.emptor.app.ui.journey.JourneyGroup
import com.emptor.app.ui.journey.canConfirmOfferForGroup
import com.emptor.app.ui.journey.decodeAnchors
import com.emptor.app.ui.journey.encodeAnchors
import com.emptor.app.ui.journey.isUngroupedJourneyGroup
import com.emptor.app.ui.products.scopedOffersForSession
import com.emptor.engine.api.Anchor
import com.emptor.engine.api.Offer
import com.emptor.engine.api.Purchase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A 侧展示层的金额与文案纯函数：不碰 EngineApi，也不替 D 判定任何业务。 */
class JourneyPresentationTest {
    @Test
    fun moneyInputRoundTrips() {
        assertEquals(19900L, JourneyPresentationTestHelper.parse("199"))
        assertEquals(19900L, JourneyPresentationTestHelper.parse("199.00"))
        assertEquals(19950L, JourneyPresentationTestHelper.parse("199.5"))
        assertEquals(0L, JourneyPresentationTestHelper.parse("0"))
        assertEquals("199.00", JourneyPresentationTestHelper.input(19900L))
        assertEquals("", JourneyPresentationTestHelper.input(null))
    }

    @Test
    fun invalidMoneyIsRejectedNotNullInvented() {
        assertNull(JourneyPresentationTestHelper.parse(""))
        assertNull(JourneyPresentationTestHelper.parse("199元"))
        assertNull(JourneyPresentationTestHelper.parse("-5"))
        assertNull(JourneyPresentationTestHelper.parse("1.234"))
        assertNull(JourneyPresentationTestHelper.parse("0199"))
    }

    @Test
    fun changingTierResetsOldTierScopedFields() {
        assertTrue(JourneyPresentationTestHelper.tierChanged("进阶班", "基础班"))
        assertTrue(JourneyPresentationTestHelper.tierChanged("进阶班", "基础班（含资料）"))
        assertFalse(JourneyPresentationTestHelper.tierChanged("进阶班", " 进阶班 "))
        assertFalse(JourneyPresentationTestHelper.tierChanged(null, "基础班"))
    }

    @Test
    fun purchaseSnapshotSummaryKeepsValidityVisible() {
        val offer = Offer(
            offerId = "of_1", sessionId = "s", groupKey = "g", version = 1,
            selectedSpec = "进阶班", deliveryKind = "COURSE", merchant = "清溪学堂",
            validity = "回放 90 天", payableMinor = 25900, currency = "CNY",
        )
        val purchase = Purchase(
            purchaseId = "pu_1", sessionId = "s", requestId = "r",
            offerSnapshot = offer, paidMinor = 25900, currency = "CNY",
        )
        val summary = JourneyPresentationTestHelper.purchaseSummary(purchase)
        assertTrue(summary.contains("进阶班"))
        assertTrue(summary.contains("期限 回放 90 天"))
        assertTrue(summary.contains("实付 ¥259.00"))
    }

    @Test
    fun scopedOffersNeverLeakAcrossSessions() {
        val offer = Offer(
            offerId = "of_1", sessionId = "ses_a", groupKey = "g_0001", version = 1,
            selectedSpec = "进阶班", deliveryKind = "COURSE", merchant = "清溪学堂",
            payableMinor = 25900, currency = "CNY",
        )
        assertEquals(listOf(offer), scopedOffersForSession("ses_a", "ses_a", listOf(offer)))
        assertTrue(scopedOffersForSession("ses_a", "ses_b", listOf(offer)).isEmpty())
        assertTrue(scopedOffersForSession("", "ses_a", listOf(offer)).isEmpty())
        assertTrue(scopedOffersForSession("ses_a", null, listOf(offer)).isEmpty())
    }

    @Test
    fun ungroupedAndEmptyGroupsCannotConfirmOffers() {
        assertTrue(isUngroupedJourneyGroup("UNGROUPED"))
        assertFalse(isUngroupedJourneyGroup("g_0001"))
        assertFalse(canConfirmOfferForGroup(JourneyGroup("UNGROUPED", "未归类", 2)))
        assertFalse(canConfirmOfferForGroup(JourneyGroup("g_0001", "旧组", 0)))
        assertTrue(canConfirmOfferForGroup(JourneyGroup("g_0002", "进阶班", 1)))
    }

    @Test
    fun checkoutEvidenceAnchorSaverRoundTrips() {
        val anchors = listOf(
            Anchor("mt_0001", null, "实付 259.00 元\n订单号 ORD-9"),
            Anchor("mt_0002", listOf(0.1, 0.2, 0.8, 0.3), "支付成功 \"259\""),
        )
        val restored = decodeAnchors(encodeAnchors(anchors))
        assertEquals(anchors, restored)
        assertTrue(decodeAnchors("").isEmpty())
        assertTrue(decodeAnchors("not-json").isEmpty())
    }

    /** 12-24 T3/T4/M1 专项条目的中文标签；未知类型不吞掉原值。 */
    @Test
    fun provincialDecisionKindsHaveLabels() {
        assertEquals("充值基础到账", com.emptor.app.ui.journey.decisionKindLabel("RECHARGE_CREDIT"))
        assertEquals("首充赠送待核", com.emptor.app.ui.journey.decisionKindLabel("RECHARGE_BONUS_PENDING"))
        assertEquals("疑似重复已购", com.emptor.app.ui.journey.decisionKindLabel("REPEAT_PURCHASE"))
        assertEquals("已有同类有效权益", com.emptor.app.ui.journey.decisionKindLabel("ACTIVE_BENEFIT"))
        assertEquals("CUSTOM", com.emptor.app.ui.journey.decisionKindLabel("CUSTOM"))
    }

    /** P1-03：待办与资料缺失分开计数；MISSING / ISSUE 不计入待办。 */
    @Test
    fun reminderSplitSeparatesTodosFromMaterialIssues() {
        val split = com.emptor.app.ui.journey.splitDecisionReminders(
            listOf("INTENT_CONFLICT", "MISSING", "ISSUE", "REPEAT_PURCHASE", "RECHARGE_BONUS_PENDING"),
        )
        assertEquals(3, split.todos)
        assertEquals(2, split.materialIssues)
        val none = com.emptor.app.ui.journey.splitDecisionReminders(emptyList())
        assertEquals(0, none.todos)
        assertEquals(0, none.materialIssues)
    }

    /** P1-08：识别/资料类提示按类型给动作；普通待办不硬加提示。 */
    @Test
    fun actionHintsOnlyForIssueLikeKinds() {
        assertTrue(com.emptor.app.ui.journey.decisionItemActionHint("MISSING").isNotEmpty())
        assertTrue(com.emptor.app.ui.journey.decisionItemActionHint("ISSUE").isNotEmpty())
        assertTrue(com.emptor.app.ui.journey.decisionItemActionHint("REPEAT_PURCHASE").contains("误重录"))
        assertEquals("", com.emptor.app.ui.journey.decisionItemActionHint("DIFFERENCE"))
        assertEquals("", com.emptor.app.ui.journey.decisionItemActionHint(null))
    }

    /** T4 日期输入：只认 yyyy-MM-dd，解析不了就拒，不自作主张补日期。 */
    @Test
    fun dayInputParsesStrictly() {
        val parsed = JourneyPresentationTestHelper.day("2026-12-24")
        assertTrue(parsed != null && parsed > 0)
        assertEquals("2026-12-24", JourneyPresentationTestHelper.dayBack(parsed))
        assertNull(JourneyPresentationTestHelper.day("2026/12/24"))
        assertNull(JourneyPresentationTestHelper.day("12-24"))
        assertNull(JourneyPresentationTestHelper.day("2026-13-45"))
        assertEquals("", JourneyPresentationTestHelper.dayBack(null))
    }

    /** A3：次卡周数与计划每周次数选填十进制校验。 */
    @Test
    fun optionalNonNegativeDecimalValidation() {
        assertTrue(com.emptor.app.ui.journey.isOptionalNonNegativeDecimal(""))
        assertTrue(com.emptor.app.ui.journey.isOptionalNonNegativeDecimal("1"))
        assertTrue(com.emptor.app.ui.journey.isOptionalNonNegativeDecimal("1.5"))
        assertTrue(com.emptor.app.ui.journey.isOptionalNonNegativeDecimal("0"))
        assertFalse(com.emptor.app.ui.journey.isOptionalNonNegativeDecimal("-1"))
        assertFalse(com.emptor.app.ui.journey.isOptionalNonNegativeDecimal("abc"))
        assertFalse(com.emptor.app.ui.journey.isOptionalNonNegativeDecimal("1.2.3"))
    }

    /** A4：纯结清开关显隐随最后一条退款事件状态变化（不替代引擎裁定）。 */
    @Test
    fun unsettledRefundOutcomeVisibilityMatchesLastRefundEvent() {
        val o1 = com.emptor.engine.api.OutcomeEvent("oe_1", "pu_1", commitment = "退款", refundMinor = 500, refundSettled = false)
        val o2 = com.emptor.engine.api.OutcomeEvent("oe_2", "pu_1", commitment = "到账", refundMinor = null, refundSettled = true)
        val o3 = com.emptor.engine.api.OutcomeEvent("oe_3", "pu_1", commitment = "追加退款", refundMinor = 800, refundSettled = false)
        assertFalse(com.emptor.app.ui.journey.hasUnsettledRefundOutcome(emptyList()))
        assertTrue(com.emptor.app.ui.journey.hasUnsettledRefundOutcome(listOf(o1)))
        assertFalse(com.emptor.app.ui.journey.hasUnsettledRefundOutcome(listOf(o1, o2)))
        assertTrue(com.emptor.app.ui.journey.hasUnsettledRefundOutcome(listOf(o1, o2, o3)))
    }
}

/** 测试模块与生产代码同为 app，internal 函数经由此桥接暴露给同模块测试。 */
internal object JourneyPresentationTestHelper {
    fun parse(raw: String): Long? = com.emptor.app.ui.journey.parseMoneyToMinor(raw)
    fun input(minor: Long?): String = com.emptor.app.ui.journey.formatMoneyInput(minor)
    fun tierChanged(existing: String?, next: String): Boolean =
        com.emptor.app.ui.journey.tierScopedFieldsNeedReset(existing, next)
    fun purchaseSummary(purchase: Purchase): String =
        com.emptor.app.ui.journey.purchaseSnapshotSummary(purchase)
    fun day(raw: String): Long? = com.emptor.app.ui.journey.parseDayToMillis(raw)
    fun dayBack(millis: Long?): String = com.emptor.app.ui.journey.formatMillisToDay(millis)
}
