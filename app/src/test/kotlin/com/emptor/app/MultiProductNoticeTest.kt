package com.emptor.app

import com.emptor.app.ui.components.shouldSuggestSeparateSessions
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiProductNoticeTest {
    @Test
    fun eightOrFewerMaterialsDoNotTriggerTheReminder() {
        for (count in 0..8) assertFalse(shouldSuggestSeparateSessions(count))
    }

    @Test
    fun moreThanEightMaterialsTriggerTheReminder() {
        assertTrue(shouldSuggestSeparateSessions(9))
        assertTrue(shouldSuggestSeparateSessions(31))
    }
}
