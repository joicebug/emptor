package com.emptor.app.ui.navigation

import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.Channel
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.toIntSize

/**
 * Dock 的液态玻璃材质（Compose 自研近似，不引第三方库、不使用苹果素材）。
 *
 * 做法是**真·背景模糊**，不是画一层渐变假装：
 * 1. 内容树把 Dock 身后那一屏真实像素录进 [GraphicsLayer]（[captureBackdrop]）；
 * 2. Dock 把该切片重绘到自己的离屏图层，并挂上高斯模糊 [RenderEffect]；
 * 3. Dock 在该图层之上再画高光、内圈厚度与跟随手指的镜片（见 BottomDock）。
 *
 * 版本分层（minSdk 29，能力不足就退化，绝不崩）：
 * - API 31+：真实模糊，即完整效果；
 * - API < 31：没有 RenderEffect，调用方传 null，走不透明底。
 *
 * 为什么不用 AGSL `RuntimeShader` 做边缘折射（试过，已撤）：
 * `RenderEffect.createRuntimeShaderEffect(shader, "backdrop")` 的 `backdrop` 输入拿不到
 * 本节点里用 `drawLayer()` 画出来的嵌套图层 —— 实测该输入的 alpha 恒接近 0，玻璃因此
 * 采样到透明像素，整条 Dock 变成近黑的暗块（`mix(black, PineDeep, .42)` 正好等于实测值）。
 * 模糊路径不受影响，能正确读到背景切片，所以折射改为在绘制层用高光近似。
 */

/** Do not record or blur an unrelated viewport: Scaffold normally reserves the dock's space. */
internal fun backdropOverlaps(content: Rect, pane: Rect): Boolean =
    content.width > 0f && content.height > 0f && pane.width > 0f && pane.height > 0f &&
        content.left < pane.right && pane.left < content.right &&
        content.top < pane.bottom && pane.top < content.bottom

/** 背景模糊所需版本；低于它只能走不透明底。 */
internal val liquidGlassSupported: Boolean
    get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

/**
 * 把这一层的内容录进 [layer]，作为 Dock 的「背后真实画面」。
 *
 * Dock 必须是本 Modifier 的兄弟节点且排在后面，否则会自己折射自己。
 *
 * [active] 为 false 时**跳过录制**，只照常画内容：整棵内容树录进 GraphicsLayer
 * 等于每帧多一遍离屏绘制，页面滚动时这是最大的额外开销。滚动中让玻璃保持
 * 上一次录到的画面（玻璃只有 58dp 高，肉眼看不出滞后），停下来再恢复录制。
 * 判定放在 draw 阶段读状态，不用 Boolean 改 Modifier 链，避免整棵内容树重组。
 */
fun Modifier.captureBackdrop(
    layer: GraphicsLayer?,
    active: () -> Boolean = { true },
): Modifier = composed {
    if (layer == null) return@composed this
    // 录制节流：只在「距上次录制足够久」时才真的录，其余帧照常画内容。
    // 不用 State 存时间戳，避免每帧写状态把整棵内容树反复标脏。
    val lastRecord = remember { longArrayOf(0L) }
    drawWithContent {
        val now = System.nanoTime()
        if (active() && now - lastRecord[0] >= RECORD_MIN_INTERVAL_NS) {
            lastRecord[0] = now
            layer.record(this, layoutDirection, size.toIntSize()) {
                this@drawWithContent.drawContent()
            }
            drawLayer(layer)
        } else {
            // 内容照常画，绝不冻结页面；玻璃那边沿用上一次录到的切片。
            drawContent()
        }
    }
}

/**
 * 两次真实录制之间的最小间隔。玻璃只有 58dp 高、上面还压着高斯模糊，
 * 切片晚 80ms 更新肉眼看不出来；但不加节流时，边界回弹动画期间会
 * **每帧**重录整棵内容树（1080x2153 离屏绘制），回弹就会明显一卡一卡。
 */
private const val RECORD_MIN_INTERVAL_NS = 80L * 1_000_000L

