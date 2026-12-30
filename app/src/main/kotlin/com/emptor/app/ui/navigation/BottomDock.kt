package com.emptor.app.ui.navigation

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.emptor.app.ui.components.LineIcon
import com.emptor.app.ui.components.Mark
import com.emptor.app.ui.theme.Mono
import kotlin.math.roundToInt

enum class MainTab(val label: String) {
    CHAT("聊天"),
    DECISIONS("材料分类"),
    SESSION("我的"),
}

fun dockTabForPosition(position: Float): MainTab =
    MainTab.entries[position.roundToInt().coerceIn(0, MainTab.entries.lastIndex)]

/** 孤岛式悬浮白玻璃 3 图标底栏：纯图标、雾松青弹性滑动指示胶囊，保留水平拖拽与无障碍语义。 */
@Composable
fun BottomDock(selected: MainTab, onSelect: (MainTab) -> Unit, modifier: Modifier = Modifier) {
    var dragging by remember { mutableStateOf(false) }
    var position by remember { mutableFloatStateOf(0f) }
    val current by rememberUpdatedState(selected)
    val choose by rememberUpdatedState(onSelect)
    val preview = if (dragging) dockTabForPosition(position) else selected
    val tabWidth = 64.dp
    val tabGap = 6.dp
    val stepPx = with(LocalDensity.current) { (tabWidth + tabGap).toPx() }
    val indicatorOffset by animateDpAsState(
        targetValue = (tabWidth + tabGap) * preview.ordinal,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 400f),
        label = "dock slide",
    )

    Box(
        modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(top = 6.dp, bottom = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .shadow(
                    elevation = if (Mono.night) 20.dp else 18.dp,
                    shape = CircleShape,
                    ambientColor = androidx.compose.ui.graphics.Color.Black.copy(if (Mono.night) 0.55f else 0.08f),
                    spotColor = androidx.compose.ui.graphics.Color.Black.copy(if (Mono.night) 0.70f else 0.13f),
                )
                .clip(CircleShape)
                .background(
                    androidx.compose.ui.graphics.Brush.verticalGradient(
                        if (Mono.night) listOf(
                            androidx.compose.ui.graphics.Color(0xFF1E2724).copy(alpha = 0.94f),
                            androidx.compose.ui.graphics.Color(0xFF151C19).copy(alpha = 0.92f),
                        ) else listOf(
                            androidx.compose.ui.graphics.Color.White.copy(alpha = 0.95f),
                            androidx.compose.ui.graphics.Color.White.copy(alpha = 0.88f),
                        ),
                    ),
                )
                .border(
                    width = 0.6.dp,
                    brush = androidx.compose.ui.graphics.Brush.verticalGradient(
                        if (Mono.night) listOf(
                            androidx.compose.ui.graphics.Color.White.copy(alpha = 0.14f),
                            androidx.compose.ui.graphics.Color.White.copy(alpha = 0.02f),
                        ) else listOf(
                            androidx.compose.ui.graphics.Color.White.copy(alpha = 0.98f),
                            androidx.compose.ui.graphics.Color(0xFF151917).copy(alpha = 0.05f),
                        ),
                    ),
                    shape = CircleShape,
                )
                .padding(6.dp)
                .pointerInput(stepPx) {
                    detectHorizontalDragGestures(
                        onDragStart = { start ->
                            position = (start.x / stepPx).toInt().coerceIn(MainTab.entries.indices).toFloat()
                            dragging = true
                        },
                        onHorizontalDrag = { change, delta ->
                            change.consume()
                            position = (position + delta / stepPx).coerceIn(0f, MainTab.entries.lastIndex.toFloat())
                        },
                        onDragEnd = {
                            dragging = false
                            val target = dockTabForPosition(position)
                            if (target != current) choose(target)
                        },
                        onDragCancel = { dragging = false },
                    )
                },
        ) {
            // 弹性滑动雾松青雾面指示胶囊（无硬边框）
            Box(
                Modifier
                    .offset(x = indicatorOffset)
                    .width(tabWidth)
                    .height(42.dp)
                    .clip(CircleShape)
                    .background(Mono.PineTint),
            )
            Row(
                Modifier.selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(tabGap),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MainTab.entries.forEach { tab ->
                    val active = tab == preview
                    val source = remember { MutableInteractionSource() }
                    val pressed by source.collectIsPressedAsState()
                    val tint by animateColorAsState(
                        targetValue = if (active) Mono.Pine else Mono.Hint,
                        animationSpec = tween(220),
                        label = "dock tint",
                    )
                    val scale by animateFloatAsState(
                        targetValue = when {
                            pressed -> 0.90f
                            active -> 1.07f
                            else -> 1f
                        },
                        animationSpec = spring(dampingRatio = 0.68f, stiffness = 500f),
                        label = "dock scale",
                    )
                    val lift by animateFloatAsState(
                        targetValue = if (active) -0.8f else 0f,
                        animationSpec = spring(dampingRatio = 0.72f, stiffness = 480f),
                        label = "dock lift",
                    )
                    val mark = when (tab) {
                        MainTab.CHAT -> if (active) Mark.ChatFill else Mark.Chat
                        MainTab.DECISIONS -> if (active) Mark.FolderFill else Mark.Folder
                        MainTab.SESSION -> if (active) Mark.UserFill else Mark.User
                    }
                    Box(
                        Modifier
                            .width(tabWidth)
                            .height(42.dp)
                            .clip(CircleShape)
                            .semantics { contentDescription = tab.label }
                            .selectable(active, source, null, true, Role.Tab) { onSelect(tab) },
                        contentAlignment = Alignment.Center,
                    ) {
                        LineIcon(
                            mark = mark,
                            color = tint,
                            iconSize = 18.dp,
                            modifier = Modifier.graphicsLayer {
                                translationY = lift.dp.toPx()
                                scaleX = scale
                                scaleY = scale
                            },
                        )
                    }
                }
            }
        }
    }
}
