package com.emptor.app.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

data class FeatureNavItem(
    val id: String,
    val title: String,
    val glyph: String,
    val description: String,
)

/** Direction wins for a sufficiently fast flick, distance wins for a slow drag. */
internal fun shouldOpenDrawer(
    offsetPx: Float,
    widthPx: Float,
    velocityX: Float,
    velocityThresholdPx: Float,
): Boolean {
    if (abs(velocityX) > velocityThresholdPx) return velocityX > 0f
    return (offsetPx + widthPx) / widthPx >= 0.50f
}

internal fun canStartDrawerSwipe(
    visible: Boolean,
    startX: Float,
    collapsedWidthPx: Float,
    drawerWidthPx: Float,
): Boolean = startX >= 0f && startX <= if (visible) drawerWidthPx else collapsedWidthPx

/** Drag updates only layer properties; a spring starts once on finger release. */
internal class FeatureDrawerMotion(
    private val drawerWidthPx: Float,
    private val scope: CoroutineScope,
) {
    var offsetPx by mutableFloatStateOf(-drawerWidthPx)
        private set
    var visible by mutableStateOf(false)
        private set
    private var settleJob: Job? = null

    fun startDrag() {
        settleJob?.cancel()
        settleJob = null
        visible = true
    }

    fun dragBy(deltaX: Float) {
        offsetPx = (offsetPx + deltaX).coerceIn(-drawerWidthPx, 0f)
    }

    fun endDrag(velocityX: Float, velocityThresholdPx: Float) {
        settle(shouldOpenDrawer(offsetPx, drawerWidthPx, velocityX, velocityThresholdPx))
    }

    fun open() = settle(true)
    fun close() = settle(false)

    private fun settle(toOpen: Boolean) {
        settleJob?.cancel()
        if (toOpen) visible = true
        val target = if (toOpen) 0f else -drawerWidthPx
        settleJob = scope.launch {
            Animatable(offsetPx).animateTo(
                targetValue = target,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMedium,
                ),
            ) { offsetPx = value }
            offsetPx = target
            if (!toOpen) visible = false
        }
    }
}

/**
 * ChatGPT-style lightweight mobile drawer: calm off-white surface, flat destinations,
 * subtle selected row and scrim. No persistent rail: only a top-left menu button.
 * Horizontal swipes in the edge activation zone are consumed after touch slop;
 * vertical scroll stays with content.
 */
