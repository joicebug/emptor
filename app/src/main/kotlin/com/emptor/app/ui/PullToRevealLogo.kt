package com.emptor.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.CircularProgressIndicator
import com.emptor.app.ui.components.EditPalette
import kotlinx.coroutines.delay
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.emptor.app.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Show the logo only after a scrollable child reaches its top and leaves positive
 * unconsumed drag distance. Drag updates the render layer directly (no animation
 * competing with the finger); only the release runs a spring.
 */
internal class PullLogoState(
    private val maxPullPx: Float,
    private val scope: CoroutineScope,
    private val onRefresh: suspend () -> Unit = {},
) {
    companion object {
        private const val RESISTANCE = 0.55f
    }

    var pulledPx by mutableFloatStateOf(0f)
        private set

    var refreshing by mutableStateOf(false)
        private set
    val armed by derivedStateOf { pulledPx >= maxPullPx * .76f }
    private var settleJob: Job? = null

    val nestedConnection: NestedScrollConnection = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (refreshing) return Offset.Zero
            // Reversing drag closes the gap progressively, not with an abrupt jump.
            if (source != NestedScrollSource.UserInput || available.y >= 0f || pulledPx <= 0f) {
                return Offset.Zero
            }
            stopSettle()
            val usedY = maxOf(available.y, -pulledPx / RESISTANCE)
            pulledPx = (pulledPx + usedY * RESISTANCE).coerceAtLeast(0f)
            return Offset(0f, usedY)
        }

        override fun onPostScroll(
            consumed: Offset,
            available: Offset,
            source: NestedScrollSource,
        ): Offset {
            if (refreshing || source != NestedScrollSource.UserInput || available.y <= 0f) return Offset.Zero
            stopSettle()
            pulledPx = (pulledPx + available.y * RESISTANCE).coerceAtMost(maxPullPx)
            // Keep platform overscroll from simultaneously stretching the page.
            return Offset(0f, available.y)
        }

        override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
            release()
            return Velocity.Zero
        }
    }

    private fun stopSettle() {
        settleJob?.cancel()
        settleJob = null
    }

    fun release() {
        if (pulledPx <= 0f || refreshing || settleJob?.isActive == true) return
        val trigger = armed
        if (trigger) refreshing = true
        settleJob = scope.launch {
            if (trigger) {
                pulledPx = maxPullPx
                try {
                    onRefresh()
                    delay(250)
                } finally {
                    refreshing = false
                }
            }
            Animatable(pulledPx).animateTo(
                targetValue = 0f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMedium,
                ),
            ) {
                pulledPx = value
            }
            pulledPx = 0f
        }
    }

    /** Navigation changes must not carry a half-visible logo to another page. */
    fun reset() {
        stopSettle()
        refreshing = false
        pulledPx = 0f
    }
}

@Composable
internal fun rememberPullLogoState(onRefresh: suspend () -> Unit): PullLogoState {
    val maxPullPx = with(LocalDensity.current) { 108.dp.toPx() }
    val scope = rememberCoroutineScope()
    val refresh by rememberUpdatedState(onRefresh)
    return remember(maxPullPx, scope) { PullLogoState(maxPullPx, scope) { refresh() } }
}

/** Observe finger-up without consuming touch events from nested scrollables. */
internal fun Modifier.releasePullLogoOnPointerUp(state: PullLogoState): Modifier =
    this.pointerInput(state) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            do {
                val event = awaitPointerEvent(PointerEventPass.Final)
            } while (event.changes.any { it.pressed })
            state.release()
        }
    }

/**
 * A stable composition tree: read the pull offset ONLY inside graphicsLayer
 * blocks, not in composable content. This changes layer properties per frame,
 * without recomposing the entire page, lists, or the Dock backdrop hierarchy.
 */
@Composable
internal fun PullLogoOverlay(
    state: PullLogoState,
    maxHeightPx: Float,
    content: @Composable () -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.align(Alignment.TopCenter).graphicsLayer {
                val progress = (state.pulledPx / maxHeightPx).coerceIn(0f, 1f)
                alpha = progress
                translationY = -28.dp.toPx() * (1f - progress)
            },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.size(58.dp), contentAlignment = Alignment.Center) {
                Image(painterResource(R.drawable.emptor_logo), contentDescription = null,
                    modifier = Modifier.size(48.dp), contentScale = ContentScale.Fit)
                if (state.refreshing) CircularProgressIndicator(
                    modifier = Modifier.size(56.dp), color = EditPalette.Forest, strokeWidth = 2.dp,
                )
            }
            Text(
                if (state.refreshing) "正在刷新…" else if (state.armed) "松手刷新" else "继续下拉刷新",
                color = EditPalette.Subtext,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Box(
            modifier = Modifier.fillMaxSize().graphicsLayer {
                translationY = state.pulledPx
            },
        ) {
            content()
        }
    }
}
