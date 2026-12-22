package com.emptor.app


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
}

/** 测试模块与生产代码同为 app，internal 函数经由此桥接暴露给同模块测试。 */
internal object JourneyPresentationTestHelper {
    fun parse(raw: String): Long? = com.emptor.app.ui.journey.parseMoneyToMinor(raw)
    fun input(minor: Long?): String = com.emptor.app.ui.journey.formatMoneyInput(minor)
    fun tierChanged(existing: String?, next: String): Boolean =
        com.emptor.app.ui.journey.tierScopedFieldsNeedReset(existing, next)
    fun purchaseSummary(purchase: Purchase): String =
        com.emptor.app.ui.journey.purchaseSnapshotSummary(purchase)
}
