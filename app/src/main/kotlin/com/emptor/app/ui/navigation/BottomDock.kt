package com.emptor.app.ui.navigation

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.emptor.app.ui.theme.Mono
import kotlin.math.roundToInt

enum class MainTab(val label: String) {
    DECISIONS("决策"),
    MATERIALS("材料"),
    SESSION("会话"),
}

fun dockTabForPosition(position: Float): MainTab =
    MainTab.entries[position.roundToInt().coerceIn(0, MainTab.entries.lastIndex)]

/**
 * Glass 2.0: a compact, solid-black rail carrying one optically layered clear lens.
 *
 * A black, featureless rail cannot produce meaningful background-image refraction;
 * instead we use a low-opacity transparent core, a directional Fresnel rim,
 * localized specular highlights, and subtle magnification of the glyph under
 * the lens. This is an original Compose approximation, not Apple's native material.
 *
 * Drawing has no blur, RenderEffect, bitmap capture, or continuously running loops.
 * The moving light is redrawn only while dragging, with transitions on tab changes.
 */
@Composable
fun BottomDock(selected: MainTab, onSelect: (MainTab) -> Unit) {
    var dragging by remember { mutableStateOf(false) }
    var dragPosition by remember { mutableFloatStateOf(selected.ordinal.toFloat()) }
    var fingerLight by remember { mutableFloatStateOf(.28f) }
    var dragDirection by remember { mutableFloatStateOf(0f) }
    val interactions = MainTab.entries.map { tab ->
        remember(tab) { MutableInteractionSource() }
    }
    // Read every pressed-state source on every composition; avoid short-circuiting
    // composable state collectors when one tab is being pressed.
    val pressedStates = interactions.map { source -> source.collectIsPressedAsState().value }
    val tabPressed = pressedStates.any { it }

    val lensPosition by animateFloatAsState(
        targetValue = if (dragging) dragPosition else selected.ordinal.toFloat(),
        animationSpec = if (dragging) snap() else spring(
            dampingRatio = .76f,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "lens-position",
    )
    val lensElasticity by animateFloatAsState(
        // Simple taps also compress the lens; drags stretch it farther.
        targetValue = if (dragging) 1f else if (tabPressed) .55f else 0f,
        animationSpec = spring(dampingRatio = .67f, stiffness = Spring.StiffnessMedium),
        label = "lens-elasticity",
    )
    val highlightX by animateFloatAsState(
        targetValue = if (dragging) fingerLight else .27f,
        animationSpec = if (dragging) snap() else tween(260),
        label = "lens-specular-position",
    )
    val edgeDirection by animateFloatAsState(
        targetValue = if (dragging) dragDirection else 0f,
        animationSpec = spring(dampingRatio = .73f, stiffness = Spring.StiffnessMedium),
        label = "lens-edge-direction",
    )
    val visibleTab = if (dragging) dockTabForPosition(dragPosition) else selected

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 18.dp, end = 18.dp, top = 3.dp, bottom = 4.dp),
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth().height(56.dp),
            shape = RoundedCornerShape(30.dp),
            color = Mono.PineDeep,
            border = BorderStroke(1.dp, Mono.PineDeep),
            shadowElevation = 5.dp,
            tonalElevation = 0.dp,
        ) {
            BoxWithConstraints(Modifier.fillMaxSize().padding(4.dp)) {
                val itemWidth = maxWidth / MainTab.entries.size
                val itemWidthPx = with(LocalDensity.current) { itemWidth.toPx() }

                // Small visual capsule nested inside the 48dp touch rail.
                Box(
                    modifier = Modifier
                        .width(itemWidth)
                        .fillMaxHeight()
                        .graphicsLayer {
                            translationX = lensPosition * itemWidthPx
                            scaleX = 1f + lensElasticity * .085f
                            scaleY = 1f - lensElasticity * .035f
                            rotationZ = edgeDirection * .38f
                            shape = RoundedCornerShape(percent = 50)
                            clip = true
                        }
                        .drawWithCache {
                            val rx = size.height / 2f
                            val outer = CornerRadius(rx, rx)
                            val dp = density
                            val inside = 2.2f * dp
                            val insetRadius = CornerRadius(
                                (size.height - inside * 2f) / 2f,
                                (size.height - inside * 2f) / 2f,
                            )

                            // Low-opacity core: unlike a flat gray pill, the dark rail
                            // remains visible through the middle of the clear lens.
                            val core = Brush.verticalGradient(
                                listOf(
                                    Color.White.copy(alpha = .16f),
                                    Color.White.copy(alpha = .045f),
                                    Color.White.copy(alpha = .065f),
                                    Color.White.copy(alpha = .15f),
                                ),
                            )
                            val fresnelRim = Brush.linearGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = .89f),
                                    Color.White.copy(alpha = .43f),
                                    Color.White.copy(alpha = .11f),
                                    Color.White.copy(alpha = .50f),
                                ),
                                start = Offset(0f, 0f),
                                end = Offset(size.width, size.height * 1.32f),
                            )
                            val innerRim = Brush.verticalGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = .35f),
                                    Color.White.copy(alpha = .055f),
                                    Color.White.copy(alpha = .10f),
                                    Color.White.copy(alpha = .27f),
                                ),
                            )

                            onDrawBehind {
                                drawRoundRect(brush = core, cornerRadius = outer)

                                // A narrow shade within the bottom contour gives thickness,
                                // while the top contour has a stronger Fresnel reflection.
                                drawRoundRect(
                                    brush = fresnelRim,
                                    cornerRadius = outer,
                                    style = Stroke(width = 1.3f * dp),
                                )
                                drawRoundRect(
                                    brush = innerRim,
                                    topLeft = Offset(inside, inside),
                                    size = Size(
                                        size.width - 2f * inside,
                                        size.height - 2f * inside,
                                    ),
                                    cornerRadius = insetRadius,
                                    style = Stroke(width = .85f * dp),
                                )

                                // Moving local specular spot; constrained to clipped glass.
                                val lightCenter = Offset(
                                    size.width * highlightX,
                                    size.height * (.04f - edgeDirection * .035f),
                                )
                                drawCircle(
                                    brush = Brush.radialGradient(
                                        colors = listOf(
                                            Color.White.copy(alpha = .38f),
                                            Color.White.copy(alpha = .11f),
                                            Color.Transparent,
                                        ),
                                        center = lightCenter,
                                        radius = size.width * .53f,
                                    ),
                                    center = lightCenter,
                                    radius = size.width * .53f,
                                )

                                // Curved, asymmetric glass reflections; light shifts to the
                                // leading edge as the finger drags left/right.
                                val dx = edgeDirection * size.width * .045f
                                val topGlint = Path().apply {
                                    moveTo(size.width * .14f + dx, size.height * .25f)
                                    cubicTo(
                                        size.width * .26f + dx, size.height * .075f,
                                        size.width * .56f + dx, size.height * .075f,
                                        size.width * .68f + dx, size.height * .14f,
                                    )
                                }
                                drawPath(
                                    path = topGlint,
                                    brush = Brush.horizontalGradient(
                                        colors = listOf(
                                            Color.White.copy(alpha = .12f),
                                            Color.White.copy(alpha = .82f),
                                            Color.White.copy(alpha = .02f),
                                        ),
                                    ),
                                    style = Stroke(width = 1.65f * dp, cap = StrokeCap.Round),
                                )

                                val bottomGlint = Path().apply {
                                    moveTo(size.width * .65f - dx, size.height * .89f)
                                    cubicTo(
                                        size.width * .78f - dx, size.height * .95f,
                                        size.width * .88f - dx, size.height * .79f,
                                        size.width * .90f - dx, size.height * .66f,
                                    )
                                }
                                drawPath(
                                    path = bottomGlint,
                                    color = Color.White.copy(alpha = .31f),
                                    style = Stroke(width = 1.1f * dp, cap = StrokeCap.Round),
                                )
                            }
                        },
                )

                // The pointer detector is over the whole dock. Individual tabs remain
                // native selectable controls for taps, semantics and accessibility.
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .selectableGroup()
                        .pointerInput(itemWidthPx) {
                            detectHorizontalDragGestures(
                                onDragStart = { start ->
                                    dragPosition = lensPosition
                                    fingerLight = ((start.x - lensPosition * itemWidthPx) /
                                        itemWidthPx).coerceIn(.13f, .87f)
                                    dragDirection = 0f
                                    dragging = true
                                },
                                onHorizontalDrag = { change, delta ->
                                    dragPosition = (dragPosition + delta / itemWidthPx)
                                        .coerceIn(0f, MainTab.entries.lastIndex.toFloat())
                                    fingerLight = ((change.position.x -
                                        dragPosition * itemWidthPx) / itemWidthPx)
                                        .coerceIn(.13f, .87f)
                                    dragDirection = when {
                                        delta > .05f -> 1f
                                        delta < -.05f -> -1f
                                        else -> 0f
                                    }
                                    change.consume()
                                },
                                onDragEnd = {
                                    onSelect(dockTabForPosition(dragPosition))
                                    dragging = false
                                },
                                onDragCancel = { dragging = false },
                            )
                        },
                ) {
                    MainTab.entries.forEach { tab ->
                        val active = visibleTab == tab
                        val interaction = interactions[tab.ordinal]
                        val tint by animateColorAsState(
                            targetValue = if (active) Color.White else Mono.Mint.copy(alpha = .62f),
                            animationSpec = tween(durationMillis = 135),
                            label = "glass-${tab.name}-tint",
                        )
                        val opticalMagnification by animateFloatAsState(
                            targetValue = if (active) 1.055f else 1f,
                            animationSpec = spring(
                                dampingRatio = .8f,
                                stiffness = Spring.StiffnessMedium,
                            ),
                            label = "glass-${tab.name}-lensing",
                        )
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .selectable(
                                    selected = active,
                                    interactionSource = interaction,
                                    indication = null,
                                    role = Role.Tab,
                                    onClick = { if (tab != selected) onSelect(tab) },
                                )
                                .graphicsLayer {
                                    scaleX = opticalMagnification
                                    scaleY = opticalMagnification
                                },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            DockGlyph(tab, tint)
                            Text(
                                tab.label,
                                modifier = Modifier.padding(start = 7.dp),
                                color = tint,
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DockGlyph(tab: MainTab, tint: Color) {
    Canvas(Modifier.size(19.dp)) {
        val s = size.minDimension
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
            drawLine(
                color = tint,
                start = Offset(s * x1, s * y1),
                end = Offset(s * x2, s * y2),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round,
            )
        when (tab) {
            MainTab.DECISIONS -> {
                val path = Path().apply {
                    moveTo(.15f * s, .44f * s)
                    lineTo(.5f * s, .15f * s)
                    lineTo(.85f * s, .44f * s)
                    lineTo(.85f * s, .88f * s)
                    lineTo(.15f * s, .88f * s)
                    close()
                }
                drawPath(path, tint, style = Stroke(2.dp.toPx()))
                line(.41f, .88f, .41f, .61f)
                line(.41f, .61f, .59f, .61f)
                line(.59f, .61f, .59f, .88f)
            }
            MainTab.MATERIALS -> {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(.16f * s, .16f * s),
                    size = Size(.68f * s, .68f * s),
                    cornerRadius = CornerRadius(.15f * s),
                    style = Stroke(2.dp.toPx()),
                )
                line(.50f, .33f, .50f, .67f)
                line(.33f, .50f, .67f, .50f)
            }
            MainTab.SESSION -> {
                drawCircle(
                    color = tint,
                    radius = s * .17f,
                    center = Offset(s * .5f, s * .32f),
                    style = Stroke(2.dp.toPx()),
                )
                val path = Path().apply {
                    moveTo(.22f * s, .83f * s)
                    cubicTo(.22f * s, .55f * s, .78f * s, .55f * s, .78f * s, .83f * s)
                }
                drawPath(path, tint, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
            }
        }
    }
}
