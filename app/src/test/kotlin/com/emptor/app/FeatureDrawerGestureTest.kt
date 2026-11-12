package com.emptor.app

import com.emptor.app.ui.components.FeatureDrawerMotion
import com.emptor.app.ui.components.canStartDrawerSwipe
import com.emptor.app.ui.components.shouldOpenDrawer
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FeatureDrawerGestureTest {
    @Test fun drawerFollowsFingerAndClampsWithoutAnimation() = runTest {
        val state = FeatureDrawerMotion(300f, this)
        assertEquals(-300f, state.offsetPx, 0.001f)
        assertFalse(state.visible)
        state.startDrag()
        state.dragBy(110f)
        assertTrue(state.visible)
        assertEquals(-190f, state.offsetPx, 0.001f)
        state.dragBy(45f)
        assertEquals(-145f, state.offsetPx, 0.001f)
        state.dragBy(500f)
        assertEquals(0f, state.offsetPx, 0.001f)
        state.dragBy(-550f)
        assertEquals(-300f, state.offsetPx, 0.001f)
    }

    @Test fun thresholdAndFlingDirectionDetermineSnap() {
        assertFalse(shouldOpenDrawer(-210f, 300f, 0f, 800f))
        assertTrue(shouldOpenDrawer(-90f, 300f, 0f, 800f))
        assertTrue(shouldOpenDrawer(-210f, 300f, 1100f, 800f))
        assertFalse(shouldOpenDrawer(-20f, 300f, -1100f, 800f))
    }

    @Test fun swipeRegionDoesNotStealCentralPageGestures() {
        assertTrue(canStartDrawerSwipe(false, 50f, 76f, 320f))
        assertTrue(canStartDrawerSwipe(false, 76f, 76f, 320f))
        assertFalse(canStartDrawerSwipe(false, 180f, 76f, 320f))
        assertTrue(canStartDrawerSwipe(true, 180f, 76f, 320f))
        assertFalse(canStartDrawerSwipe(true, 500f, 76f, 320f))
        assertFalse(canStartDrawerSwipe(true, -1f, 76f, 320f))
    }
}
