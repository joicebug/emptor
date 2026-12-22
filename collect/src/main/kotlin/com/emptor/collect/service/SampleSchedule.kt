package com.emptor.collect.service

internal enum class SampleTrigger { PAGE, SCROLL, CLICK, CONTENT }

/** One pending deadline on the service looper, including events received during tree/PNG work. */
internal class SampleSchedule {
    var due: Long? = null
        private set
    private var windowProbes = 0
    private var lastStart: Long? = null
    private var firstScroll: Long? = null
    private var firstPage: Long? = null

    fun request(now: Long, automatic: Boolean, trigger: SampleTrigger) {
        val earliest = lastStart?.plus(550L) ?: 0L
        val interval = if (automatic) 2_500L else 1_500L
        val normal = lastStart?.plus(interval) ?: now
        when (trigger) {
            SampleTrigger.PAGE -> {
                firstScroll = null
                // The activity and its focused window can send separate state events.
                val start = firstPage ?: now
                firstPage = start
                due = maxOf(earliest, minOf(now + 410L, start + 520L))
            }
            SampleTrigger.SCROLL -> {
                // Wait for a pause, but keep sampling during a long uninterrupted fling.
                val start = firstScroll ?: now
                firstScroll = start
                due = maxOf(earliest, minOf(now + 230L, start + interval))
            }
            SampleTrigger.CLICK -> due = minOf(due ?: Long.MAX_VALUE, maxOf(earliest, now + 300L))
            SampleTrigger.CONTENT -> if (due == null) due = maxOf(now + 350L, normal)
        }
    }

    // During an activity transition the tree may be readable before the window gains focus.
    fun waitForWindow(now: Long): Boolean {
        // Do not publish a half-transition tree and a second copy of the settled page.
        // A permanently unavailable screenshot still falls back to text after 350 ms.
        val delay = when (windowProbes) {
            0 -> 150L
            1 -> 200L
            else -> return false
        }
        windowProbes++
        due = now + delay
        return true
    }

    fun start(now: Long) {
        reset()
        lastStart = now
    }

    fun reset() {
        windowProbes = 0
        lastStart = null
        firstScroll = null
        firstPage = null
        due = null
    }
}
