package com.emptor.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ImageRectMapperTest {
    @Test fun pixelRectMapsFromOriginalImageDimensions() {
        val r = requireNotNull(relativeImageRect(listOf(400.0, 600.0, 800.0, 900.0), 1600, 1200))
        assertEquals(.25f, r.left, .0001f)
        assertEquals(.50f, r.top, .0001f)
        assertEquals(.25f, r.width, .0001f)
        assertEquals(.25f, r.height, .0001f)
    }

    @Test fun invalidAndMissingRectsDoNotDrawHighlight() {
        assertNull(relativeImageRect(null, 1000, 1000))
        assertNull(relativeImageRect(listOf(20.0, 10.0, 11.0, 80.0), 1000, 1000))
        assertNull(relativeImageRect(listOf(0.0, 0.0, 1200.0, 12.0), 1000, 1000))
        assertNull(relativeImageRect(listOf(Double.NaN, 0.0, 10.0, 20.0), 1000, 1000))
        assertNull(relativeImageRect(listOf(0.0, 0.0, 10.0, 20.0), 0, 1000))
    }
}
