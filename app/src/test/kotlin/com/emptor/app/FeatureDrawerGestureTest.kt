package com.emptor.app

import com.emptor.app.ui.components.FeatureDrawerMotion
import com.emptor.app.ui.components.canStartDrawerSwipe
import com.emptor.app.ui.components.shouldOpenDrawer
import com.emptor.app.ui.components.drawerDepth
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FeatureDrawerGestureTest {
    @Test fun spatialCardTransformsContinuouslyAndReturnsToIdentity() {
        val closed = drawerDepth(0f)
        val halfway = drawerDepth(.5f)
        val open = drawerDepth(1f)
        assertEquals(0f, closed.translation, .001f)
        assertEquals(1f, closed.scale, .001f)
        assertEquals(0f, closed.rotation, .001f)
        assertTrue(halfway.translation in 0f..open.translation)
        assertTrue(halfway.scale in open.scale..closed.scale)
        assertTrue(halfway.rotation in open.rotation..closed.rotation)
        assertEquals(open, drawerDepth(2f))
        assertEquals(closed, drawerDepth(-1f))
    }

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

    @Test fun earlyDirectionLockRejectsVerticalAndWrongWayGestures() {
        val wait = com.emptor.app.ui.components.DrawerGestureIntent.WAIT
        val accept = com.emptor.app.ui.components.DrawerGestureIntent.ACCEPT
        val reject = com.emptor.app.ui.components.DrawerGestureIntent.REJECT
        assertEquals(wait, com.emptor.app.ui.components.drawerGestureIntent(2f, 1f, 8f, false))
        assertEquals(reject, com.emptor.app.ui.components.drawerGestureIntent(5f, 12f, 8f, false))
        assertEquals(accept, com.emptor.app.ui.components.drawerGestureIntent(12f, 3f, 8f, false))
        assertEquals(reject, com.emptor.app.ui.components.drawerGestureIntent(-12f, 3f, 8f, false))
        assertEquals(accept, com.emptor.app.ui.components.drawerGestureIntent(-12f, 3f, 8f, true))
        assertTrue(shouldOpenDrawer(-180f, 300f, 0f, 650f))
        assertFalse(shouldOpenDrawer(-120f, 300f, 0f, 650f, startedOpen = true))
        assertTrue(shouldOpenDrawer(-45f, 300f, 0f, 650f, startedOpen = true))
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
