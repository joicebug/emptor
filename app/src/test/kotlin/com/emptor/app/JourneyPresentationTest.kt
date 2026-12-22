package com.emptor.app


import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
}

/** 测试模块与生产代码同为 app，internal 函数经由此桥接暴露给同模块测试。 */
internal object JourneyPresentationTestHelper {
    fun parse(raw: String): Long? = com.emptor.app.ui.journey.parseMoneyToMinor(raw)
    fun input(minor: Long?): String = com.emptor.app.ui.journey.formatMoneyInput(minor)
}