package com.emptor.app.ui.navigation

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.StrokeJoin
import kotlin.math.roundToInt

enum class MainTab(val label: String) {
    CHAT("聊天"),
    DECISIONS("商品会话管理"),
    SESSION("设置"),
}

fun dockTabForPosition(position: Float): MainTab =
    MainTab.entries[position.roundToInt().coerceIn(0, MainTab.entries.lastIndex)]

/** The visible glyphs float independently. Each tab retains a full-height touch target. */
@Composable
fun BottomDock(selected: MainTab, onSelect: (MainTab) -> Unit, modifier: Modifier = Modifier) {
    var dragging by remember { mutableStateOf(false) }
    var position by remember { mutableFloatStateOf(0f) }
    val current by rememberUpdatedState(selected)
    val choose by rememberUpdatedState(onSelect)
    val preview = if (dragging) dockTabForPosition(position) else selected
    BoxWithConstraints(
        modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 32.dp, vertical = 3.dp)
    ) {
        val step = with(LocalDensity.current) { maxWidth.toPx() / MainTab.entries.size }
        Row(Modifier.fillMaxWidth().height(56.dp).selectableGroup().pointerInput(step) {
            detectHorizontalDragGestures(
                onDragStart = { start ->
                    position = (start.x / step).toInt().coerceIn(MainTab.entries.indices).toFloat()
                    dragging = true
                },
                onHorizontalDrag = { change, delta ->
                    change.consume()
                    position = (position + delta / step).coerceIn(0f, MainTab.entries.lastIndex.toFloat())
                },
                onDragEnd = {
                    dragging = false
                    val target = dockTabForPosition(position)
                    if (target != current) choose(target)
                },
                onDragCancel = { dragging = false }
            )
        }) {
            MainTab.entries.forEach { tab ->
                val active = tab == preview
                val source = remember { MutableInteractionSource() }
                val pressed by source.collectIsPressedAsState()
                val tint by animateColorAsState(
                    if (active) Color(0xFF191919) else Color(0xFF777779), tween(150), label = "dock tint"
                )
                val lift by animateFloatAsState(
                    if (pressed) -1f else if (active) 1f else 0f,
                    spring(dampingRatio = .72f, stiffness = 560f), label = "dock lift"
                )
                Box(
                    Modifier.weight(1f).fillMaxHeight().semantics { contentDescription = tab.label }
                        .selectable(active, source, null, true, Role.Tab) { onSelect(tab) },
                    contentAlignment = Alignment.Center
                ) {
                    DockGlyph(tab, tint, active, Modifier.graphicsLayer {
                        translationY = -2.dp.toPx() * lift
                        scaleX = 1f + .08f * lift
                        scaleY = scaleX
                    })
                }
            }
        }
    }
}

@Composable
private fun DockGlyph(tab: MainTab, tint: Color, active: Boolean, modifier: Modifier) {
    Canvas(modifier.size(27.dp)) {
        val s = size.minDimension
        val stroke = Stroke(1.75.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        val style = if (active) Fill else stroke
        when (tab) {
            MainTab.CHAT -> {
                fun bubble(x: Float, y: Float, r: Float, side: Float) = Path().apply {
                    moveTo(x + side*r, y + r*.91f)
                    lineTo(x + side*r*.74f, y + r*.57f)
                    cubicTo(x + side*r*1.38f, y - r*.29f, x + side*r*.59f, y - r, x, y - r)
                    cubicTo(x - side*r*.61f, y - r, x - side*r, y - r*.55f, x - side*r, y)
                    cubicTo(x - side*r, y + r*.62f, x - side*r*.43f, y + r*1.09f, x + side*r*.28f, y + r*.91f)
                    close()
                }
                drawPath(bubble(.41f*s,.425f*s,.34f*s,-1f),tint,style=style)
                drawCircle(Color.White,.315f*s,Offset(.69f*s,.67f*s))
                drawPath(bubble(.69f*s,.67f*s,.245f*s,1f),tint,style=style)
            }
            MainTab.DECISIONS -> {
                for (i in 0..1) {
                    val inset = (.29f - i*.095f)*s
                    val y = (.10f + i*.15f)*s
                    drawLine(tint,Offset(inset,y),Offset(s-inset,y),stroke.width,StrokeCap.Round)
                }
                val tray = Path().apply {
                    moveTo(.20f*s,.40f*s)
                    lineTo(.80f*s,.40f*s)
                    quadraticBezierTo(.94f*s,.40f*s,.90f*s,.54f*s)
                    lineTo(.84f*s,.82f*s)
                    quadraticBezierTo(.82f*s,.92f*s,.72f*s,.92f*s)
                    lineTo(.28f*s,.92f*s)
                    quadraticBezierTo(.18f*s,.92f*s,.16f*s,.82f*s)
                    lineTo(.10f*s,.54f*s)
                    quadraticBezierTo(.06f*s,.40f*s,.20f*s,.40f*s)
                    close()
                }
                drawPath(tray,tint,style=style)
            }
            MainTab.SESSION -> {
                val gear = Path()
                repeat(32) { i ->
                    val a = (i-.5)*Math.PI/16
                    val r = s * if (i%4 < 2) .455f else .365f
                    val x = center.x+r*kotlin.math.cos(a).toFloat()
                    val y = center.y+r*kotlin.math.sin(a).toFloat()
                    if (i==0) gear.moveTo(x,y) else gear.lineTo(x,y)
                }
                gear.close()
                drawPath(gear,tint,style=style)
                drawCircle(if (active) Color.White else tint,.158f*s,style=style)
            }
        }
    }
}
