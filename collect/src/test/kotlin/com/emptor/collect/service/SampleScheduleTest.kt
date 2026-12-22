package com.emptor.collect.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SampleScheduleTest {
    private val samples = SampleSchedule()

    @Test fun pagePreemptsBackgroundRefreshEvenWhileWorkerIsBusy() {
        samples.start(0)
        samples.request(50, true, SampleTrigger.CONTENT)
        assertEquals(2500L, samples.due)
        samples.request(100, true, SampleTrigger.PAGE)
        samples.request(140, true, SampleTrigger.CONTENT)
        assertEquals(550L, samples.due)
    }

    @Test fun repeatedWindowEventsHaveABoundedSettleTime() {
        for (t in 0L..600L step 100) samples.request(t, false, SampleTrigger.PAGE)
        assertEquals(520L, samples.due)
    }

    @Test fun scrollMovesDeadlineToLastPauseAndContentCannotDelayIt() {
        samples.start(0)
        samples.request(300, false, SampleTrigger.SCROLL)
        samples.request(460, false, SampleTrigger.SCROLL)
        samples.request(480, false, SampleTrigger.CONTENT)
        assertEquals(690L, samples.due)
    }

    @Test fun uninterruptedScrollHasAMaximumWaitAndOneTrailingSample() {
        for (t in 0L..1400L step 100) samples.request(t, false, SampleTrigger.SCROLL)
        assertEquals(1500L, samples.due)
        samples.start(1500)
        assertNull(samples.due)
        samples.request(1510, false, SampleTrigger.SCROLL)
        assertEquals(2050L, samples.due)
    }

    @Test fun clickCanAdvanceAnAutomaticContentRefresh() {
        samples.start(0)
        samples.request(100, true, SampleTrigger.CONTENT)
        samples.request(700, true, SampleTrigger.CLICK)
        assertEquals(1000L, samples.due)
    }

    @Test fun tickerDoesNotPostponeOrAccelerateOrdinaryRefresh() {
        for (auto in listOf(false, true)) {
            samples.start(0)
            for (t in 100L..1400L step 100) samples.request(t, auto, SampleTrigger.CONTENT)
            assertEquals(if (auto) 2500L else 1500L, samples.due)
        }
    }

    @Test fun windowProbeIsBoundedAndNewSessionHasNoStaleDeadline() {
        samples.start(1000)
        samples.request(1100, false, SampleTrigger.PAGE)
        assertTrue(samples.waitForWindow(1550))
        assertEquals(1700L, samples.due)
        assertTrue(samples.waitForWindow(1700))
        assertEquals(1900L, samples.due)
        assertFalse(samples.waitForWindow(1900))
        samples.reset()
        assertNull(samples.due)
        samples.request(1100, false, SampleTrigger.PAGE)
        assertEquals(1510L, samples.due)
        assertTrue(samples.waitForWindow(1510))
    }
}
