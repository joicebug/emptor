package com.emptor.collect.capture

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SystemScreenshotObserverTest {
    @Test fun requiresACompleteScreenshotsDirectorySegment() {
        val owner = "com.android.systemui"
        assertTrue(isSystemScreenshot(owner, "Pictures/Screenshots/"))
        assertTrue(isSystemScreenshot(owner, "DCIM/screenshots"))
        assertFalse(isSystemScreenshot(owner, "Pictures/ScreenshotsBackup/"))
        assertFalse(isSystemScreenshot(owner, "Pictures/MyScreenshots/"))
        assertFalse(isSystemScreenshot(owner, null))
    }

    @Test fun requiresAnExplicitSystemUiOwner() {
        assertFalse(isSystemScreenshot("com.android.shell", "Pictures/Screenshots/"))
        assertFalse(isSystemScreenshot(null, "Pictures/Screenshots/"))
    }
}
