package com.emptor.app

import androidx.compose.ui.geometry.Rect
import com.emptor.app.ui.navigation.backdropOverlaps
import org.junit.Assert.*
import org.junit.Test

class BackdropGeometryTest {
    @Test fun reservedDockSpaceDoesNotRecordUnrelatedContent() {
        val content = Rect(0f, 0f, 1080f, 2150f)
        assertFalse(backdropOverlaps(content, Rect(48f, 2160f, 1032f, 2320f)))
        assertFalse(backdropOverlaps(content, Rect(48f, 2150f, 1032f, 2320f)))
        assertFalse(backdropOverlaps(content, Rect.Zero))
        assertTrue(backdropOverlaps(content, Rect(48f, 2080f, 1032f, 2320f)))
    }
}
