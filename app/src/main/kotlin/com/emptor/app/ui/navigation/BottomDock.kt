package com.emptor.app.ui.navigation

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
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

private val DockHeight = 58.dp
private val DockCorner = 29.dp
private val GlassBlur = 16.dp

/**
 * Apple Liquid Glass 风格的常驻 Dock（A 端自研 Compose 近似）。
 *
 * 材质分三层（自下而上）：
 * 1. **真实背景模糊**：内容树把 Dock 身后那一屏真实像素录进 [GraphicsLayer]，
 *    这里把该切片平移对齐后挂高斯模糊（[liquidGlassPane]）——页面滚动、切页时
 *    透过玻璃看到的画面会跟着真实变化，不是静态贴图；
 * 2. **磨砂罩色与玻璃边缘**：一层暖白半透明罩色保证图标可读，再加外描边、
 *    顶部扫光、内圈厚度，做出玻璃片的立体感；
 * 3. **图标文字与镜片**：选中项背后是会跟随手指的松绿镜片。
 *    图标必须画在玻璃片**外面**，否则会被 RenderEffect 一起模糊。
 *
 * 低版本（API < 31 无 RenderEffect）自动退化为纯罩色，不崩、不丢交互。
 */
@Composable
fun BottomDock(
    selected: MainTab,
    onSelect: (MainTab) -> Unit,
    backdrop: GraphicsLayer? = null,
    backdropOriginInRoot: Offset = Offset.Zero,
    modifier: Modifier = Modifier,
) {
    var dragging by remember { mutableStateOf(false) }
    var dragPosition by remember { mutableFloatStateOf(selected.ordinal.toFloat()) }
    var fingerLight by remember { mutableFloatStateOf(.28f) }
    var dragDirection by remember { mutableFloatStateOf(0f) }
    var paneOriginInRoot by remember { mutableStateOf(Offset.Zero) }
    val interactions = MainTab.entries.map { tab ->
        remember(tab) { MutableInteractionSource() }
    }
    // 每个按下状态都要读到；避免某个 tab 按下时短路其它收集。
    val pressedStates = interactions.map { source -> source.collectIsPressedAsState().value }
    val tabPressed = pressedStates.any { it }
    val density = LocalDensity.current

    val lensPosition by animateFloatAsState(
        targetValue = if (dragging) dragPosition else selected.ordinal.toFloat(),
        animationSpec = if (dragging) snap() else spring(
            dampingRatio = .76f,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "lens-position",
    )
    val lensElasticity by animateFloatAsState(
        // 轻点也会压一下镜片；拖动拉伸更明显。
        targetValue = if (dragging) 1f else if (tabPressed) .55f else 0f,
        animationSpec = spring(dampingRatio = .67f, stiffness = Spring.StiffnessMedium),
        label = "lens-elasticity",
    )
    val lensSquish by animateFloatAsState(
        // 拖动方向拉长、垂直方向压扁——iOS 水滴镜片被手指拖着走的形变。
        targetValue = if (dragging) 1f else 0f,
        animationSpec = spring(dampingRatio = .58f, stiffness = Spring.StiffnessMediumLow),
        label = "lens-squish",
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
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 18.dp, end = 18.dp, top = 3.dp, bottom = 4.dp),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(DockHeight)
                .onGloballyPositioned { paneOriginInRoot = it.positionInRoot() },
        ) {
            val itemWidth = maxWidth / MainTab.entries.size
            val itemWidthPx = with(density) { itemWidth.toPx() }

            // ⓪ 投影：玻璃浮在内容之上，没有投影就会和浅色页面糊成一片，
            // 看不出是「一块悬着的玻璃」。画在玻璃片下面，被玻璃盖住内部只露外圈。
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .shadow(
                        elevation = 14.dp,
                        shape = RoundedCornerShape(DockCorner),
                        clip = false,
                        ambientColor = Mono.PineDeep,
                        spotColor = Mono.Black.copy(alpha = .30f),
                    ),
            )

            // ① 真·背景模糊片：录进的背景切片 → 高斯模糊。
            if (backdrop != null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .liquidGlassPane(
                            backdrop = backdrop,
                            backdropOriginInRoot = backdropOriginInRoot,
                            paneOriginInRoot = paneOriginInRoot,
                            blurRadiusPx = with(density) { GlassBlur.toPx() },
                            shape = RoundedCornerShape(DockCorner),
                        ),
                )
            } else {
                // 没有背景层时（预览/异常/低版本）退化为纯罩色，保证可读。
                Box(Modifier.fillMaxSize())
            }

            // ② 磨砂罩色 + 玻璃边缘：糊过的画面偏亮，仍需一层暖白把文字压稳。
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithCache {
                        val radius = CornerRadius(DockCorner.toPx(), DockCorner.toPx())
                        val dp = this.density
                        val inner = 1.4f * dp
                        val innerRadius = CornerRadius(
                            DockCorner.toPx() - inner,
                            DockCorner.toPx() - inner,
                        )
                        // 磨砂罩色：暖白为主 + 一丝松绿，让玻璃在浅色纸面上仍有「材质感」。
                        // 压太重会看不见背后内容（变成白板），压太轻则整条 Dock 消失在纸面里（踩过）。
                        val frost = Brush.verticalGradient(
                            colors = listOf(
                                Mono.White.copy(alpha = .34f).compositeOver(Mono.Mint.copy(alpha = .10f)),
                                Mono.White.copy(alpha = .48f).compositeOver(Mono.Mint.copy(alpha = .06f)),
                            ),
                        )
                        // 顶部扫光：玻璃上沿的一层薄亮。
                        val topSheen = Brush.verticalGradient(
                            colors = listOf(
                                Color.White.copy(alpha = .34f),
                                Color.White.copy(alpha = .06f),
                                Color.Transparent,
                            ),
                            endY = size.height * .58f,
                        )
                        // 内圈高光：左上来光、右下留暗，形成厚度。
                        val innerRim = Brush.linearGradient(
                            colors = listOf(
                                Color.White.copy(alpha = .85f),
                                Color.White.copy(alpha = .20f),
                                Color.White.copy(alpha = .10f),
                                Color.White.copy(alpha = .55f),
                            ),
                            start = Offset(0f, 0f),
                            end = Offset(size.width, size.height * 1.25f),
                        )
                        // 外描边：玻璃与背景的界线，必须够细才像玻璃而不是描边框。
                        val outerRim = Brush.linearGradient(
                            colors = listOf(
                                Mono.White.copy(alpha = .95f),
                                Mono.White.copy(alpha = .35f),
                                Mono.Black.copy(alpha = .06f),
                                Mono.White.copy(alpha = .70f),
                            ),
                            start = Offset(0f, 0f),
                            end = Offset(size.width, size.height * 1.3f),
                        )
                        val lensBaseW = size.width / MainTab.entries.size
                        // 镜片随拖动方向拉长、垂直方向压扁；不跟手就只是贴纸。
                        val lensWidth = lensBaseW * (1f + lensSquish * .09f)
                        val lensHeight = (size.height - 10f * dp) * (1f - lensSquish * .05f)
                        val lensRadius = CornerRadius(lensHeight / 2f, lensHeight / 2f)
                        // 镜片：选中项背后的松绿胶囊，跟随手指滑动；形变时围绕中心缩放。
                        val lensLeft = lensPosition * lensBaseW +
                            (lensBaseW - lensWidth) / 2f + 5f * dp

                        onDrawBehind {
                            drawRoundRect(brush = frost, cornerRadius = radius)
                            drawRoundRect(brush = topSheen, cornerRadius = radius)
                            drawRoundRect(
                                brush = outerRim,
                                cornerRadius = radius,
                                style = Stroke(width = 1.1f * dp),
                            )
                            drawRoundRect(
                                brush = innerRim,
                                topLeft = Offset(inner, inner),
                                size = Size(
                                    size.width - 2f * inner,
                                    size.height - 2f * inner,
                                ),
                                cornerRadius = innerRadius,
                                style = Stroke(width = .9f * dp),
                            )

                            // 水滴投影：镜片是浮在玻璃面上的另一层，独立投影画在罩色之上、
                            // 镜片之下，镜片才有「悬在玻璃上」的厚度。
                            drawRoundRect(
                                color = Mono.PineDeep.copy(alpha = .22f),
                                topLeft = Offset(lensLeft + 1.4f * dp, 8f * dp),
                                size = Size(lensWidth - 10f * dp, lensHeight + 2.6f * dp),
                                cornerRadius = lensRadius,
                            )
                            drawRoundRect(
                                brush = Brush.verticalGradient(
                                    colors = listOf(
                                        Mono.HeroTop.copy(alpha = .94f),
                                        Mono.PineDeep.copy(alpha = .94f),
                                    ),
                                ),
                                topLeft = Offset(lensLeft, 5f * dp),
                                size = Size(lensWidth - 10f * dp, lensHeight),
                                cornerRadius = lensRadius,
                            )
                            // 镜片自己的上沿高光与跟随手指的镜面点。
                            drawRoundRect(
                                brush = Brush.verticalGradient(
                                    colors = listOf(
                                        Color.White.copy(alpha = .30f),
                                        Color.Transparent,
                                    ),
                                    endY = lensHeight * .55f,
                                ),
                                topLeft = Offset(lensLeft, 5f * dp),
                                size = Size(lensWidth - 10f * dp, lensHeight),
                                cornerRadius = lensRadius,
                            )
                            val specular = Offset(
                                lensLeft + (lensWidth - 10f * dp) * highlightX,
                                5f * dp + lensHeight * .26f,
                            )
                            drawCircle(
                                brush = Brush.radialGradient(
                                    colors = listOf(
                                        Color.White.copy(alpha = .32f),
                                        Color.Transparent,
                                    ),
                                    center = specular,
                                    radius = lensWidth * .30f,
                                ),
                                center = specular,
                                radius = lensWidth * .30f,
                            )
                            // 折射亮边：上缘受光亮边 + 下缘聚光亮线，水滴材质的标志
                            // （AGSL 真折射撤掉后，用绘制层近似边缘聚光）。
                            drawRoundRect(
                                brush = Brush.verticalGradient(
                                    colors = listOf(
                                        Color.White.copy(alpha = .55f),
                                        Color.Transparent,
                                        Color.White.copy(alpha = .26f),
                                    ),
                                ),
                                topLeft = Offset(lensLeft, 5f * dp),
                                size = Size(lensWidth - 10f * dp, lensHeight),
                                cornerRadius = lensRadius,
                                style = Stroke(width = 1.2f * dp),
                            )
                        }
                    },
            )

            // ③ 图标与文字：必须在玻璃片之外，才不会被一起模糊。
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    // 拖动交给这一层（tab 的父节点）：Compose 先给子节点派发事件，
                    // 所以轻点仍然进各 tab 的 selectable，横向拖动则被这里的
                    // detectHorizontalDragGestures 接住。若另起一个铺满 Dock 的兄弟层
                    // 做手势，它会成为最上层命中节点，把轻点整个吞掉（踩过）。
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
                    }
                    .selectableGroup()
                    .graphicsLayer {
                        scaleX = 1f + lensElasticity * .04f
                        scaleY = 1f - lensElasticity * .02f
                    },
            ) {
                MainTab.entries.forEach { tab ->
                    val active = visibleTab == tab
                    val interaction = interactions[tab.ordinal]
                    // 选中项落在松绿镜片上 → 白字；未选中 → 暖墨字。
                    val tint by animateColorAsState(
                        targetValue = if (active) Color.White else Mono.BlackSoft.copy(alpha = .62f),
                        animationSpec = tween(durationMillis = 135),
                        label = "glass-${tab.name}-tint",
                    )
                    val opticalMagnification by animateFloatAsState(
                        targetValue = if (active) 1.06f else 1f,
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
