package com.emptor.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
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
 * Emptor A 端视觉 v0.4「蓝色玻璃」：日间雾蓝与夜间深蓝共用同一套语义颜色，
 * 辅以琥珀 / 陶土 / 石板蓝等低饱和点缀。颜色只做展示映射，
 * 严重度 / 风险数值一律来自 D，前端不做任何推断。
 */
object Mono {
    var night by androidx.compose.runtime.mutableStateOf(false)
    private fun tone(day: Long, dark: Long) = Color(if (night) dark else day)

    val sky get() = Brush.linearGradient(listOf(
        tone(0xFFE9F3FF,0xFF101E36),tone(0xFFB4D6FF,0xFF234D80),tone(0xFFDFEDFF,0xFF122746)))
    val White get() = tone(0xFFFFFFFF,0xFF152B4B)
    val Paper get() = tone(0xFFE6F0FF,0xFF0C1931)
    val Black get() = tone(0xFF112540,0xFFEEF5FF)
    val BlackSoft get() = tone(0xFF1B3454,0xFFD9EAFF)
    val Muted get() = tone(0xFF425A78,0xFFC1D2E9)
    val Border = Color(0x14171B19)
    val Subtle get() = tone(0xFFD8E8FA,0xFF20385B)
    val Disabled = Color(0xFFBDB6AA)

    /** 主色：低饱和雾蓝，用于选中态、主操作与品牌微光。 */
    val Pine get() = tone(0xFF185CCA,0xFF9AC8FF)
    val PineDeep get() = tone(0xFF134EAC,0xFFC4E2FF)
    /** Hero 渐变两端。 */
    val HeroTop get() = tone(0xFF3977CD,0xFF254E8E)
    val HeroBottom get() = tone(0xFF12418C,0xFF122441)
    val PineTint get() = tone(0xFFD9EAFF,0xFF28486E)
    val Canvas get() = tone(0xFFE5EFFD,0xFF122441)
    val Hint get() = tone(0xFF546B89,0xFFADBEDB)
    val Mint get() = tone(0xFFC5E0FF,0xFF375883)

    /** 语义微色（低饱和克制）：哑光陶土 / 琥珀 / 石板蓝 / 梅紫。 */
    val Clay get() = tone(0xFF984735,0xFFFFB3A0)
    val ClayTint get() = tone(0xFFFFEFEA,0xFF532D30)
    val Amber get() = tone(0xFF916012,0xFFFFE0A1)
    val Slate get() = tone(0xFF416A99,0xFFBCD7FF)
    val Plum get() = tone(0xFF715894,0xFFD8BEFA)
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

private val warmScheme get() = lightColorScheme(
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
    val settings = androidx.compose.ui.platform.LocalContext.current.getSharedPreferences("appearance",0)
    val system = androidx.compose.foundation.isSystemInDarkTheme()
    androidx.compose.runtime.SideEffect { Mono.night = settings.getBoolean("night", system) }
    MaterialTheme(colorScheme = warmScheme, typography = type, content = content)
}
