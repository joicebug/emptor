package com.emptor.app.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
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
    startedOpen: Boolean = false,
): Boolean {
    if (abs(velocityX) > velocityThresholdPx) return velocityX > 0f
    val threshold = if (startedOpen) .66f else .38f
    return (offsetPx + widthPx) / widthPx >= threshold
}

internal fun canStartDrawerSwipe(
    visible: Boolean,
    startX: Float,
    collapsedWidthPx: Float,
    drawerWidthPx: Float,
): Boolean = startX >= 0f && startX <= if (visible) drawerWidthPx else collapsedWidthPx

internal enum class DrawerGestureIntent { WAIT, ACCEPT, REJECT }

/** Resolve intent once, before competing scrollables consume horizontal movement. */
internal fun drawerGestureIntent(dx: Float, dy: Float, slop: Float, visible: Boolean): DrawerGestureIntent {
    if (abs(dy) >= slop && abs(dy) >= abs(dx)) return DrawerGestureIntent.REJECT
    if (abs(dx) < slop || abs(dx) < abs(dy) * 1.25f) return DrawerGestureIntent.WAIT
    return if (visible || dx > 0f) DrawerGestureIntent.ACCEPT else DrawerGestureIntent.REJECT
}

/** Drag updates only layer properties; an animation starts once on finger release. */
internal class FeatureDrawerMotion(
    private val drawerWidthPx: Float,
    private val scope: CoroutineScope,
) {
    var offsetPx by mutableFloatStateOf(-drawerWidthPx)
        private set
    var visible by mutableStateOf(false)
        private set
    private var settleJob: Job? = null
    private var dragStartedOpen = false
    val progress: Float get() = ((offsetPx + drawerWidthPx) / drawerWidthPx).coerceIn(0f, 1f)

    fun startDrag() {
        settleJob?.cancel()
        settleJob = null
        dragStartedOpen = progress >= .5f
        visible = true
    }

    fun dragBy(deltaX: Float) {
        offsetPx = (offsetPx + deltaX).coerceIn(-drawerWidthPx, 0f)
    }

    fun endDrag(velocityX: Float, velocityThresholdPx: Float) {
        settle(shouldOpenDrawer(offsetPx, drawerWidthPx, velocityX, velocityThresholdPx, dragStartedOpen))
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
                    stiffness = 900f,
                ),
            ) { offsetPx = value }
            offsetPx = target
            if (!toOpen) visible = false
        }
    }
}

/**
 * The menu belongs to the app shell, not to an individual scrollable page.
 * The whole screen (including the Dock) becomes the foreground card.
 */
val LocalOpenFeatureDrawer = androidx.compose.runtime.staticCompositionLocalOf<() -> Unit> { {} }
internal val LocalFeatureDrawerVisible = androidx.compose.runtime.staticCompositionLocalOf { false }

internal data class DrawerDepth(val translation: Float, val scale: Float, val rotation: Float)
internal fun drawerDepth(progress: Float): DrawerDepth {
    val p = progress.coerceIn(0f, 1f)
    return DrawerDepth(.82f * p, 1f - .17f * p, -9f * p)
}

