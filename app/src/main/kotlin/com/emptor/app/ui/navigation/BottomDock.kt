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
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    val tabWidth = 74.dp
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
                    elevation = if (Mono.night) 18.dp else 12.dp,
                    shape = CircleShape,
                    ambientColor = androidx.compose.ui.graphics.Color.Black.copy(if (Mono.night) 0.50f else 0.045f),
                    spotColor = androidx.compose.ui.graphics.Color.Black.copy(if (Mono.night) 0.65f else 0.075f),
                )
                .clip(CircleShape)
                .background(Mono.White)
                .border(
                    width = 0.8.dp,
                    color = if (Mono.night) androidx.compose.ui.graphics.Color.White.copy(alpha = 0.12f)
                    else androidx.compose.ui.graphics.Color(0xFFE7E8E7),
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
            // 弹性滑动瓷釉浅雾指示胶囊
            Box(
                Modifier
                    .offset(x = indicatorOffset)
                    .width(tabWidth)
                    .height(48.dp)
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
                        targetValue = if (active) Mono.Pine else Mono.Muted,
                        animationSpec = tween(220),
                        label = "dock tint",
                    )
                    val scale by animateFloatAsState(
                        targetValue = when {
                            pressed -> 0.90f
                            active -> 1.04f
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
                    val shortTitle = when (tab) {
                        MainTab.CHAT -> "聊天"
                        MainTab.DECISIONS -> "材料"
                        MainTab.SESSION -> "我的"
                    }
                    Column(
                        Modifier
                            .width(tabWidth)
                            .height(48.dp)
                            .clip(CircleShape)
                            .semantics { contentDescription = tab.label }
                            .selectable(active, source, null, true, Role.Tab) { onSelect(tab) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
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
                        Text(
                            shortTitle,
                            fontSize = 10.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                            color = tint,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}
