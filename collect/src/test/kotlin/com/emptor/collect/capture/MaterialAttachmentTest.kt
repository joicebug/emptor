package com.emptor.collect.capture

import org.junit.Assert.*
import org.junit.Test

class MaterialAttachmentTest {
    @Test fun mixedQueuePreservesChronologyWithoutSpendingImageSlotsOnNotes() {
        val photos = (1..7).map { MaterialAttachment("pic$it", true) }
        val rows = photos + MaterialAttachment("note", false)
        val pages = attachmentPages(rows)
        assertEquals(rows.drop(1), pages.first())
        assertEquals(listOf(photos.first()), pages.last())
        assertEquals(rows, pages.reversed().flatten())
    }

    @Test fun onlyNewestOccurrenceIsKeptAndNoEmptyBatchIsSent() {
        val one = MaterialAttachment("a", false)
        assertEquals(listOf(listOf(one.copy(hasImage = true))),
            attachmentPages(listOf(one, one.copy(hasImage = true))))
        assertTrue(attachmentPages(listOf(MaterialAttachment("", false))).isEmpty())
        val rows = (1..27).map { MaterialAttachment("m$it", false) }
        assertEquals(listOf(12, 12, 3), attachmentPages(rows).map { it.size })
        assertEquals(rows, attachmentPages(rows).reversed().flatten())
    }
}
