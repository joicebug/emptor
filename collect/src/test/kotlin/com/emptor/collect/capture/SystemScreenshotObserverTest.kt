package com.emptor.collect.capture

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SystemScreenshotObserverTest {
    @Test fun requiresACompleteScreenshotsDirectorySegment() {
        assertTrue(isScreenshotDirectory("Pictures/Screenshots/"))
        assertTrue(isScreenshotDirectory("DCIM/screenshots"))
        assertFalse(isScreenshotDirectory("Pictures/ScreenshotsBackup/"))
        assertFalse(isScreenshotDirectory("Pictures/MyScreenshots/"))
        assertFalse(isScreenshotDirectory(null))
    }
}
