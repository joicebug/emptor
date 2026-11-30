package com.emptor.app

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import com.emptor.app.ui.PullLogoState
import com.emptor.app.ui.RefreshResult
import kotlinx.coroutines.delay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Logo tracks only positive unconsumed top overscroll; release uses a single spring. */
class PullLogoStateTest {
    @Test
    fun pullOnlyRespondsToPositiveUnconsumedUserDrag() = runTest {
        val state = PullLogoState(maxPullPx = 92f, scope = this)
        val connection = state.nestedConnection
        connection.onPostScroll(Offset(0f, 50f), Offset.Zero, NestedScrollSource.UserInput)
        assertEquals(0f, state.pulledPx, 0.001f)
        connection.onPostScroll(Offset.Zero, Offset(0f, -40f), NestedScrollSource.UserInput)
        assertEquals(0f, state.pulledPx, 0.001f)
        connection.onPostScroll(Offset.Zero, Offset(0f, 100f), NestedScrollSource.SideEffect)
        assertEquals(0f, state.pulledPx, 0.001f)
        val consumed = connection.onPostScroll(
            Offset.Zero, Offset(0f, 100f), NestedScrollSource.UserInput,
        )
        assertEquals(55f, state.pulledPx, 0.001f)
        assertEquals(100f, consumed.y, 0.001f)
    }

    @Test
    fun revealClampsAndReverseDragClosesSmoothlyWithoutJump() = runTest {
        val state = PullLogoState(maxPullPx = 92f, scope = this)
        val connection = state.nestedConnection
        connection.onPostScroll(Offset.Zero, Offset(0f, 900f), NestedScrollSource.UserInput)
        assertEquals(92f, state.pulledPx, 0.001f)

        val partial = connection.onPreScroll(Offset(0f, -20f), NestedScrollSource.UserInput)
        assertEquals(-20f, partial.y, 0.001f)
        assertEquals(81f, state.pulledPx, 0.001f)

        val remainder = connection.onPreScroll(Offset(0f, -500f), NestedScrollSource.UserInput)
        assertTrue(remainder.y < 0f && remainder.y > -500f)
        assertEquals(0f, state.pulledPx, 0.001f)
    }

    @Test
    fun thresholdArmsRefreshAndRepeatedReleaseDoesNotTriggerTwice() = runTest {
        val springScope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        var calls = 0
        try {
            val state = PullLogoState(92f, springScope) { calls++; RefreshResult.UPDATED }
            val connection = state.nestedConnection
            connection.onPostScroll(Offset.Zero, Offset(0f, 100f), NestedScrollSource.UserInput)
            assertTrue(!state.armed)
            connection.onPostScroll(Offset.Zero, Offset(0f, 50f), NestedScrollSource.UserInput)
            assertTrue(state.armed)
            state.release()
            state.release()
            connection.onPostFling(Velocity.Zero, Velocity.Zero)
            assertTrue(state.refreshing)
            testScheduler.runCurrent()
            assertEquals(1, calls)
            state.reset()
            assertTrue(!state.refreshing)
            assertEquals(0f, state.pulledPx, .001f)
        } finally {
            springScope.cancel()
        }
    }

    @Test
    fun explicitRefreshReportsRealFailureAndCoalescesTaps() = runTest {
        val worker = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        try {
            var calls = 0
            val state = PullLogoState(92f, worker) { calls++; RefreshResult.FAILED }
            state.requestRefresh()
            state.requestRefresh()
            testScheduler.runCurrent()
            assertEquals(1, calls)
            assertEquals(RefreshResult.FAILED, state.result)
            state.reset()
            assertEquals(null, state.result)
        } finally { worker.cancel() }
    }

    @Test
    fun timeoutIsNotReportedAsSuccess() = runTest {
        val worker = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        try {
            val state = PullLogoState(92f, worker) { delay(60_000); RefreshResult.UPDATED }
            state.requestRefresh()
            testScheduler.runCurrent()
            testScheduler.advanceTimeBy(15_001)
            assertEquals(RefreshResult.TIMEOUT, state.result)
            state.reset()
        } finally { worker.cancel() }
    }

    @Test
    fun releaseDoesNotSnapInstantlyButNavigationResetHidesImmediately() = runTest {
        // Keep the spring in a separate lazy scope to assert its initial state
        // without requiring a Compose frame clock in a local JVM unit test.
        val springScope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        try {
            val state = PullLogoState(maxPullPx = 92f, scope = springScope)
            state.nestedConnection.onPostScroll(
                Offset.Zero, Offset(0f, 80f), NestedScrollSource.UserInput,
            )
            val dragged = state.pulledPx
            state.release()
            assertEquals(dragged, state.pulledPx, 0.001f)
            state.reset()
            assertEquals(0f, state.pulledPx, 0.001f)

            state.nestedConnection.onPostScroll(
                Offset.Zero, Offset(0f, 80f), NestedScrollSource.UserInput,
            )
            state.nestedConnection.onPostFling(Velocity.Zero, Velocity.Zero)
            assertEquals(dragged, state.pulledPx, 0.001f)
            state.reset()
            assertEquals(0f, state.pulledPx, 0.001f)
        } finally {
            springScope.cancel()
        }
    }
}