@Composable
fun FullScreenFeatureDrawer(
    feature: String,
    items: List<FeatureNavItem>,
    selectedId: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    panel: (@Composable (close: () -> Unit) -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxSize().clip(RoundedCornerShape(0.dp)).background(if (panel != null) Color.White else EditPalette.Cream)) {
        val widthPx = with(LocalDensity.current) { maxWidth.toPx() }.coerceAtLeast(1f)
        val density = LocalDensity.current
        val swipeEdgePx = with(density) { 76.dp.toPx() }
        val velocityThresholdPx = with(density) { 650.dp.toPx() }
        val scope = rememberCoroutineScope()
        val motion = remember(widthPx, scope) { FeatureDrawerMotion(widthPx, scope) }
        val cardShape = remember { RoundedCornerShape(if(panel==null) 22.dp else 42.dp) }
        BackHandler(enabled = motion.visible) { motion.close() }

        Box(Modifier.fillMaxSize().pointerInput(motion, swipeEdgePx, velocityThresholdPx) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                val wasVisible = motion.visible
                if (!canStartDrawerSwipe(wasVisible, down.position.x, swipeEdgePx, widthPx))
                    return@awaitEachGesture
                val tracker = VelocityTracker().apply { addPosition(down.uptimeMillis, down.position) }
                val slop = viewConfiguration.touchSlop * .65f
                var lastX = down.position.x
                var accepted = false
                var released = false
                try {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (event.changes.count { it.pressed } > 1) break
                        tracker.addPosition(change.uptimeMillis, change.position)
                        if (!change.pressed) {
                            if (accepted) motion.dragBy(change.position.x - lastX)
                            released = true
                            if (accepted) change.consume()
                            break
                        }
                        if (!accepted) {
                            if (change.isConsumed) break
                            val total = change.position - down.position
                            when (drawerGestureIntent(total.x, total.y, slop, wasVisible)) {
                                DrawerGestureIntent.WAIT -> continue
                                DrawerGestureIntent.REJECT -> break
                                DrawerGestureIntent.ACCEPT -> {
                                    motion.startDrag()
                                    accepted = true
                                    motion.dragBy(total.x)
                                }
                            }
                        } else {
                            motion.dragBy(change.position.x - lastX)
                        }
                        lastX = change.position.x
                        change.consume()
                    }
                } finally {
                    if (accepted) {
                        if (released) motion.endDrag(tracker.calculateVelocity().x, velocityThresholdPx)
                        else if (wasVisible) motion.open() else motion.close()
                    }
                }
            }
        }) {
            if (motion.visible) {
                // Full-screen backing surface, not a narrow modal panel.
                if(panel!=null) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(.87f).background(Color.White).graphicsLayer {
                        translationX = -widthPx*.12f*(1f-motion.progress)
                        alpha = motion.progress
                    }) { panel(motion::close) }
                } else Box(Modifier.fillMaxSize().background(EditPalette.Cream)) {
                    Column(
                        Modifier.fillMaxHeight().fillMaxWidth(.78f)
                            .statusBarsPadding().navigationBarsPadding()
                            .graphicsLayer {
                                val progress = motion.progress
                                alpha = progress
                                translationX = -widthPx * .10f * (1f - progress)
                            }
                            .verticalScroll(rememberScrollState())
                            .padding(start = 22.dp, end = 18.dp, top = 20.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically) {
                            Text("交易有据", fontSize = 27.sp, fontWeight = FontWeight.Bold, color = EditPalette.Ink)
                            GlassMenuButton("关闭侧边栏", close = true, onClick = motion::close)
                        }
                        HorizontalDivider(Modifier.padding(vertical = 10.dp), color = EditPalette.Outline)
                        Text(feature, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = EditPalette.Ink)
                        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            items.forEach { item ->
                                val active = selectedId == item.id
                                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                                    .background(if (active) EditPalette.Mint else Color.Transparent)
                                    .selectable(selected = active, role = Role.Tab) {
                                        onSelect(item.id); motion.close()
                                    }.heightIn(min = 66.dp).padding(horizontal = 12.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Text(item.glyph, fontSize = 21.sp, color = EditPalette.Forest)
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(item.title, fontSize = 16.sp, color = EditPalette.Ink,
                                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium)
                                        Text(item.description, fontSize = 13.sp, color = EditPalette.Subtext,
                                            lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    }
                                    if (active) Text("✓", fontSize = 16.sp, color = EditPalette.Forest)
                                }
                            }
                        }
                    }
                }
            }
            // Paint the shadow on the backing plane. Its contour follows the moving
            // sheet, including the exposed corners, without an elevated rectangular layer.
            if (panel != null && motion.visible) {
                Box(Modifier.fillMaxSize().drawBehind {
                    val p = motion.progress
                    val x = size.width * .87f * p
                    val y = size.height * .0125f * p
                    for (n in 1..12) {
                        val spread = n.dp.toPx()
                        val r = 42.dp.toPx() + spread
                        drawRoundRect(
                            Color.Black.copy(alpha = .014f * p * (13-n)/12f),
                            Offset(x-spread,y-spread),
                            Size(size.width+spread*2,size.height-2*y+spread*2),
                            CornerRadius(r,r)
                        )
                    }
                })
            }
            Box(Modifier.fillMaxSize().graphicsLayer {
                val progress = motion.progress
                val depth = if(panel==null) drawerDepth(progress) else DrawerDepth(.87f*progress,1f-.025f*progress,0f)
                translationX = widthPx * depth.translation
                scaleX = depth.scale
                scaleY = depth.scale
                rotationY = depth.rotation
                cameraDistance = widthPx * 2.5f
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, .5f)
                shape = cardShape
                clip = progress > 0f
                shadowElevation = if (panel != null) 0f else with(density) { (8f * progress).dp.toPx() }
            }.background(Color.White)) {
                Box(Modifier.fillMaxSize().then(if (motion.visible) Modifier.clearAndSetSemantics {} else Modifier)) {
                    androidx.compose.runtime.CompositionLocalProvider(
                        LocalOpenFeatureDrawer provides motion::open,
                        LocalFeatureDrawerVisible provides motion.visible,
                    ) {
                        content()
                    }
                }
                if (motion.visible) {
                    Box(Modifier.fillMaxSize().clickable(role = Role.Button) { motion.close() }
                        .semantics { contentDescription = "返回当前页面" })
                }
            }
        }
    }
}

/** The inline feature navigation remains, but opens the app-level full-screen menu. */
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
    val open = LocalOpenFeatureDrawer.current
    Column(modifier.fillMaxSize()) {
        if (showSections) Row(
            Modifier.fillMaxWidth().padding(start = 15.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            GlassMenuButton("展开" + feature + "侧边栏", onClick = open)
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()).selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                items.forEach { item ->
                    val active = selectedId == item.id
                    Box(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp))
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
}

/** A compact translucent glass face, with a full-size accessible touch target. */
@Composable
private fun GlassMenuButton(description: String, close: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(11.dp)
    Box(
        Modifier.size(48.dp).clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(32.dp)
                .shadow(2.dp, shape, clip = false)
                .clip(shape)
                .background(Brush.linearGradient(listOf(
                    Color.White.copy(alpha = .78f),
                    Color(0xFFE5ECE8).copy(alpha = .24f),
                    Color.White.copy(alpha = .48f),
                )))
                .border(1.dp, Brush.linearGradient(listOf(
                    Color.White.copy(alpha = .95f),
                    Color(0xFFB7C8C0).copy(alpha = .44f),
                    Color.White.copy(alpha = .82f),
                )), shape),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(15.dp)) {
                val ink = EditPalette.Forest
                val stroke = 1.5.dp.toPx()
                if (close) {
                    drawLine(ink, Offset(size.width * .22f, size.height * .22f),
                        Offset(size.width * .78f, size.height * .78f), stroke, StrokeCap.Round)
                    drawLine(ink, Offset(size.width * .78f, size.height * .22f),
                        Offset(size.width * .22f, size.height * .78f), stroke, StrokeCap.Round)
                } else {
                    for (y in listOf(.28f, .5f, .72f)) {
                        drawLine(ink, Offset(size.width * .12f, size.height * y),
                            Offset(size.width * .88f, size.height * y), stroke, StrokeCap.Round)
                    }
                }
            }
        }
    }
}
