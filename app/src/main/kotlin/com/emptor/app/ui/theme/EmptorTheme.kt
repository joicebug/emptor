package com.emptor.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Emptor A 端视觉 v4.0「雾松青 · 液态悬浮玻璃」（日夜双套）：
 * - 日间：柔和云灰画布 #EFF2F1 + 顶部极轻雾松青氛围柔光 + 高透纯白悬浮主卡（L1）+ 浅雾微凹子槽（L2）+ 炭黑文字 + 雾松青主色 #235347。
 * - 夜间：深墨黑曜画布 #0B0F0E + 暗松青微光 + 烟熏黑玻璃主卡 #18201D（告别死板白线框）+ 微凹深墨子槽 #1F2825 + 月白文字 + 浅松青 #6FB39C。
 * 颜色只做展示映射，严重度 / 风险数值一律来自 D，前端不做任何推断。
 */
object Mono {
    var night by androidx.compose.runtime.mutableStateOf(false)
    private fun tone(day: Long, dark: Long) = Color(if (night) dark else day)

    /** L0 页面微光画布：顶部极克制雾松青呼吸微光，不刺眼、不发蓝，拉开液态玻璃浮力。 */
    val sky get() = Brush.verticalGradient(
        colorStops = arrayOf(
            0.0f to tone(0xFFE4ECE8, 0xFF13221D),
            0.26f to tone(0xFFEFF2F1, 0xFF0C1210),
            1.0f to tone(0xFFF1F3F2, 0xFF0B0F0E),
        ),
    )

    /** L1 主卡实感底色（夜间采用烟熏深墨黑，避免透明成线框图）。 */
    val White get() = tone(0xFFFFFFFF, 0xFF18201D)
    /** L0 画布纯色回退。 */
    val Paper get() = tone(0xFFEFF2F1, 0xFF0B0F0E)
    /** L2 主卡内部嵌入式哑光子槽，无阴影微凹，杜绝玻璃套玻璃。 */
    val Slot get() = tone(0xFFF3F6F5, 0xFF1F2825)
    /** L2 内部小图标底座/角标背景。 */
    val BadgeBg get() = tone(0xFFFFFFFF, 0xFF26322E)
    /** 底部抽屉与弹窗底色。 */
    val SheetBg get() = tone(0xFFF9FBFA, 0xFF151C19)
    /** Switch 关闭态轨道色，确保夜间可见。 */
    val SwitchOff get() = tone(0xFFDCE2DF, 0xFF2D3834)
    val SwitchKnob get() = tone(0xFFFFFFFF, 0xFFEEF3F1)

    val Black get() = tone(0xFF151917, 0xFFEEF3F1)
    val BlackSoft get() = tone(0xFF2E3632, 0xFFD3DDD8)
    val Muted get() = tone(0xFF666F6B, 0xFF93A09A)
    val Border get() = tone(0x11151917, 0x14FFFFFF)
    val Subtle get() = tone(0xFFE9EEEC, 0xFF222B28)
    val Disabled get() = tone(0xFFB7BFBB, 0xFF4D5854)

    /** 主色：低饱和雾松青（日间深墨绿 / 夜间柔和浅松青）。 */
    val Pine get() = tone(0xFF235347, 0xFF6FB39C)
    val PineDeep get() = tone(0xFF16382F, 0xFF96D1BC)
    /** 主色按钮上的高对比文字色。 */
    val OnPine get() = tone(0xFFFFFFFF, 0xFF0C1A15)
    /** Hero 渐变两端。 */
    val HeroTop get() = tone(0xFF2A5A48, 0xFF23493E)
    val HeroBottom get() = tone(0xFF122E26, 0xFF11221D)
    val PineTint get() = tone(0xFFE5EFEA, 0x296FB39C)
    val Canvas get() = tone(0xFFEFF2F1, 0xFF0B0F0E)
    val Hint get() = tone(0xFF969F9B, 0xFF6B7872)
    val Mint get() = tone(0xFFC1D8CD, 0xFF2E5247)

    /** 语义微色（低饱和克制）：哑光陶土 / 琥珀 / 石板蓝 / 梅紫。 */
    val Clay get() = tone(0xFFA44D34, 0xFFE49A83)
    val ClayTint get() = tone(0xFFF8EDE8, 0x26E49A83)
    val Amber get() = tone(0xFFA87B2A, 0xFFE4C07A)
    val Slate get() = tone(0xFF4E6E92, 0xFF9AB8D8)
    val Plum get() = tone(0xFF77599E, 0xFFC2A8E4)
}

