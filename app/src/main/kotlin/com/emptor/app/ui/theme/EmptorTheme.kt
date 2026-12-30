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
 * Emptor A 端视觉 v4.1「极净瓷白 · 锐边微浮（炭黑主钮）」（日夜双套）：
 * - 日间：极净瓷白画布 #FCFCFB + 纯白瓷釉主卡 #FFFFFF + 0.8dp 精准银灰描边 #E7E8E7 + 贴地轻柔微影 + 极深炭黑主钮 #141716；
 * - 夜间：深墨黑曜画布 #0C0F0E + 烟熏深墨主卡 #151B19 + 极轻银白顶光 + 高对比月白主钮 #EEF2F0；
 * - 全站仅在模型在线状态点、原手提袋 Logo 与淡珊瑚红「有差异 / 待问」告警徽章保留极克制微色点缀。
 * 颜色只做展示映射，严重度 / 风险数值一律来自 D，前端不做任何推断。
 */
object Mono {
    var night by androidx.compose.runtime.mutableStateOf(false)
    private fun tone(day: Long, dark: Long) = Color(if (night) dark else day)

    /** L0 极净瓷白画布（日间近纯白呼吸感 / 夜间深墨黑曜）。 */
    val sky get() = Brush.verticalGradient(
        colorStops = arrayOf(
            0.0f to tone(0xFFFCFCFB, 0xFF101513),
            0.35f to tone(0xFFFCFCFB, 0xFF0C0F0E),
            1.0f to tone(0xFFFAFAFA, 0xFF0B0E0D),
        ),
    )

    /** L1 瓷釉主卡底色。 */
    val White get() = tone(0xFFFFFFFF, 0xFF151B19)
    /** L0 画布纯色回退。 */
    val Paper get() = tone(0xFFFCFCFB, 0xFF0C0F0E)
    /** L2 轻量浅灰气泡 / 内嵌微凹槽。 */
    val Slot get() = tone(0xFFF5F6F5, 0xFF1B221F)
    /** L2 内部小图标底座 / 徽章底色。 */
    val BadgeBg get() = tone(0xFFFFFFFF, 0xFF232C28)
    /** L2 瓷釉内嵌子卡底色与细银边。 */
    val SubcardBg get() = tone(0xFFFFFFFF, 0xFF1A221F)
    val SubcardBorder get() = tone(0xFFE8EAE9, 0x17FFFFFF)
    /** 卡片顶缘 1px 极轻高光描边（日间近纯白 / 夜间微亮银边）。 */
    val SurfaceTopRim get() = tone(0xF5FFFFFF, 0x24FFFFFF)
    /** 底部抽屉与弹窗底色。 */
    val SheetBg get() = tone(0xFFFFFFFF, 0xFF141A18)
    /** Switch 关闭态轨道色，确保日夜均清晰可见。 */
    val SwitchOff get() = tone(0xFFE3E5E4, 0xFF2A3330)
    val SwitchKnob get() = tone(0xFFFFFFFF, 0xFFEEF2F0)

    val Black get() = tone(0xFF141716, 0xFFEEF2F0)
    val BlackSoft get() = tone(0xFF303533, 0xFFCFD7D3)
    val Muted get() = tone(0xFF767C79, 0xFF8E9A94)
    /** 瓷釉精准细银边（日间 #E7E8E7 / 夜间 10% 柔白）。 */
    val Border get() = tone(0xFFE7E8E7, 0x1AFFFFFF)
    val Subtle get() = tone(0xFFF2F3F2, 0xFF1E2623)
    val Disabled get() = tone(0xFFC0C4C2, 0xFF4D5753)

    /** 主操作强调色：极简炭黑（日间 #141716 / 夜间高对比月白 #EEF2F0）。 */
    val Pine get() = tone(0xFF141716, 0xFFEEF2F0)
    val PineDeep get() = tone(0xFF141716, 0xFFEEF2F0)
    /** 主操作按钮上的高对比文字色（日间纯白 / 夜间深炭黑）。 */
    val OnPine get() = tone(0xFFFFFFFF, 0xFF111514)
    /** 极克制品牌状态色（用于模型在线点、读屏就绪/运行态徽章与图标底色）。 */
    val StatusDot get() = tone(0xFF1E4D40, 0xFF73B8A0)
    val StatusOkBg get() = tone(0xFFE8F3EE, 0xFF182C25)
    val StatusOkFg get() = tone(0xFF1E4D40, 0xFF73B8A0)
    /** Hero 渐变两端。 */
    val HeroTop get() = tone(0xFF202523, 0xFF212926)
    val HeroBottom get() = tone(0xFF111413, 0xFF121715)
    /** 次级浅雾胶囊底色。 */
    val PineTint get() = tone(0xFFF3F4F3, 0x22FFFFFF)
    val Canvas get() = tone(0xFFFCFCFB, 0xFF0C0F0E)
    val Hint get() = tone(0xFF9EA4A1, 0xFF66736D)
    val Mint get() = tone(0xFFE7EAE8, 0xFF2A3430)

    /** 语义微色（仅在有差异 / 待确认告警处极克制使用）：淡珊瑚陶土。 */
    val Clay get() = tone(0xFFB85234, 0xFFE89D85)
    val ClayTint get() = tone(0xFFFDECE6, 0x29E89D85)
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
    val context = androidx.compose.ui.platform.LocalContext.current
    val system = androidx.compose.foundation.isSystemInDarkTheme()
    androidx.compose.runtime.LaunchedEffect(Unit) {
        val settings = context.getSharedPreferences("appearance", 0)
        Mono.night = settings.getBoolean("night", system)
    }
    MaterialTheme(colorScheme = activeScheme, typography = type, content = content)
}
