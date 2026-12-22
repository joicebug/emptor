package com.emptor.collect.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadPageScreenshotTest {
    @Test fun onlyWindowScreenshotsCanUseFocusedFullSizeSlidingWindows() {
        assertTrue(allowsWindowOffset(35, 1, 0, 1080, 2280, 1080, 2280))
        assertTrue(allowsWindowOffset(34, -193, 0, 1080, 2280, 1080, 2280))
        assertTrue(allowsWindowOffset(35, 0, 196, 1080, 2280, 1080, 2280))
        assertFalse(allowsWindowOffset(33, 1, 0, 1080, 2280, 1080, 2280))
        assertFalse(allowsWindowOffset(35, 540, 0, 1080, 2280, 1080, 2280))
        assertFalse(allowsWindowOffset(35, 0, -1140, 1080, 2280, 1080, 2280))
        assertFalse(allowsWindowOffset(35, -1, 1, 1080, 2280, 1080, 2280))
        assertFalse(allowsWindowOffset(35, 1, 0, 540, 2280, 1080, 2280))
        assertFalse(allowsWindowOffset(35, 1, 0, 1080, 2279, 1080, 2280))
    }
}