@Composable
fun FeatureSidebar(
    feature: String,
    items: List<FeatureNavItem>,
    selectedId: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    showSections: Boolean = true,
    content: @Composable () -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val panelWidth = (maxWidth - 48.dp).coerceIn(220.dp, 330.dp)
        val density = LocalDensity.current
        val panelPx = with(density) { panelWidth.toPx() }
        // Edge activation region is wider than Android's system Back edge.
        // The visible top menu button is always an alternative.
        val swipeEdgePx = with(density) { 76.dp.toPx() }
        val velocityThresholdPx = with(density) { 850.dp.toPx() }
        val scope = rememberCoroutineScope()
        val motion = remember(panelPx, scope) { FeatureDrawerMotion(panelPx, scope) }
        BackHandler(enabled = motion.visible) { motion.close() }

        Box(
            Modifier.fillMaxSize().pointerInput(motion, swipeEdgePx, velocityThresholdPx) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (!canStartDrawerSwipe(
                            motion.visible, down.position.x, swipeEdgePx, panelPx,
                        )
                    ) return@awaitEachGesture

                    val tracker = VelocityTracker().apply {
                        addPosition(down.uptimeMillis, down.position)
                    }
                    var accepted = false
                    val first = awaitHorizontalTouchSlopOrCancellation(down.id) {
                            change: PointerInputChange, excess: Float ->
                        if (motion.visible || excess > 0f) {
                            motion.startDrag()
                            motion.dragBy(excess)
                            tracker.addPosition(change.uptimeMillis, change.position)
                            change.consume()
                            accepted = true
                        }
                    } ?: return@awaitEachGesture
                    if (!accepted) return@awaitEachGesture

                    var trackedId = first.id
                    var released = false
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == trackedId }
                            ?: event.changes.firstOrNull { it.pressed }
                            ?: break
                        if (!change.pressed) {
                            tracker.addPosition(change.uptimeMillis, change.position)
                            released = true
                            break
                        }
                        trackedId = change.id
                        val deltaX = change.positionChange().x
                        if (deltaX != 0f) {
                            motion.dragBy(deltaX)
                            change.consume()
                        }
                        tracker.addPosition(change.uptimeMillis, change.position)
                    }
                    motion.endDrag(
                        if (released) tracker.calculateVelocity().x else 0f,
                        velocityThresholdPx,
                    )
                }
            },
        ) {
            // No permanent left rail. The feature owns a full-width content canvas;
            // a single compact menu control remains at the top for discoverability.
            Column(Modifier.fillMaxSize()) {
                if (showSections) Row(
                    Modifier.fillMaxWidth().padding(start = 15.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        Modifier.size(48.dp)
                            .background(Color(0xFFFAF9F7), RoundedCornerShape(12.dp))
                            .clickable(role = Role.Button) { motion.open() }
                            .semantics { contentDescription = "展开" + feature + "侧边栏" },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("☰", fontSize = 23.sp, color = EditPalette.Forest)
                    }
                    Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()).selectableGroup(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        items.forEach { item ->
                            val active = selectedId == item.id
                            Box(Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp))
                                .background(if (active) EditPalette.Mint else Color.Transparent)
                                .selectable(selected = active, role = Role.Tab, onClick = { onSelect(item.id) })
                                .padding(horizontal = 11.dp), contentAlignment = Alignment.Center) {
                                Text(item.title, color = if (active) EditPalette.Forest else EditPalette.Subtext,
                                    fontSize = 14.sp, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1)
                            }
                        }
                    }
                }
                Box(Modifier.weight(1f).fillMaxWidth()) { content() }
            }

            // Hidden scrim has no hit area when fully closed.
            if (motion.visible) {
                Box(
                    Modifier.fillMaxSize()
                        .graphicsLayer {
                            alpha = (1f + motion.offsetPx / panelPx)
                                .coerceIn(0f, 1f) * 0.25f
                        }
                        .background(Color.Black)
                        .clickable(role = Role.Button) { motion.close() }
                        .semantics { contentDescription = "关闭" + feature + "菜单遮罩" },
                )
            }
            Column(
                Modifier.width(panelWidth).fillMaxHeight()
                    .graphicsLayer { translationX = motion.offsetPx }
                    .shadow(
                        elevation = 10.dp,
                        shape = RoundedCornerShape(topEnd = 22.dp, bottomEnd = 22.dp),
                        clip = false,
                    )
                    .background(
                        Color(0xFFFAFAF9),
                        RoundedCornerShape(topEnd = 22.dp, bottomEnd = 22.dp),
                    )
                    .padding(start = 20.dp, end = 18.dp, top = 20.dp, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(
                            feature, fontSize = 23.sp, fontWeight = FontWeight.SemiBold,
                            color = EditPalette.Ink,
                        )
                    }
                    Box(
                        Modifier.size(38.dp)
                            .background(Color(0xFFEFEFEE), RoundedCornerShape(12.dp))
                            .clickable(role = Role.Button) { motion.close() }
                            .semantics { contentDescription = "收起" + feature + "侧边栏" },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("×", color = EditPalette.Ink, fontSize = 24.sp)
                    }
                }
                HorizontalDivider(color = Color(0xFFE9E9E8))
                items.forEach { item ->
                    val active = selectedId == item.id
                    Row(
                        Modifier.fillMaxWidth()
                            .background(
                                if (active) EditPalette.Mint else Color.Transparent,
                                RoundedCornerShape(13.dp),
                            )
                            .clickable(role = Role.Button) {
                                onSelect(item.id)
                                motion.close()
                            }
                            .padding(horizontal = 13.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Text(item.glyph, fontSize = 21.sp, color = EditPalette.Ink)
                        Column(
                            Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                item.title, fontSize = 15.sp, color = EditPalette.Ink,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                            )
                            Text(
                                item.description, fontSize = 11.sp,
                                color = EditPalette.Subtext,
                                maxLines = 2, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (active) Text("✓", fontSize = 15.sp, color = EditPalette.Forest)
                    }
                }
            }
        }
    }
}
