package com.emptor.app.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.emptor.app.ui.theme.Mono
import kotlin.math.*

internal enum class Mark {
    Menu, Plus, Search, Gear, Mic, Stop, Send, Back, Next, Down,
    Folder, FolderFill, Order, Shield, Scan, More,
    User, UserFill, Globe, Warn, Link, Copy, Out, Doc, Sliders, Lock,
    Chat, ChatFill, Moon, Sun, Book, Box, Check,
}

/** 苹果级全局物理按压弹簧回弹：按下轻微下沉 0.965x，松手弹性复位，与样板手感一致。 */
internal fun Modifier.pressBounce(
    enabled: Boolean = true,
    pressedScale: Float = 0.965f,
    role: Role? = null,
    onClick: () -> Unit,
): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) pressedScale else 1f,
        animationSpec = spring(dampingRatio = 0.70f, stiffness = 460f),
        label = "press-bounce",
    )
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .clickable(
            interactionSource = source,
            indication = null,
            enabled = enabled,
            role = role,
            onClick = onClick,
        )
}

/** 瓷釉微浮次级胶囊修饰器（纯白底 + 0.85dp 语义银灰描边 + 轻盈微影）。 */
internal fun Modifier.ceramicPill(radius: Int = 50): Modifier {
    val shape = RoundedCornerShape(radius.dp)
    val dark = Mono.night
    return shadow(
        elevation = if (dark) 4.dp else 3.dp,
        shape = shape,
        ambientColor = Color.Black.copy(if (dark) 0.28f else 0.025f),
        spotColor = Color.Black.copy(if (dark) 0.36f else 0.045f),
    )
        .clip(shape)
        .background(Mono.White)
        .border(
            width = 0.85.dp,
            color = Mono.Border,
            shape = shape,
        )
}

/** 瓷釉微浮主操作炭黑实心胶囊修饰器（记录已购 / 保存经验 / 复制问法主推）。 */
internal fun Modifier.ceramicCta(radius: Int = 50): Modifier {
    val shape = RoundedCornerShape(radius.dp)
    val dark = Mono.night
    return shadow(
        elevation = if (dark) 6.dp else 5.dp,
        shape = shape,
        ambientColor = Color.Black.copy(if (dark) 0.38f else 0.10f),
        spotColor = Color.Black.copy(if (dark) 0.50f else 0.18f),
    )
        .clip(shape)
        .background(Mono.Pine)
}

/** L2 瓷釉内嵌子卡（商品对比双列子卡、预算/回放独立框，遵循外圆角 = 内圆角 + padding）。 */
internal fun Modifier.ceramicSubcard(radius: Int = 12): Modifier {
    val shape = RoundedCornerShape(radius.dp)
    return clip(shape)
        .background(Mono.SubcardBg)
        .border(
            width = 0.85.dp,
            color = Mono.SubcardBorder,
            shape = shape,
        )
}

/** L2 主卡内部嵌入式浅雾气泡/槽位。 */
internal fun Modifier.insetSlot(radius: Int = 12): Modifier =
    clip(RoundedCornerShape(radius.dp)).background(Mono.Slot)

@Composable
internal fun ToolIcon(mark: Mark, label: String, click: () -> Unit) {
    IconButton(onClick = click, modifier = Modifier.semantics { contentDescription = label }) {
        LineIcon(mark, Mono.Pine)
    }
}

/** 瓷釉悬浮圆形图标按钮（纯白 + 0.85dp 语义银边 + 轻柔微影 + 按压弹簧回弹）。 */
@Composable
internal fun GlassCircleIcon(
    mark: Mark,
    label: String,
    color: Color = Mono.Black,
    containerColor: Color = Mono.White,
    size: Dp = 40.dp,
    click: () -> Unit,
) {
    val dark = Mono.night
    Box(
        Modifier
            .size(size)
            .shadow(
                elevation = if (dark) 8.dp else 6.dp,
                shape = CircleShape,
                ambientColor = Color.Black.copy(if (dark) 0.34f else 0.03f),
                spotColor = Color.Black.copy(if (dark) 0.44f else 0.055f),
            )
            .clip(CircleShape)
            .background(containerColor)
            .border(
                width = 0.85.dp,
                color = Mono.Border,
                shape = CircleShape,
            )
            .semantics { contentDescription = label }
            .pressBounce(pressedScale = 0.91f, role = Role.Button, onClick = click),
        contentAlignment = Alignment.Center,
    ) {
        LineIcon(mark, color, iconSize = 17.dp)
    }
}