/**
 * 滚动期间暂停背景录制的开关。页面一动就关掉录制，静止一会儿再打开。
 * 判定值只在 draw 阶段读，不参与 Modifier 链，因此切换不会让内容树重组。
 *
 * 为什么不用「每帧 onPreScroll 起一个 delay 协程来恢复」：那样在惯性滚动 +
 * 边界回弹期间，每一帧都要 cancel 旧协程再 launch 新协程，几十次/秒的协程
 * 分配与取消正是回弹动画里 GC/调度的额外负担，回弹会一卡一卡。改成**一个按滚动批次唤醒的协程**：滚动时只记录最后一帧时间，静止达到
 * [RECORD_RESUME_MS] 恢复录制；空闲时挂起等待，不再定时轮询。
 */
@Composable
internal fun rememberScrollAwareCapture(): Pair<() -> Boolean, NestedScrollConnection> {
    val capturing = remember { mutableStateOf(true) }
    val lastScrollNanos = remember { mutableLongStateOf(0L) }
    val wakeup = remember { Channel<Unit>(Channel.CONFLATED) }
    val connection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                lastScrollNanos.longValue = System.nanoTime()
                if (capturing.value) {
                    capturing.value = false
                    wakeup.trySend(Unit)
                }
                return Offset.Zero
            }
        }
    }
    LaunchedEffect(Unit) {
        for (signal in wakeup) {
            // Only wake during a scroll burst; idle pages no longer poll every 24ms.
            while (true) {
                val remaining = RECORD_RESUME_NS - (System.nanoTime() - lastScrollNanos.longValue)
                if (remaining <= 0L) break
                delay((remaining / 1_000_000L).coerceAtLeast(1L))
            }
            capturing.value = true
        }
    }
    return { capturing.value } to connection
}

// 静止判定要盖过边界回弹动画（约 200–400ms）：回弹没结束就恢复录制，
// 等于在动画途中插一帧整屏重录，正好卡在用户最能感觉的时候。
private const val RECORD_RESUME_MS = 320L
private val RECORD_RESUME_NS = RECORD_RESUME_MS * 1_000_000L

/** 记录节点在 root 坐标系的位置，用于把背景层对齐到玻璃自己的局部坐标。 */
fun Modifier.trackRootPosition(onChange: (Offset) -> Unit): Modifier =
    onGloballyPositioned { onChange(it.positionInRoot()) }

/**
 * Dock 的玻璃层：把背后的真实画面平移进自己的局部坐标，再套高斯模糊。
 *
 * [backdropOriginInRoot] 是背景层左上角在 root 的位置，[paneOriginInRoot] 是玻璃层的。
 * 两者之差就是平移量，这样玻璃看到的正好是自己身后那一条（x 也要对，
 * 因为 Dock 左右有 18dp 内缩，只对齐 y 会让折射画面横移）。
 *
 * 必须使用 [CompositingStrategy.Offscreen]：否则 RenderEffect 会作用在「已经合成到屏幕
 * 的背景」上，变成整页重复模糊，而不是只作用于这块玻璃。
 */
internal fun Modifier.liquidGlassPane(
    backdrop: GraphicsLayer,
    backdropOriginInRoot: Offset,
    paneOriginInRoot: Offset,
    blurRadiusPx: Float,
    shape: Shape,
): Modifier = composed {
    val dx = backdropOriginInRoot.x - paneOriginInRoot.x
    val dy = backdropOriginInRoot.y - paneOriginInRoot.y
    val blur = remember(blurRadiusPx) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            null
        } else {
            RenderEffect.createBlurEffect(blurRadiusPx, blurRadiusPx, Shader.TileMode.CLAMP).asComposeRenderEffect()
        }
    }
    this
        .graphicsLayer {
            // 必须裁剪：背景层是整屏大小，平移后只有 Dock 这一条该留下。
            clip = true
            this.shape = shape
            if (blur != null) {
                compositingStrategy = CompositingStrategy.Offscreen
                renderEffect = blur
            }
        }
        .drawBehind {
            // 只画背景切片，不含文字与图标：RenderEffect 会作用在本节点的全部输出上，
            // 若把图标画进来也会被一起模糊，所以图标放在兄弟节点、绘制在其上。
            translate(left = dx, top = dy) {
                drawLayer(backdrop)
            }
        }
}
