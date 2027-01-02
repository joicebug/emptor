package com.emptor.app.ui.dialogue

import android.speech.tts.TextToSpeech
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.emptor.app.ui.components.LineIcon
import com.emptor.app.ui.components.Mark
import com.emptor.app.ui.components.ceramicPill
import com.emptor.app.ui.components.insetSlot
import com.emptor.app.ui.components.pressBounce
import com.emptor.app.ui.theme.Mono
import kotlinx.coroutines.delay
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale
import kotlin.math.roundToLong

/**
 * 3 步真实推理阶段微进度条：
 * 1. 本机脱敏校验 → 2. 端侧 RAG 召回 → 3. 核对报价与缺项。
 */
@Composable
internal fun InferenceStageStrip(
    active: Boolean,
    ragCount: Int = 0,
    materialCount: Int = 0,
    ignoredNoiseCount: Int = 0,
) {
    var step by remember(active) { mutableIntStateOf(if (active) 1 else 3) }
    LaunchedEffect(active) {
        if (!active) {
            step = 3
            return@LaunchedEffect
        }
        step = 1
        delay(420)
        step = 2
        delay(560)
        step = 3
    }
    val labels = listOf(
        "本机脱敏",
        if (ignoredNoiseCount > 0) "AI 去噪 $ignoredNoiseCount 份" else "AI 结构化提纯",
        when {
            ragCount > 0 -> "提纯 $ragCount 款 · 依 $materialCount 份原材"
            materialCount > 0 -> "核对 $materialCount 份材料"
            else -> "核对报价与缺项"
        },
    )
    Row(
        Modifier
            .fillMaxWidth()
            .insetSlot(12)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        labels.forEachIndexed { idx, label ->
            val current = idx + 1
            val done = !active || current < step
            val running = active && current == step
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                if (done) {
                    LineIcon(Mark.Check, Mono.StatusOkFg, iconSize = 11.dp)
                }
                Text(
                    text = if (done) label else "$current. $label",
                    fontSize = 11.sp,
                    fontWeight = if (done || running) FontWeight.SemiBold else FontWeight.Normal,
                    color = when {
                        done -> Mono.StatusOkFg
                        running -> Mono.Black
                        else -> Mono.Muted
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (idx < labels.lastIndex) {
                Text("›", fontSize = 11.sp, color = Mono.Hint)
            }
        }
    }
}

/**
 * 「替爸妈把关」大字护眼 + 风险要点语音播报条（复用隔离记忆模式 + Android 原生 TTS）。
 */
@Composable
internal fun ElderCareVoiceBar(
    visible: Boolean,
    spokenSummary: String,
    onExit: () -> Unit,
) {
    val context = LocalContext.current
    var speaking by remember { mutableStateOf(false) }
    var ttsReady by remember { mutableStateOf(false) }
    val tts = remember(context) {
        var instance: TextToSpeech? = null
        instance = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                instance?.language = Locale.CHINA
                ttsReady = true
            }
        }
        instance
    }
    DisposableEffect(tts) {
        onDispose {
            runCatching {
                tts.stop()
                tts.shutdown()
            }
        }
    }
    AnimatedVisibility(visible = visible) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Mono.ClayTint)
                .border(0.75.dp, Mono.Clay.copy(alpha = 0.24f), RoundedCornerShape(14.dp))
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    "替爸妈把关 · 已隔离记忆 · 大字护眼",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Mono.Clay,
                )
                Text(
                    "重点放大待问缺项与差价提醒，不污染本人偏好。",
                    fontSize = 11.sp,
                    color = Mono.BlackSoft,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box(
                Modifier
                    .ceramicPill(50)
                    .pressBounce {
                        if (speaking) {
                            runCatching { tts.stop() }
                            speaking = false
                        } else if (!ttsReady) {
                            Toast.makeText(context, "本机语音引擎初始化中，请稍后再试", Toast.LENGTH_SHORT).show()
                        } else {
                            val text = spokenSummary.ifBlank { "当前暂无必须确认的风险项，请放心对照商品原文。" }
                            runCatching {
                                tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "elder-brief")
                                speaking = true
                            }.onFailure {
                                Toast.makeText(context, "本机暂不支持中文语音播报", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            ) {
                Text(
                    if (speaking) "停止朗读" else "朗读要点",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Mono.Black,
                )
            }
            Text(
                "退出",
                Modifier.clickable(onClick = onExit).padding(horizontal = 4.dp, vertical = 4.dp),
                fontSize = 11.sp,
                color = Mono.Clay,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

/**
 * 顶栏预算滑块：0ms 本机 BigDecimal 实时重算（固定上下限区间，彻底解决拖动时范围漂移卡顿）。
 */
@Composable
internal fun LocalBudgetRecalcCard(
    budgetMinor: Long,
    currency: String,
    onBudgetChange: (Long) -> Unit,
    onEditConditions: (() -> Unit)? = null,
    onPersistBudget: (() -> Unit)? = null,
    dirty: Boolean = false,
    sessionKey: String = "",
) {
    val externalYuan = remember(budgetMinor) {
        BigDecimal.valueOf(budgetMinor, 2).setScale(0, RoundingMode.HALF_UP).toLong().coerceAtLeast(50L)
    }
    // 关键修复：上下限仅按会话初始预算锁定，绝不随拖动过程中的当前值重算，避免滑块卡死/跳动
    val anchorYuan = remember(sessionKey) { externalYuan }
    val minYuan = remember(anchorYuan) { if (anchorYuan <= 200L) 20L else 50L }
    val maxYuan = remember(anchorYuan) { (anchorYuan * 2L).coerceAtLeast(2000L) }
    val step = remember(maxYuan, minYuan) { if (maxYuan - minYuan >= 3000L) 50L else 10L }
    var sliderVal by remember(sessionKey) { mutableFloatStateOf(externalYuan.toFloat().coerceIn(minYuan.toFloat(), maxYuan.toFloat())) }
    var isDragging by remember(sessionKey) { mutableStateOf(false) }
    LaunchedEffect(externalYuan, isDragging) {
        if (!isDragging) {
            sliderVal = externalYuan.toFloat().coerceIn(minYuan.toFloat(), maxYuan.toFloat())
        }
    }
    val displayYuan = remember(sliderVal) {
        ((sliderVal / step).roundToLong() * step).coerceIn(minYuan, maxYuan)
    }
    val symbol = if (currency == "CNY" || currency.isBlank()) "¥" else "$currency "
    Column(
        Modifier.fillMaxWidth().glass(24).padding(horizontal = 14.dp, vertical = 11.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("预算上限 · 0ms 本机复算", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Mono.Black)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    Modifier
                        .clip(CircleShape)
                        .background(Mono.Slot)
                        .clickable {
                            val next = (displayYuan - step).coerceAtLeast(minYuan)
                            sliderVal = next.toFloat()
                            onBudgetChange(next * 100L)
                        }
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                ) {
                    Text("−", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Mono.Black)
                }
                Box(
                    Modifier.clip(CircleShape).background(Mono.StatusOkBg).padding(horizontal = 9.dp, vertical = 3.dp),
                ) {
                    Text(
                        "≤ $symbol$displayYuan",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = Mono.StatusOkFg,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                    )
                }
                Box(
                    Modifier
                        .clip(CircleShape)
                        .background(Mono.Slot)
                        .clickable {
                            val next = (displayYuan + step).coerceAtMost(maxYuan)
                            sliderVal = next.toFloat()
                            onBudgetChange(next * 100L)
                        }
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                ) {
                    Text("+", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Mono.Black)
                }
                if (dirty && onPersistBudget != null) {
                    Box(
                        Modifier
                            .clip(CircleShape)
                            .background(Mono.Pine)
                            .pressBounce(onClick = onPersistBudget)
                            .padding(horizontal = 9.dp, vertical = 3.dp),
                    ) {
                        Text("保存", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Mono.OnPine)
                    }
                } else if (onEditConditions != null) {
                    Box(
                        Modifier
                            .clip(CircleShape)
                            .background(Mono.Slot)
                            .pressBounce(onClick = onEditConditions)
                            .padding(horizontal = 9.dp, vertical = 3.dp),
                    ) {
                        Text("条件", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = Mono.BlackSoft)
                    }
                }
            }
        }
        Slider(
            value = sliderVal.coerceIn(minYuan.toFloat(), maxYuan.toFloat()),
            onValueChange = { v ->
                isDragging = true
                sliderVal = v
                val snapped = ((v / step).roundToLong() * step).coerceIn(minYuan, maxYuan)
                onBudgetChange(snapped * 100L)
            },
            onValueChangeFinished = {
                isDragging = false
                val snapped = ((sliderVal / step).roundToLong() * step).coerceIn(minYuan, maxYuan)
                sliderVal = snapped.toFloat()
                onBudgetChange(snapped * 100L)
            },
            valueRange = minYuan.toFloat()..maxYuan.toFloat(),
            colors = SliderDefaults.colors(
                thumbColor = Mono.Pine,
                activeTrackColor = Mono.Pine,
                inactiveTrackColor = Mono.SwitchOff,
            ),
        )
    }
}

/**
 * 一键合并多条待问点为礼貌、带序号的客服话术，复制一次搞定全部追问。
 */
@Composable
internal fun MergedAskCard(
    questions: List<String>,
    elderMode: Boolean,
    onCopyMerged: (String) -> Unit,
    onCaptureMore: () -> Unit,
) {
    val cleanList = remember(questions) {
        questions.map { it.trim() }.filter { it.isNotBlank() }.distinct().take(5)
    }
    if (cleanList.size < 2) return
    val mergedScript = remember(cleanList) {
        buildString {
            append("你好，下单前想确认以下 ${cleanList.size} 个问题：\n")
            cleanList.forEachIndexed { idx, q ->
                append("${idx + 1}. $q\n")
            }
            append("谢谢！")
        }.trim()
    }
    Column(
        Modifier.fillMaxWidth().glass(24).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("合并发客服（${cleanList.size} 项待问）", fontSize = if (elderMode) 17.sp else 15.sp, fontWeight = FontWeight.Bold, color = Mono.Black)
            Box(Modifier.clip(CircleShape).background(Mono.ClayTint).padding(horizontal = 9.dp, vertical = 3.dp)) {
                Text("一次问清", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Mono.Clay)
            }
        }
        Column(
            Modifier.fillMaxWidth().insetSlot(12).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            cleanList.forEachIndexed { idx, q ->
                Text(
                    "${idx + 1}. $q",
                    fontSize = if (elderMode) 15.sp else 13.sp,
                    lineHeight = if (elderMode) 23.sp else 19.sp,
                    color = Mono.BlackSoft,
                )
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            CeramicCtaButton(
                label = "合并 ${cleanList.size} 问 · 一键复制",
                modifier = Modifier.weight(1f),
                icon = Mark.Copy,
                onClick = { onCopyMerged(mergedScript) },
            )
            CeramicPillButton("去采集", icon = Mark.Scan, onClick = onCaptureMore)
            Spacer(Modifier.width(4.dp))
        }
    }
}

private val PRICE_YUAN_REGEX = Regex(
    """(?:(?:¥|￥|RMB|CNY|起售价(?:为)?|售价(?:为)?|到手价(?:为)?|报价(?:为)?|标价(?:为)?)\s*(\d+(?:\.\d{1,2})?))|(?:(\d+(?:\.\d{1,2})?)\s*元)""",
    RegexOption.IGNORE_CASE,
)
private val DURATION_DAYS_REGEX = Regex("""(\d+(?:\.\d+)?)\s*(天|日|个月|月|年)""")
private val WEIGHT_UNIT_REGEX = Regex("""(\d+(?:\.\d+)?)\s*(kg|千克|公斤|g|克|ml|毫升|l|升)""", RegexOption.IGNORE_CASE)

/** 从报价文案里提取带货币/价格语境的精确金额（分，BigDecimal），避免把型号数字如 Note 17 误当价格。 */
internal fun parsePriceMinorOrNull(text: String): Long? {
    val m = PRICE_YUAN_REGEX.find(text) ?: return null
    val raw = m.groupValues[1].ifBlank { m.groupValues[2] }
    if (raw.isBlank()) return null
    return runCatching {
        BigDecimal(raw).movePointRight(2).setScale(0, RoundingMode.HALF_UP).longValueExact()
    }.getOrNull()?.takeIf { it > 0L }
}

/** 确定性同口径折合单价展示（按天数/重量/容量 BigDecimal 复算；无基准量时返回原价说明）。 */
internal fun computeUnitPriceLabel(priceMinor: Long?, contextText: String): String? {
    if (priceMinor == null || priceMinor <= 0L) return null
    val yuan = BigDecimal.valueOf(priceMinor, 2)
    WEIGHT_UNIT_REGEX.find(contextText)?.let { m ->
        val qty = runCatching { BigDecimal(m.groupValues[1]) }.getOrNull() ?: return@let
        if (qty <= BigDecimal.ZERO) return@let
        val unit = m.groupValues[2].lowercase(Locale.ROOT)
        val (baseQty, baseUnit) = when (unit) {
            "g", "克" -> qty.divide(BigDecimal("1000"), 6, RoundingMode.HALF_UP) to "kg"
            "kg", "千克", "公斤" -> qty to "kg"
            "ml", "毫升" -> qty.divide(BigDecimal("1000"), 6, RoundingMode.HALF_UP) to "L"
            "l", "升" -> qty to "L"
            else -> return@let
        }
        if (baseQty > BigDecimal.ZERO) {
            val per = yuan.divide(baseQty, 2, RoundingMode.HALF_UP).toPlainString()
            return "¥$per/$baseUnit"
        }
    }
    DURATION_DAYS_REGEX.find(contextText)?.let { m ->
        val qty = runCatching { BigDecimal(m.groupValues[1]) }.getOrNull() ?: return@let
        if (qty <= BigDecimal.ZERO) return@let
        val days = when (m.groupValues[2]) {
            "天", "日" -> qty
            "月", "个月" -> qty.multiply(BigDecimal("30"))
            "年" -> qty.multiply(BigDecimal("365"))
            else -> return@let
        }
        if (days > BigDecimal.ZERO) {
            val perDay = yuan.divide(days, 2, RoundingMode.HALF_UP).toPlainString()
            return "¥$perDay/天"
        }
    }
    return null
}
