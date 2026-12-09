package com.emptor.app

import com.emptor.app.entry.EntryPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The A UI and the upstream v0.4 intake adapters must coexist after integration. */
class EntryPointIntegrationTest {
    @Test
    fun upstreamSubmitItemAdaptersKeepTheirKindsAndTriggers() {
        val shared = EntryPoint.shareItems(
            listOf("content://shared/item1", "content://shared/item2")
        )
        assertEquals(2, shared.size)
        assertEquals("IMAGE", shared.first().kind)
        assertEquals("USER_SHARE", shared.first().trigger)
        assertEquals("SHARED", shared.first().provenance)
        assertEquals("content://shared/item2", shared.last().uri)
        assertNull(shared.first().text)

        val selected = EntryPoint.pickedItems(listOf("content://picked/item3"))
        assertEquals(1, selected.size)
        assertEquals("IMAGE", selected.single().kind)
        assertEquals("USER_CAPTURE", selected.single().trigger)
        assertEquals("OBSERVED", selected.single().provenance)

        val pasted = EntryPoint.pasteItem("  交易条件  ")
        assertEquals("TEXT", pasted.kind)
        assertEquals("交易条件", pasted.text)
        assertEquals("USER_PASTE", pasted.trigger)
        assertEquals("USER_NOTE", pasted.provenance)
        assertNull(pasted.uri)
    }
}