@Composable
internal fun LineIcon(
    mark: Mark,
    color: Color = Mono.Pine,
    modifier: Modifier = Modifier,
    iconSize: Dp = 18.dp,
) {
    Canvas(modifier.size(iconSize)) {
        val k = size.width / 24f
        val w = 1.55.dp.toPx() / k
        val stroke = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun line(x: Float, y: Float, a: Float, b: Float) =
            drawLine(color, Offset(x, y), Offset(a, b), w, StrokeCap.Round)
        scale(k, k, Offset.Zero) {
            when (mark) {
                Mark.Menu -> { line(4.5f, 7.5f, 19.5f, 7.5f); line(4.5f, 12f, 15.5f, 12f); line(4.5f, 16.5f, 12f, 16.5f) }
                Mark.Plus -> { line(12f, 5.5f, 12f, 18.5f); line(5.5f, 12f, 18.5f, 12f) }
                Mark.Search -> { drawCircle(color, 6.5f, Offset(11f, 11f), style = stroke); line(16f, 16f, 19.8f, 19.8f) }
                Mark.Stop -> drawRoundRect(color, Offset(6f, 6f), Size(12f, 12f), CornerRadius(3f))
                Mark.Mic -> {
                    drawRoundRect(color, Offset(9.2f, 3.5f), Size(5.6f, 10.5f), CornerRadius(2.8f), style = stroke)
                    drawArc(color, 0f, 180f, false, Offset(6f, 5f), Size(12f, 12f), style = stroke)
                    line(12f, 17f, 12f, 20.5f)
                }
                Mark.Send -> { line(12f, 18.5f, 12f, 5.5f); line(6.5f, 11f, 12f, 5.5f); line(12f, 5.5f, 17.5f, 11f) }
                Mark.Back -> { line(14.5f, 6.5f, 9f, 12f); line(9f, 12f, 14.5f, 17.5f) }
                Mark.Next -> { line(9.5f, 6.5f, 15f, 12f); line(15f, 12f, 9.5f, 17.5f) }
                Mark.Down -> { line(12f, 5.5f, 12f, 18.5f); line(6.5f, 13f, 12f, 18.5f); line(12f, 18.5f, 17.5f, 13f) }
                Mark.Folder -> {
                    drawPath(Path().apply {
                        moveTo(3.5f, 7.5f); lineTo(3.5f, 17.5f); quadraticTo(3.5f, 19.2f, 5.2f, 19.2f)
                        lineTo(18.8f, 19.2f); quadraticTo(20.5f, 19.2f, 20.5f, 17.5f)
                        lineTo(20.5f, 9.2f); quadraticTo(20.5f, 7.5f, 18.8f, 7.5f)
                        lineTo(11.3f, 7.5f); lineTo(9.3f, 5.5f); lineTo(5.2f, 5.5f); quadraticTo(3.5f, 5.5f, 3.5f, 7.5f)
                    }, color, style = stroke)
                    line(3.8f, 10.5f, 20.2f, 10.5f)
                }
                Mark.FolderFill -> {
                    drawPath(Path().apply {
                        moveTo(3.5f, 7.5f); lineTo(3.5f, 17.5f); quadraticTo(3.5f, 19.2f, 5.2f, 19.2f)
                        lineTo(18.8f, 19.2f); quadraticTo(20.5f, 19.2f, 20.5f, 17.5f)
                        lineTo(20.5f, 9.2f); quadraticTo(20.5f, 7.5f, 18.8f, 7.5f)
                        lineTo(11.3f, 7.5f); lineTo(9.3f, 5.5f); lineTo(5.2f, 5.5f); quadraticTo(3.5f, 5.5f, 3.5f, 7.5f)
                        close()
                    }, color, style = Fill)
                }
                Mark.Order -> {
                    drawRoundRect(color, Offset(4.5f, 3.5f), Size(15f, 17f), CornerRadius(2.5f), style = stroke)
                    line(8.5f, 8.5f, 15.5f, 8.5f); line(8.5f, 13.5f, 10.8f, 15.8f); line(10.8f, 15.8f, 15.5f, 11f)
                }
                Mark.Shield -> {
                    drawPath(Path().apply {
                        moveTo(12f, 3f); lineTo(19f, 5.8f); cubicTo(19f, 12.2f, 17f, 17.5f, 12f, 20.8f)
                        cubicTo(7f, 17.5f, 5f, 12.2f, 5f, 5.8f); close()
                    }, color, style = stroke)
                    line(9.2f, 12f, 11.2f, 14f); line(11.2f, 14f, 15f, 10f)
                }
                Mark.Scan -> {
                    repeat(4) { rotate(it * 90f, Offset(12f, 12f)) { line(4.5f, 8.5f, 4.5f, 4.5f); line(4.5f, 4.5f, 8.5f, 4.5f) } }
                    line(7f, 12f, 17f, 12f)
                }
                Mark.More -> repeat(3) { drawCircle(color, 1.45f, Offset(6.5f + 5.5f * it, 12f)) }
                Mark.Gear -> {
                    drawCircle(color, 3.1f, Offset(12f, 12f), style = stroke)
                    drawPath(Path().apply {
                        repeat(32) { i ->
                            val r = if (i % 4 < 2) 9.4f else 7.5f
                            val a = (i - .5) * PI / 16
                            val x = 12 + r * cos(a).toFloat()
                            val y = 12 + r * sin(a).toFloat()
                            if (i == 0) moveTo(x, y) else lineTo(x, y)
                        }
                        close()
                    }, color, style = stroke)
                }
                Mark.User -> {
                    drawCircle(color, 3.3f, Offset(12f, 8.5f), style = stroke)
                    drawPath(Path().apply {
                        moveTo(5.5f, 19.2f)
                        cubicTo(6.9f, 15.8f, 9.2f, 14.5f, 12f, 14.5f)
                        cubicTo(14.8f, 14.5f, 17.1f, 15.8f, 18.5f, 19.2f)
                    }, color, style = stroke)
                }
                Mark.UserFill -> {
                    drawCircle(color, 3.6f, Offset(12f, 8.2f), style = Fill)
                    drawPath(Path().apply {
                        moveTo(5.2f, 19.6f)
                        cubicTo(6.6f, 15.8f, 9.1f, 14.4f, 12f, 14.4f)
                        cubicTo(14.9f, 14.4f, 17.4f, 15.8f, 18.8f, 19.6f)
                        close()
                    }, color, style = Fill)
                }
                Mark.Globe -> {
                    drawCircle(color, 7.6f, Offset(12f, 12f), style = stroke)
                    line(4.5f, 12f, 19.5f, 12f)
                    drawOval(color, Offset(8.5f, 4.4f), Size(7f, 15.2f), style = stroke)
                }
                Mark.Warn -> {
                    drawPath(Path().apply {
                        moveTo(12f, 4.2f); lineTo(20.2f, 18.8f); lineTo(3.8f, 18.8f); close()
                    }, color, style = stroke)
                    line(12f, 9.5f, 12f, 13.5f)
                    drawCircle(color, 0.9f, Offset(12f, 16.2f), style = Fill)
                }
                Mark.Link -> {
                    drawRoundRect(color, Offset(3.5f, 9.2f), Size(9.5f, 5.6f), CornerRadius(2.8f), style = stroke)
                    drawRoundRect(color, Offset(11f, 9.2f), Size(9.5f, 5.6f), CornerRadius(2.8f), style = stroke)
                }
                Mark.Copy -> {
                    drawRoundRect(color, Offset(9f, 9f), Size(10.5f, 10.5f), CornerRadius(2.2f), style = stroke)
                    drawPath(Path().apply {
                        moveTo(6f, 14.5f); lineTo(5.2f, 14.5f); quadraticTo(4f, 14.5f, 4f, 13.3f)
                        lineTo(4f, 5.2f); quadraticTo(4f, 4f, 5.2f, 4f)
                        lineTo(13.3f, 4f); quadraticTo(14.5f, 4f, 14.5f, 5.2f); lineTo(14.5f, 6f)
                    }, color, style = stroke)
                }
                Mark.Out -> {
                    line(7.5f, 16.5f, 16.5f, 7.5f); line(9.5f, 7.5f, 16.5f, 7.5f); line(16.5f, 7.5f, 16.5f, 14.5f)
                }
                Mark.Doc -> {
                    drawPath(Path().apply {
                        moveTo(14f, 3.5f); lineTo(7f, 3.5f); quadraticTo(5.5f, 3.5f, 5.5f, 5f)
                        lineTo(5.5f, 19f); quadraticTo(5.5f, 20.5f, 7f, 20.5f)
                        lineTo(17f, 20.5f); quadraticTo(18.5f, 20.5f, 18.5f, 19f)
                        lineTo(18.5f, 8f); close()
                    }, color, style = stroke)
                    line(14f, 3.5f, 14f, 8f); line(14f, 8f, 18.5f, 8f)
                    line(8.5f, 13f, 15.5f, 13f); line(8.5f, 16.5f, 13f, 16.5f)
                }
                Mark.Sliders -> {
                    line(4.5f, 6.5f, 19.5f, 6.5f); line(4.5f, 12f, 19.5f, 12f); line(4.5f, 17.5f, 19.5f, 17.5f)
                    drawCircle(Mono.White, 2f, Offset(9f, 6.5f)); drawCircle(color, 2f, Offset(9f, 6.5f), style = stroke)
                    drawCircle(Mono.White, 2f, Offset(15f, 12f)); drawCircle(color, 2f, Offset(15f, 12f), style = stroke)
                    drawCircle(Mono.White, 2f, Offset(10.5f, 17.5f)); drawCircle(color, 2f, Offset(10.5f, 17.5f), style = stroke)
                }
                Mark.Lock -> {
                    drawRoundRect(color, Offset(5.5f, 11f), Size(13f, 9f), CornerRadius(2.2f), style = stroke)
                    drawArc(color, 180f, 180f, false, Offset(8.5f, 4.5f), Size(7f, 11f), style = stroke)
                }
                Mark.Chat, Mark.ChatFill -> {
                    val style = if (mark == Mark.ChatFill) Fill else stroke
                    val p = Path().apply {
                        moveTo(12f, 4.5f)
                        cubicTo(7.4f, 4.5f, 4f, 7.6f, 4f, 11.4f)
                        cubicTo(4f, 13.3f, 4.9f, 15f, 6.4f, 16.2f)
                        lineTo(5.3f, 19.5f)
                        lineTo(9.1f, 18.2f)
                        cubicTo(10f, 18.4f, 11f, 18.5f, 12f, 18.5f)
                        cubicTo(16.6f, 18.5f, 20f, 15.4f, 20f, 11.5f)
                        cubicTo(20f, 7.6f, 16.6f, 4.5f, 12f, 4.5f)
                        close()
                    }
                    drawPath(p, color, style = style)
                }
                Mark.Moon -> {
                    val p = Path().apply {
                        moveTo(19.5f, 14.6f)
                        cubicTo(18.2f, 17.8f, 15.0f, 19.8f, 11.4f, 19.6f)
                        cubicTo(7.1f, 19.3f, 4.0f, 15.7f, 4.3f, 11.4f)
                        cubicTo(4.6f, 7.6f, 7.4f, 4.7f, 11.0f, 4.3f)
                        cubicTo(9.4f, 7.3f, 10.2f, 11.0f, 12.8f, 13.1f)
                        cubicTo(14.8f, 14.7f, 17.4f, 15.2f, 19.5f, 14.6f)
                        close()
                    }
                    drawPath(p, color, style = stroke)
                }
                Mark.Sun -> {
                    drawCircle(color, 4.2f, Offset(12f, 12f), style = stroke)
                    line(12f, 3.2f, 12f, 5.4f); line(12f, 18.6f, 12f, 20.8f)
                    line(3.2f, 12f, 5.4f, 12f); line(18.6f, 12f, 20.8f, 12f)
                    line(5.8f, 5.8f, 7.4f, 7.4f); line(16.6f, 16.6f, 18.2f, 18.2f)
                    line(16.6f, 7.4f, 18.2f, 5.8f); line(5.8f, 18.2f, 7.4f, 16.6f)
                }
                Mark.Book -> {
                    drawPath(Path().apply {
                        moveTo(5f, 5.5f)
                        quadraticTo(5f, 3.8f, 6.8f, 3.8f)
                        lineTo(18.5f, 3.8f)
                        lineTo(18.5f, 17.2f)
                        lineTo(6.8f, 17.2f)
                        quadraticTo(5f, 17.2f, 5f, 19f)
                        close()
                    }, color, style = stroke)
                    drawPath(Path().apply {
                        moveTo(5f, 18.8f)
                        quadraticTo(5f, 20.2f, 6.8f, 20.2f)
                        lineTo(18.5f, 20.2f)
                    }, color, style = stroke)
                    line(8.8f, 8.2f, 15.2f, 8.2f)
                    line(8.8f, 11.8f, 13.4f, 11.8f)
                }
                Mark.Box -> {
                    drawPath(Path().apply {
                        moveTo(12f, 3.5f); lineTo(19.5f, 7.8f); lineTo(19.5f, 16.2f)
                        lineTo(12f, 20.5f); lineTo(4.5f, 16.2f); lineTo(4.5f, 7.8f); close()
                    }, color, style = stroke)
                    line(4.5f, 7.8f, 12f, 12f); line(19.5f, 7.8f, 12f, 12f); line(12f, 12f, 12f, 20.5f)
                }
                Mark.Check -> {
                    drawPath(Path().apply {
                        moveTo(5.2f, 12.6f)
                        lineTo(9.8f, 17.2f)
                        lineTo(18.8f, 7.4f)
                    }, color, style = stroke)
                }
            }
        }
    }
}

