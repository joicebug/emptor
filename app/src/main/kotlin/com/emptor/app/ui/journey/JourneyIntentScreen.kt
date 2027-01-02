package com.emptor.app.ui.journey

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.emptor.app.ui.components.GlassCircleIcon
import com.emptor.app.ui.components.Mark
import com.emptor.app.ui.components.ceramicCta
import com.emptor.app.ui.components.ceramicPill
import com.emptor.app.ui.components.insetSlot
import com.emptor.app.ui.components.pressBounce
import com.emptor.app.ui.dialogue.glass
import com.emptor.app.ui.theme.Mono
import com.emptor.engine.api.IntentDraft

/**
 * 极净瓷白 · 交易条件页（彻底重构旧版冗长表单：少字、同心圆角、预算快选胶囊 + 硬条件一键标签）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun JourneyIntentScreen(
    sessionId: String,
    sessionTitle: String,
    model: JourneyViewModel,
    onBack: () -> Unit,
    onContinue: () -> Unit = onBack,
    backLabel: String = "会话",
) {
    val state by model.intentAction.collectAsState()
    LaunchedEffect(sessionId) { model.prepareIntent(sessionId) }

    var purpose by rememberSaveable(sessionId) { mutableStateOf("") }
    var budgetRaw by rememberSaveable(sessionId) { mutableStateOf("") }
    var currency by rememberSaveable(sessionId) { mutableStateOf("CNY") }
    var conditionsRaw by rememberSaveable(sessionId) { mutableStateOf("") }
    var useHistory by rememberSaveable(sessionId) { mutableStateOf(true) }
    var edited by rememberSaveable(sessionId) { mutableStateOf(false) }
    var localError by rememberSaveable(sessionId) { mutableStateOf<String?>(null) }

    val loaded = state.takeIf { it.sessionId == sessionId }?.loadedIntent
    LaunchedEffect(loaded?.updatedAt) {
        if (!edited && loaded != null) {
            purpose = loaded.purpose
            budgetRaw = formatMoneyInput(loaded.budgetMinor)
            currency = loaded.currency.ifBlank { "CNY" }
            conditionsRaw = loaded.requiredConditions.joinToString("\n")
            useHistory = loaded.usePersonalHistory
        }
    }

    val conditions = parseConditions(conditionsRaw)
    val budgetValid = budgetRaw.isBlank() || parseMoneyToMinor(budgetRaw) != null
    val inputValid = budgetValid && purpose.trim().length <= 200 && conditions.size <= 8 && conditions.all { it.length <= 60 }

    val quickBudgets = listOf("300", "500", "1500", "3000", "6000")
    val quickTags = listOf("7天无理由", "官方质保", "含运费", "回放≥30天", "独立腰托", "支持开票")

    Column(
        Modifier
            .fillMaxSize()
            .background(Mono.sky)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            GlassCircleIcon(Mark.Back, "返回$backLabel", Mono.Black, size = 38.dp, click = onBack)
            Text("交易条件", Modifier.weight(1f), fontSize = 21.sp, fontWeight = FontWeight.Bold, color = Mono.Black)
            Box(Modifier.clip(CircleShape).background(Mono.Slot).padding(horizontal = 10.dp, vertical = 4.dp)) {
                Text(if (useHistory) "本人" else "隔离记忆", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = if (useHistory) Mono.Black else Mono.Clay)
            }
        }

        if (state.sessionId != sessionId || state.loading) {
            Text("读取条件中…", color = Mono.Muted, fontSize = 13.sp, modifier = Modifier.padding(8.dp))
            return@Column
        }
        state.readError?.let {
            Column(Modifier.fillMaxWidth().glass(24).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("条件读取失败", fontWeight = FontWeight.SemiBold, color = Mono.Clay)
                Text(it, fontSize = 12.sp, color = Mono.Muted)
                TextButton(onClick = { model.prepareIntent(sessionId, force = true) }) { Text("重试") }
            }
            return@Column
        }

        // 卡 1：预算上限 + 快选胶囊 + 个人记忆隔离 Switch
        Column(Modifier.fillMaxWidth().glass(24).padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("预算上限（元）", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Mono.Black)
            Row(
                Modifier.fillMaxWidth().insetSlot(12).padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("¥", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Mono.Black)
                BasicTextField(
                    value = budgetRaw,
                    onValueChange = { budgetRaw = it.filter { ch -> ch.isDigit() || ch == '.' }.take(10); edited = true; localError = null },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    cursorBrush = SolidColor(Mono.Pine),
                    textStyle = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Mono.Black, fontFeatureSettings = "tnum"),
                    decorationBox = { inner ->
                        Box {
                            if (budgetRaw.isBlank()) Text("不限预算", fontSize = 16.sp, color = Mono.Hint)
                            inner()
                        }
                    },
                )
                if (budgetRaw.isNotBlank()) {
                    Text("清空", Modifier.clickable { budgetRaw = ""; edited = true }, fontSize = 12.sp, color = Mono.Muted)
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                quickBudgets.forEach { preset ->
                    val on = budgetRaw == preset
                    Box(
                        Modifier
                            .clip(CircleShape)
                            .background(if (on) Mono.Pine else Mono.Slot)
                            .pressBounce { budgetRaw = preset; edited = true; localError = null }
                            .padding(horizontal = 11.dp, vertical = 5.dp),
                    ) {
                        Text(
                            "¥$preset",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (on) Mono.OnPine else Mono.BlackSoft,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                        )
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().insetSlot(12).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("参考本人历史记忆", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Mono.Black)
                    Text(if (useHistory) "带入同类防坑提醒" else "替他人买 · 隔离个人偏好", fontSize = 11.sp, color = Mono.Muted)
                }
                Switch(
                    checked = useHistory,
                    onCheckedChange = { useHistory = it; edited = true },
                    enabled = !state.saving,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Mono.OnPine,
                        checkedTrackColor = Mono.Pine,
                        uncheckedThumbColor = Mono.SwitchKnob,
                        uncheckedTrackColor = Mono.SwitchOff,
                        uncheckedBorderColor = Mono.SwitchOff,
                    ),
                )
            }
        }

        // 卡 2：用途与必看硬条件（点标签即添加，告别大段说明）
        Column(Modifier.fillMaxWidth().glass(24).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("核心用途", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Mono.Black)
            Box(Modifier.fillMaxWidth().insetSlot(12).padding(horizontal = 12.dp, vertical = 10.dp)) {
                BasicTextField(
                    value = purpose,
                    onValueChange = { purpose = it.take(200); edited = true; localError = null },
                    modifier = Modifier.fillMaxWidth(),
                    cursorBrush = SolidColor(Mono.Pine),
                    textStyle = TextStyle(fontSize = 14.sp, color = Mono.Black, lineHeight = 20.sp),
                    decorationBox = { inner ->
                        Box {
                            if (purpose.isBlank()) Text("如：久坐办公 / 周末上课", fontSize = 14.sp, color = Mono.Hint)
                            inner()
                        }
                    },
                )
            }
            Text("硬性条件（每行一条）", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Mono.Black)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                quickTags.forEach { tag ->
                    val added = tag in conditions
                    Box(
                        Modifier
                            .clip(CircleShape)
                            .background(if (added) Mono.StatusOkBg else Mono.Slot)
                            .pressBounce {
                                val next = if (added) conditions - tag else (conditions + tag).take(8)
                                conditionsRaw = next.joinToString("\n")
                                edited = true
                            }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    ) {
                        Text(
                            if (added) "✓ $tag" else "+ $tag",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (added) Mono.StatusOkFg else Mono.BlackSoft,
                        )
                    }
                }
            }
            Box(Modifier.fillMaxWidth().heightIn(min = 72.dp).insetSlot(12).padding(horizontal = 12.dp, vertical = 10.dp)) {
                BasicTextField(
                    value = conditionsRaw,
                    onValueChange = { conditionsRaw = it; edited = true; localError = null },
                    modifier = Modifier.fillMaxWidth(),
                    cursorBrush = SolidColor(Mono.Pine),
                    textStyle = TextStyle(fontSize = 13.sp, color = Mono.Black, lineHeight = 20.sp),
                    decorationBox = { inner ->
                        Box {
                            if (conditionsRaw.isBlank()) Text("点上方标签或手动输入…", fontSize = 13.sp, color = Mono.Hint)
                            inner()
                        }
                    },
                )
            }
        }

        localError?.let { Text(it, color = Mono.Clay, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 4.dp)) }
        state.error?.let { Text(it, color = Mono.Clay, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 4.dp)) }

        // 唯一极简炭黑主钮
        Box(
            Modifier
                .fillMaxWidth()
                .then(if (!state.saving && inputValid) Modifier.ceramicCta(50) else Modifier.clip(CircleShape).background(Mono.Subtle))
                .pressBounce(enabled = !state.saving && inputValid) {
                    if (!inputValid) {
                        localError = "请检查预算金额格式"
                        return@pressBounce
                    }
                    model.saveIntent(
                        sessionId,
                        IntentDraft(
                            purpose = purpose.trim(),
                            budgetMinor = budgetRaw.takeIf { it.isNotBlank() }?.let(::parseMoneyToMinor),
                            currency = currency.trim().uppercase().ifBlank { "CNY" },
                            requiredConditions = conditions,
                            usePersonalHistory = useHistory,
                        ),
                    )
                }
                .padding(vertical = 13.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                if (state.saving) "保存中…" else "保存条件",
                color = if (!state.saving && inputValid) Mono.OnPine else Mono.Hint,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }

        if (state.saved != null) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .ceramicPill(50)
                    .pressBounce(onClick = onContinue)
                    .padding(vertical = 11.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("已保存 · 返回会话查看对照", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Mono.StatusOkFg)
            }
        }
    }
}
