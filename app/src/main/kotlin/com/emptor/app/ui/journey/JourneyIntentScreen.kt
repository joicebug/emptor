package com.emptor.app.ui.journey

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.emptor.app.ui.components.BackRow
import com.emptor.app.ui.components.CalmMeta
import com.emptor.app.ui.components.CalmNote
import com.emptor.app.ui.components.CalmSection
import com.emptor.app.ui.components.EditAction
import com.emptor.app.ui.components.EditHeadline
import com.emptor.app.ui.components.EditPalette
import com.emptor.engine.api.IntentDraft

@Composable
internal fun JourneyIntentScreen(
    sessionId: String,
    sessionTitle: String,
    model: JourneyViewModel,
    onBack: () -> Unit,
    onContinue: () -> Unit = onBack,
    backLabel: String = "交易详情",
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
            currency = loaded.currency
            conditionsRaw = loaded.requiredConditions.joinToString("\n")
            useHistory = loaded.usePersonalHistory
        }
    }

    val conditions = parseConditions(conditionsRaw)
    val budgetValid = budgetRaw.isBlank() || parseMoneyToMinor(budgetRaw) != null
    val currencyValid = Regex("^[A-Za-z]{3}$").matches(currency.trim())
    val purposeValid = purpose.trim().length <= 200
    val conditionsValid = conditions.size <= 8 && conditions.all { it.length <= 60 }
    val inputValid = budgetValid && currencyValid && purposeValid && conditionsValid

    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        BackRow(backLabel, onBack)
        EditHeadline("本次需求")
        CalmMeta("交易：$sessionTitle")
        CalmNote(
            "用途与预算只服务本次对照",
            "用途、预算和必需条件只属于当前交易，不会自动变成长期偏好。是否参考个人历史可随时在本次关闭。",
        )

        if (state.sessionId != sessionId || state.loading) {
            CalmMeta("正在读取本次需求…")
            return@Column
        }
        state.readError?.let {
            CalmNote("需求读取失败", it)
            TextButton(onClick = { model.prepareIntent(sessionId, force = true) }) { Text("重新读取") }
            return@Column
        }
        if (loaded != null) {
            CalmSection("已保存的需求", "可修改后重新保存")
            intentSummary(loaded).forEach { (label, value) ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(label, modifier = Modifier.padding(top = 1.dp), fontSize = 13.sp, color = EditPalette.Subtext)
                    Text(value, fontSize = 14.sp, color = EditPalette.Ink, fontWeight = FontWeight.Medium)
                }
            }
        }

        OutlinedTextField(
            value = purpose,
            onValueChange = { purpose = it; edited = true; localError = null },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("本次用途") },
            placeholder = { Text("例如：周末学习，补基础") },
            supportingText = { Text("${purpose.trim().length}/200 字") },
            isError = !purposeValid,
            minLines = 2,
            maxLines = 4,
            enabled = !state.saving,
        )
        OutlinedTextField(
            value = budgetRaw,
            onValueChange = { budgetRaw = it; edited = true; localError = null },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("本次预算（元，选填）") },
            placeholder = { Text("例如：300") },
            supportingText = { Text(if (budgetValid) "留空表示未填；不会自动发起支付。" else "请输入非负金额，最多两位小数。") },
            isError = !budgetValid,
            singleLine = true,
            enabled = !state.saving,
        )
        OutlinedTextField(
            value = currency,
            onValueChange = { currency = it.uppercase(); edited = true; localError = null },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("币种") },
            supportingText = { Text(if (currencyValid) "3 位字母，例如 CNY" else "请输入 3 位币种字母，例如 CNY。") },
            isError = !currencyValid,
            singleLine = true,
            enabled = !state.saving,
        )
        OutlinedTextField(
            value = conditionsRaw,
            onValueChange = { conditionsRaw = it; edited = true; localError = null },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("本次必需条件（每行一条，选填）") },
            placeholder = { Text("回放期限\n能开发票") },
            supportingText = {
                Text(
                    if (!conditionsValid) "最多 8 条，每条最多 60 字。"
                    else "已识别 ${conditions.size} 条；只按本次条件核对，不会自动变成偏好。",
                )
            },
            isError = !conditionsValid,
            minLines = 3,
            maxLines = 6,
            enabled = !state.saving,
        )

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("本次参考个人历史", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = EditPalette.Ink)
                CalmMeta(
                    if (useHistory) "会带入你已授权保存的同类提醒，并在选档后做同口径历史实付对照。"
                    else "本次不展示个人偏好提醒，也不做个人历史对照；已有偏好不会被删除。",
                )
            }
            Switch(
                checked = useHistory,
                onCheckedChange = { useHistory = it; edited = true },
                enabled = !state.saving,
            )
        }

        localError?.let { CalmNote("请先核对输入", it) }
        state.error?.let { CalmNote("需求保存失败", it) }

        EditAction(
            text = if (state.saving) "正在保存…" else "保存本次需求",
            onClick = {
                if (!inputValid) {
                    localError = "请先修正标红的字段。"
                    return@EditAction
                }
                model.saveIntent(
                    sessionId,
                    IntentDraft(
                        purpose = purpose.trim(),
                        budgetMinor = budgetRaw.takeIf { it.isNotBlank() }?.let(::parseMoneyToMinor),
                        currency = currency.trim().uppercase(),
                        requiredConditions = conditions,
                        usePersonalHistory = useHistory,
                    ),
                )
            },
            modifier = Modifier.fillMaxWidth(),
            enabled = !state.saving && inputValid,
        )

        state.saved?.let { saved ->
            CalmNote("本次需求已保存", "下面去「选档」确认具体商品与档位；保存需求本身不会生成报价或订单。") {
                EditAction(
                    "去选档并查看对照",
                    onClick = onContinue,
                    modifier = Modifier.fillMaxWidth(),
                    secondary = true,
                )
            }
        }
        TextButton(onClick = onBack, enabled = !state.saving) { Text("返回$backLabel") }
    }
}