private val screenshotName = Regex("""(?i)(?<![a-z0-9])[0-9a-f]{12,}\.(?:png|jpe?g|webp|txt|json)(?![a-z0-9])""")
private val noiseTokens = Regex("""(?i)(?:no internet connection|err_internet_disconnected|网页无法打开|网络未连接|lqzx_recommend|tc\?ref=[^\s]+|spm=[^\s&|]+|https?://[^\s]+|【(?:官方旗舰店|限时秒杀|直降|包邮|热卖|爆款|百亿补贴|大促)[^】]{0,16}】|\[(?:手机|二手[^]]{0,10})]|百度一下[,，、\s]*你就知道|百度一下[^\s]*|百度\s*综合|用户头像|搜索精选|猜你喜欢|大家都在搜)""")

internal fun displayMaterialText(value: String): String =
    noiseTokens.replace(screenshotName.replace(value, "截图材料"), " ")
        .replace(Regex("""\s{2,}"""), " ")
        .trim()

/** 为材料卡片和自动命名提取干净、可读的商品/页面短标题，剔除网页爬虫与断网噪声。 */
internal fun cleanMaterialLabel(raw: String?, fallback: String): String {
    if (raw.isNullOrBlank()) return fallback
    val cleaned = noiseTokens.replace(displayMaterialText(raw), " ")
        .replace(Regex("""[-_|/·]+"""), " ")
        .replace(Regex("""\s+"""), " ")
        .trim()
    if (cleaned.length < 2 || cleaned.all { it.isDigit() || it == '#' }) return fallback
    return cleaned.take(18)
}

internal enum class MaterialBadgeType(val tag: String, val mark: Mark, val accent: Boolean) {
    PROMISE("客服承诺", Mark.Shield, true),
    PRICE("价格页", Mark.Order, false),
    SPEC("参数页", Mark.Sliders, false),
    SCREENSHOT("商品截图", Mark.Scan, false),
    NOTE("文字原文", Mark.Doc, false),
}

internal fun classifyMaterial(title: String?, kind: String, hasImage: Boolean): MaterialBadgeType {
    val t = title.orEmpty()
    return when {
        listOf("保修", "质保", "退换", "运费", "售后", "客服", "承诺", "签收", "激活").any { it in t } -> MaterialBadgeType.PROMISE
        listOf("¥", "￥", "到手", "价格", "优惠", "券", "苏宁", "淘宝", "京东", "拼多多").any { it in t } -> MaterialBadgeType.PRICE
        listOf("参数", "规格", "配置", "电池", "芯片", "屏幕", "mah", "GB", "G+").any { it.lowercase() in t.lowercase() } -> MaterialBadgeType.SPEC
        hasImage || kind == "IMAGE" -> MaterialBadgeType.SCREENSHOT
        else -> MaterialBadgeType.NOTE
    }
}
