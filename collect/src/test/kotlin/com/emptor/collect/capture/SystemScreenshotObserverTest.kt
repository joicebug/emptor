package com.emptor.collect.capture

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P56 之后的判据：
 * 1）路径里有完整的 `Screenshots` 目录段 → 算系统截图，不看 owner（鸿蒙/国产 ROM 会换写入方）；
 * 2）路径里没有该段时，只有 owner 是 SystemUI 才兜底算；
 * 3）`ScreenshotsBackup`、`MyScreenshots` 这类相似目录不算。
 */
class SystemScreenshotObserverTest {
    @Test fun matchesOnlyTheExactScreenshotsSegment() {
        assertTrue(isSystemScreenshot("com.example.gallery", "Pictures/Screenshots/"))
        assertTrue(isSystemScreenshot("com.example.gallery", "DCIM/screenshots"))
        assertTrue(isSystemScreenshot(null, "Pictures/Screenshots/"))
        assertFalse(isSystemScreenshot("com.example.gallery", "Pictures/ScreenshotsBackup/"))
        assertFalse(isSystemScreenshot("com.example.gallery", "Pictures/MyScreenshots/"))
        assertFalse(isSystemScreenshot("com.example.gallery", "Pictures/"))
    }

    @Test fun fallsBackToSystemUiOwnerWithoutScreenshotsSegment() {
        assertTrue(isSystemScreenshot("com.android.systemui", "Pictures/"))
        assertTrue(isSystemScreenshot("com.android.systemui", null))
        assertFalse(isSystemScreenshot("com.android.shell", "Pictures/"))
        assertFalse(isSystemScreenshot(null, "Pictures/"))
    }
}