// —— 展示层映射：枚举 → 中文与颜色。数值仍全部来自 D，前端不重排、不加权。——

fun severityColor(severity: Int): Color = when (severity) {
    3 -> Mono.Clay
    2 -> Mono.Amber
    else -> Mono.Slate
}

fun severityLabel(severity: Int): String = when (severity) {
    3 -> "必须问"
    2 -> "建议问"
    else -> "提示"
}

fun riskColor(risk: String): Color = when (risk) {
    "MONEY" -> Mono.Amber
    "REFUND" -> Mono.Clay
    "PRIVACY" -> Mono.Plum
    else -> Mono.Slate
}

fun riskLabel(risk: String): String = when (risk) {
    "MONEY" -> "钱款"
    "REFUND" -> "退款"
    "PRIVACY" -> "隐私"
    "USAGE" -> "使用"
    else -> risk
}

fun dimLabel(dim: String): String = when (dim) {
    "WHO" -> "谁来负责"
    "WHAT" -> "标的本身"
    "COND" -> "成立条件"
    "UNTIL" -> "时限节点"
    "MONEY" -> "钱款去向"
    "BASIS" -> "依据凭据"
    else -> dim
}

private val activeScheme get() = if (Mono.night) {
    darkColorScheme(
        primary = Mono.Pine,
        onPrimary = Mono.OnPine,
        primaryContainer = Mono.PineTint,
        onPrimaryContainer = Mono.PineDeep,
        secondary = Mono.Pine,
        onSecondary = Mono.OnPine,
        secondaryContainer = Mono.PineTint,
        onSecondaryContainer = Mono.PineDeep,
        tertiaryContainer = Mono.Slot,
        onTertiaryContainer = Mono.Black,
        surfaceTint = Mono.Pine,
        surfaceContainerLowest = Mono.Paper,
        surfaceContainerLow = Mono.White,
        surfaceContainer = Mono.Slot,
        surfaceContainerHigh = Mono.Slot,
        surfaceContainerHighest = Mono.Subtle,
        background = Mono.Paper,
        onBackground = Mono.Black,
        surface = Mono.White,
        onSurface = Mono.Black,
        surfaceVariant = Mono.Slot,
        onSurfaceVariant = Mono.Muted,
        outline = Mono.Border,
        outlineVariant = Mono.Border,
        error = Mono.Clay,
        onError = Mono.OnPine,
    )
} else {
    lightColorScheme(
        primary = Mono.Pine,
        onPrimary = Mono.OnPine,
        primaryContainer = Mono.Mint,
        onPrimaryContainer = Mono.PineDeep,
        secondary = Mono.Pine,
        onSecondary = Mono.OnPine,
        secondaryContainer = Mono.PineTint,
        onSecondaryContainer = Mono.Pine,
        tertiaryContainer = Mono.Slot,
        onTertiaryContainer = Mono.Black,
        surfaceTint = Mono.Pine,
        surfaceContainerLowest = Mono.White,
        surfaceContainerLow = Mono.Canvas,
        surfaceContainer = Mono.Slot,
        surfaceContainerHigh = Mono.Subtle,
        surfaceContainerHighest = Mono.Border,
        inversePrimary = Mono.Mint,
        background = Mono.Paper,
        onBackground = Mono.Black,
        surface = Mono.White,
        onSurface = Mono.Black,
        surfaceVariant = Mono.Slot,
        onSurfaceVariant = Mono.Muted,
        outline = Mono.Border,
        outlineVariant = Mono.Border,
        error = Mono.Clay,
        onError = Mono.OnPine,
    )
}

private val type = Typography(
    headlineLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 30.sp,
        lineHeight = 39.sp,
        letterSpacing = (-0.6).sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 26.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.4).sp,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.2).sp,
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 24.sp,
    ),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 19.sp),
    labelLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 18.sp),
)

@Composable
fun EmptorTheme(content: @Composable () -> Unit) {
    val settings = androidx.compose.ui.platform.LocalContext.current.getSharedPreferences("appearance",0)
    val system = androidx.compose.foundation.isSystemInDarkTheme()
    androidx.compose.runtime.SideEffect { Mono.night = settings.getBoolean("night", system) }
    MaterialTheme(colorScheme = activeScheme, typography = type, content = content)
}
