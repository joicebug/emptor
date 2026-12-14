package com.emptor.app.ui.products

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import com.emptor.app.ui.UiStatus
import com.emptor.app.ui.components.*
import com.emptor.engine.api.Anchor

@Composable
private fun PrecautionBody(state: PrecautionState, retry: () -> Unit, content: @Composable (PrecautionReport) -> Unit) {
    when {
        !state.available -> CalmMeta("购前参数查询暂不可用，不影响已有材料核对。")
        state.data.status == UiStatus.LOADING -> {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            CalmMeta(if (state.saving) "正在更新用途与购前参数…" else "正在读取购前参数…")
        }
        state.data.status == UiStatus.ERROR -> {
            CalmNote("购前参数暂不可用", state.data.message ?: "请稍后重新读取。")
            TextButton(onClick = retry) { Text("重新读取") }
        }
        state.data.value == null || state.data.status == UiStatus.EMPTY -> {
            CalmMeta("尚未生成购前参数。添加商品材料并完成核对后，可刷新查看。")
            TextButton(onClick = retry) { Text("重新读取") }
        }
        else -> {
            state.data.value?.useCase?.let { CalmMeta("本轮结果对应的用途：${it.raw}") }
            content(requireNotNull(state.data.value))
        }
    }
}

@Composable
internal fun SessionPrecautionSection(
    sessionId: String?, state: PrecautionState, readOnly: Boolean, processing: Boolean,
    retry: () -> Unit, onSave: (PurchaseUseCase) -> Unit,
    allowInput: Boolean = true,
    onRecheck: (() -> Unit)? = null,
) {
    val report = state.data.value
    val currentUse = state.savedUseCase ?: report?.useCase
    var raw by rememberSaveable(sessionId) { mutableStateOf(currentUse?.raw.orEmpty()) }
    var tags by rememberSaveable(sessionId) { mutableStateOf(currentUse?.tags.orEmpty().joinToString("，")) }
    var edited by rememberSaveable(sessionId) { mutableStateOf(false) }
    LaunchedEffect(sessionId, currentUse) {
        if (!edited && currentUse != null) {
            raw = currentUse.raw
            tags = currentUse.tags.joinToString("，")
        }
        if (currentUse == parseUseCase(raw, tags)) edited = false
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        CalmSection("这类商品该看什么", "购前提示")
        CalmMeta("帮助你关注关键参数，不计入待确认事项，也不代表购买建议。")
        if (!readOnly && allowInput) {
            val input = parseUseCase(raw, tags)
            val editable = !state.saving
            OutlinedTextField(
                value = raw, onValueChange = { raw = it; edited = true },
                label = { Text("购买需求 / 用途") }, placeholder = { Text("例如：旅行拍视频、日常通勤") },
                minLines = 2, maxLines = 5, modifier = Modifier.fillMaxWidth(),
                enabled = editable, isError = input.raw.length > 100,
                supportingText = { Text("${input.raw.length}/100 字") },
            )
            OutlinedTextField(
                value = tags, onValueChange = { tags = it; edited = true },
                label = { Text("用途标签（可选）") }, placeholder = { Text("旅行，视频") },
                modifier = Modifier.fillMaxWidth(), enabled = editable,
                isError = input.tags.size > 5 || input.tags.any { it.length > 20 },
                supportingText = { Text("逗号分隔 · 最多 5 个，每个最多 20 字") },
            )
            val saved = currentUse ?: PurchaseUseCase("", emptyList())
            Button(
                onClick = { onSave(input) },
                enabled = state.available && editable && !processing &&
                    state.data.status != UiStatus.LOADING && validUseCase(input) && input != saved,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (state.saving) "正在保存…" else "保存用途") }
            if (!state.available) CalmMeta("当前只能填写草稿，暂不能提交用途。")
            state.saveError?.let { CalmNote("用途保存失败", it) }
            if (state.savedUseCase != null) CalmMeta("用途已保存；需重新核对材料后生成新参数。当前结果仍基于上次核对。")
            if (onRecheck != null) TextButton(onClick = onRecheck,
                enabled = !processing && !state.saving && input == saved && validUseCase(input)) { Text("重新核对并生成购前参数") }
        } else {
            report?.useCase?.let { use ->
                if (use.raw.isNotBlank()) CalmMeta("购买用途：${use.raw}")
                if (use.tags.isNotEmpty()) CalmMeta("用途标签：${use.tags.joinToString(" · ")}")
            }
        }
        PrecautionBody(state, retry) { data ->
            data.dimensions.forEach { dimension ->
                CalmNote(dimension.name, dimension.why) {
                    ParameterSourceDetails(dimension.source)
                    dimension.ask?.takeIf { it.isNotBlank() }?.let {
                        Text(it)
                        CopyQuestion(it)
                    }
                }
            }
        }
    }
}

