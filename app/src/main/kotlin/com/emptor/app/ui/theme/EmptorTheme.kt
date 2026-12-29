package com.emptor.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Emptor A 端视觉 v0.4「纸墨与松绿」：暖米白纸面 + 墨色文字 + 松绿主色，
 * 辅以琥珀 / 陶土 / 石板蓝等低饱和点缀。颜色只做展示映射，
 * 严重度 / 风险数值一律来自 D，前端不做任何推断。
 */
object Mono {
    val White = Color(0xFFFFFFFF)
    /** 页面底色：苹果级微冷雾灰云底，让纯白悬浮玻璃卡片无需硬灰边框即可自然浮起、拉开空气层次。 */
    val Paper = Color(0xFFF2F4F3)
    val Black = Color(0xFF171B19)
    val BlackSoft = Color(0xFF171B19)
    val Muted = Color(0xFF666E6A)
    val Border = Color(0x14171B19)
    val Subtle = Color(0xFFECEFEF)
    val Disabled = Color(0xFFBDB6AA)

    /** 主色：低饱和雾松青，用于选中态、主操作与品牌微光。 */
    val Pine = Color(0xFF235347)
    val PineDeep = Color(0xFF16382F)
    /** Hero 渐变两端。 */
    val HeroTop = Color(0xFF2A5A48)
    val HeroBottom = Color(0xFF122E26)
    val PineTint = Color(0xFFE7F0EC)
    val Canvas = Color(0xFFF2F4F3)
    val Hint = Color(0xFF9AA19D)
    val Mint = Color(0xFFBDD5C9)

    /** 语义微色（低饱和克制）：哑光陶土 / 琥珀 / 石板蓝 / 梅紫。 */
    val Clay = Color(0xFFA44D34)
    val ClayTint = Color(0xFFF9EFEA)
    val Amber = Color(0xFFA87B2A)
    val Slate = Color(0xFF4E6E92)
    val Plum = Color(0xFF77599E)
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

private val warmScheme = lightColorScheme(
    primary = Mono.Pine,
    onPrimary = Mono.White,
    primaryContainer = Mono.Mint,
    onPrimaryContainer = Mono.PineDeep,
    secondary = Mono.Pine,
    secondaryContainer = Mono.PineTint,
    onSecondaryContainer = Mono.Pine,
    tertiaryContainer = Mono.Subtle,
    onTertiaryContainer = Mono.Black,
    surfaceTint = Mono.Pine,
    surfaceContainerLowest = Mono.White,
    surfaceContainerLow = Mono.Canvas,
    surfaceContainer = Mono.Subtle,
    surfaceContainerHigh = Mono.Subtle,
    surfaceContainerHighest = Mono.Border,
    inversePrimary = Mono.Mint,
    onSecondary = Mono.White,
    background = Mono.Paper,
    onBackground = Mono.Black,
    surface = Mono.White,
    onSurface = Mono.Black,
    surfaceVariant = Mono.Subtle,
    onSurfaceVariant = Mono.Muted,
    outline = Mono.Border,
    outlineVariant = Mono.Border,
    error = Mono.Clay,
    onError = Mono.White,
)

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
    MaterialTheme(colorScheme = warmScheme, typography = type, content = content)
}
