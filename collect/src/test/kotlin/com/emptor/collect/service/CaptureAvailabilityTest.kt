package com.emptor.collect.service

import org.junit.Assert.*
import org.junit.Test

class CaptureAvailabilityTest {
    @Test fun screenshotGateRejectsApi29BeforeEitherPlatformCall() {
        assertFalse(supportsScreenshot(29))
        assertTrue(supportsScreenshot(30))
        assertTrue(supportsScreenshot(34))
    }

    @Test fun settingsOffDoesNotImplyAnObservedRefusal() {
        assertEquals(ReadDisconnect.DISABLED, readDisconnect(false, true))
        assertEquals(ReadDisconnect.DECLINED, readDisconnect(false, true, declined = true))
        assertEquals(ReadDisconnect.DISCONNECTED, readDisconnect(null, true))
        assertFalse(readDisconnect(false, true).recover)
        assertFalse(readDisconnect(true, true, declined = true).recover)
        assertFalse(readDisconnect(true, false).recover)
        assertTrue(readDisconnect(true, true).recover)
    }

    @Test fun previewRedactsSplitSecretsWithoutRemovingTerms() {
        assertEquals("验证码：［已遮盖］\n支付密码：［已遮盖］\n有效期 4 周",
            redactPreview("验证码：\n830621\n支付密码 123456\n有效期 4 周"))
    }
}