@Composable
internal fun ProductPrecautionSection(
    state: PrecautionState, groupKey: String, materialIds: Set<String>,
    retry: () -> Unit, onAnchor: (Anchor) -> Unit,
) {
    if (groupKey == "UNGROUPED") {
        SessionPrecautionSection(state.scope?.sessionId, state, readOnly = true, processing = false,
            retry = retry, onSave = {}, allowInput = false)
        return
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        CalmSection("本品参数逐项", "购前提示")
        CalmMeta("仅展示材料记载及用途参考，不计入待确认。")
        if (state.savedUseCase != null) CalmMeta("用途已更新，当前参数仍基于上次核对。")
        PrecautionBody(state, retry) { report ->
            val group = report.groups.firstOrNull { it.groupKey == groupKey }
            if (group == null) {
                CalmMeta("本商品尚无逐项参数结果，请刷新。")
                TextButton(onClick = retry) { Text("重新读取") }
            } else {
                val dimensions = report.dimensions.associateBy { it.id }
                if (group.checks.none { it.external != null }) {
                    CalmMeta("这次没有找到与本品型号/系列对得上的规格页，别款参数没有贴进来。")
                }
                group.checks.forEach { check ->
                    val dimension = dimensions[check.dimensionId]
                    ParameterCheckCard(check, dimension?.name ?: "参数名称暂不可用", dimension?.source,
                        dimension?.ask, materialIds, onAnchor)
                }
                if (group.extras.isNotEmpty()) {
                    CalmSection("本品特有关注项")
                    group.extras.forEach { extra ->
                        ParameterCheckCard(extra, extra.name ?: "参数名称暂不可用", extra.source, null, materialIds, onAnchor)
                    }
                }
            }
        }
    }
}

@Composable
private fun ParameterCheckCard(
    check: ParameterCheck, name: String, source: ParameterSource?, ask: String?,
    materialIds: Set<String>, onAnchor: (Anchor) -> Unit,
) {
    val anchor = parameterAnchor(check, materialIds)
    val present = check.status == "PRESENT"
    CalmNote(name, parameterStatus(check.status)) {
        if (present) {
            check.actualValue?.takeIf { it.isNotBlank() }?.let { Text("材料值：$it") }
            if (anchor != null) {
                Text("原文：「${anchor.quote}」")
                TextButton(onClick = { onAnchor(anchor) }) { Text("查看材料原文") }
            } else CalmMeta("原文定位暂不可用")
        } else if (check.status == "ABSENT" || check.status == "UNVERIFIABLE") {
            CalmMeta("可补充包含该参数的商品材料，或向卖家询问。")
            ask?.takeIf { it.isNotBlank() }?.let { Text(it); CopyQuestion(it) }
        }
        check.why?.takeIf { it.isNotBlank() }?.let { CalmMeta(it) }
        check.issue?.takeIf { it.isNotBlank() }?.let { Text(it) }
        check.external?.let { external ->
            HorizontalDivider()
            Text("外部参数 · ${external.value}")
            val matchLabel = when (external.match) {
                "EXACT" -> "同型号"
                "SERIES" -> "同系列，未确认具体版本"
                else -> null
            }
            val matched = external.matchedTitle?.takeIf { it.isNotBlank() }
            if (matched != null) {
                CalmMeta("搜到的是「$matched」" + (matchLabel?.let { "（$it）" } ?: ""))
            } else {
                matchLabel?.let { CalmMeta(it) }
            }
            external.note?.takeIf { it.isNotBlank() }?.let { CalmMeta(it) }
            ParameterSourceDetails(external.source)
        }
        check.requirement?.let { requirement ->
            HorizontalDivider()
            Text("用途参考 · ${requirement.metric}")
            Text("参考要求：${requirement.requiredValue}")
            if (requirement.verdict in setOf("MEETS", "BELOW") && present)
                requirement.actualValue?.let { Text("材料实际值：$it") }
            Text(requirementLabel(requirement.verdict))
            requirement.note?.takeIf { it.isNotBlank() }?.let { CalmMeta(it) }
        }
        source?.let { ParameterSourceDetails(it) }
    }
}

@Composable
private fun ParameterSourceDetails(source: ParameterSource) {
    val handler = LocalUriHandler.current
    val context = LocalContext.current
    CalmMeta(sourceLabel(source))
    if (source.kind == "SEARCHED") {
        source.quote?.takeIf { it.isNotBlank() }?.let { CalmMeta("资料原文：「$it」") }
        CalmMeta("抓取时间：${source.fetchedAt?.takeIf { it.isNotBlank() } ?: "未提供"}")
    }
    sourceLink(source)?.let { url ->
        TextButton(onClick = {
            runCatching { handler.openUri(url) }.onFailure {
                Toast.makeText(context, "无法打开来源链接", Toast.LENGTH_SHORT).show()
            }
        }) { Text(source.title?.takeIf { it.isNotBlank() } ?: "查看来源链接") }
    }
}

@Composable
private fun CopyQuestion(question: String) {
    val context = LocalContext.current
    TextButton(onClick = {
        context.getSystemService(ClipboardManager::class.java)
            ?.setPrimaryClip(ClipData.newPlainText("购前问法", question))
        Toast.makeText(context, "已复制问法", Toast.LENGTH_SHORT).show()
    }) { Text("复制问法") }
}
