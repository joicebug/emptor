package com.emptor.app

import com.emptor.app.ui.decision.scrollPointActions
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PointActionLayoutTest {
    @Test fun footerOnlyPinnedWhenReadingViewportIsLargeEnough() {
        assertFalse(scrollPointActions(393f, 650f, 1f))
        assertTrue(scrollPointActions(320f, 650f, 1f))
        assertTrue(scrollPointActions(800f, 300f, 1f))
        assertTrue(scrollPointActions(393f, 650f, 1.5f))
    }
}
