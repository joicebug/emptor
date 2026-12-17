package com.emptor.app.ui.products

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.emptor.app.ui.UiStatus
import com.emptor.app.ui.components.*
import com.emptor.engine.api.Anchor

@Composable
private fun PrecautionBody(
    state: PrecautionState, retry: () -> Unit, showUseCase: Boolean = true,
    content: @Composable (PrecautionReport) -> Unit,
) {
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
            // 会话页自己显示用途，这里再印一遍就是重复堆叠；商品页没有用途 UI，才由这行负责。
            if (showUseCase) state.data.value?.useCase?.let { CalmMeta("本轮结果对应的用途：${it.raw}") }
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
    var editing by rememberSaveable(sessionId) { mutableStateOf(false) }
    var pendingSave by rememberSaveable(sessionId) { mutableStateOf(false) }
    LaunchedEffect(sessionId, currentUse) {
        if (!edited && currentUse != null) {
            raw = currentUse.raw
            tags = currentUse.tags.joinToString("，")
        }
        if (currentUse == parseUseCase(raw, tags)) edited = false
    }
    // 面板收起的时机是「这次保存已经落定」，不是输入框内容变化。
    LaunchedEffect(pendingSave, state.saving) {
        if (pendingSave && !state.saving) { pendingSave = false; editing = false }
    }
    val saved = currentUse ?: PurchaseUseCase("", emptyList())
    val input = parseUseCase(raw, tags)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        CalmSection("这类商品该看什么", "购前提示")
        CalmMeta("帮助你关注关键参数，不计入待确认事项，也不代表购买建议。")
        if (!readOnly && allowInput) {
            if (saved.raw.isNotBlank() && !editing) {
                CalmMeta("购买用途：${saved.raw}")
                if (saved.tags.isNotEmpty()) CalmMeta("用途标签：${saved.tags.joinToString(" · ")}")
                EditAction(
                    "修改用途与购前参数", { editing = true }, Modifier.fillMaxWidth(),
                    enabled = state.available && !state.saving && !processing, secondary = true,
                )
            } else {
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
                Button(
                    onClick = { onSave(input); pendingSave = true },
                    enabled = state.available && editable && !processing &&
                        state.data.status != UiStatus.LOADING && validUseCase(input) && input != saved,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(if (state.saving) "正在保存…" else "保存用途") }
                if (saved.raw.isNotBlank()) EditAction(
                    "取消修改",
                    { raw = saved.raw; tags = saved.tags.joinToString("，"); edited = false; editing = false },
                    Modifier.fillMaxWidth(), secondary = true,
                )
            }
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
        PrecautionBody(state, retry, showUseCase = false) { data ->
            SessionParameterList(data, sectionKey = "session-precaution-${sessionId.orEmpty()}")
        }
    }
}

/** 会话级：一行摘要 → 可折叠参数卡 → 按网址归并去重后的「联网补充信息」。 */
@Composable
private fun SessionParameterList(report: PrecautionReport, sectionKey: String) {
    val dimensions = report.dimensions
    val sources = externalSources(dimensions.map { it.name to it.source })
    val open = rememberOpenSources(sectionKey)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        CalmMeta(sourceSummary(sources, dimensions.count { !hasExternalSource(it.source) }))
        dimensions.forEach { dimension ->
            key(sectionKey, dimension.id) {
                var expanded by rememberSaveable(sectionKey, dimension.id) { mutableStateOf(false) }
                CollapsibleParameterCard(
                    title = dimension.name,
                    summary = dimension.why,
                    badgeLabel = sourceBadge(dimension.source),
                    badgeVerification = verificationOf(dimension.source),
                    expanded = expanded,
                    onToggle = { expanded = !expanded },
                ) {
                    dimension.ask?.takeIf { it.isNotBlank() }?.let { ask ->
                        HorizontalDivider()
                        CalmMeta("可以这样问卖家")
                        StrongText(ask)
                        CopyQuestion(ask)
                    }
                    SourceReference(dimension.source, null, sources, open)
                }
            }
        }
        ExternalSourceList(sources, open, "$sectionKey-sources", showCounts = false)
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
                ProductParameterList(report, group, materialIds, onAnchor)
            }
        }
    }
}

/** 商品级：数量摘要与偏差摘要先行，逐项默认折叠，外部出处只在末尾按来源出现一次。 */
@Composable
private fun ProductParameterList(
    report: PrecautionReport, group: ProductParameterChecks, materialIds: Set<String>, onAnchor: (Anchor) -> Unit,
) {
    val dimensions = report.dimensions.associateBy { it.id }
    val sources = productSources(report, group)
    val open = rememberOpenSources("product-precaution-${group.groupKey}")
    val allChecks = group.checks + group.extras
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        MetricStrip(
            listOf(
                "材料已写" to group.checks.count { it.status == "PRESENT" }.toString(),
                "材料没写" to group.checks.count { it.status == "ABSENT" }.toString(),
                "外部标称" to group.checks.count { it.external != null }.toString(),
            )
        )
        CalmMeta(productVerdictSummary(allChecks))
        if (group.checks.none { it.external != null }) {
            CalmMeta("这次没有找到与本品型号/系列对得上的规格页，别款参数没有贴进来。")
        }
        group.checks.forEachIndexed { index, check ->
            key(group.groupKey, index) {
                val dimension = dimensions[check.dimensionId]
                ParameterCheckCard(
                    check, dimension?.name ?: "参数名称暂不可用", dimension?.source, dimension?.ask,
                    materialIds, onAnchor, sources, open,
                )
            }
        }
        if (group.extras.isNotEmpty()) {
            CalmSection("本品特有关注项")
            group.extras.forEachIndexed { index, extra ->
                key(group.groupKey, "extra-$index") {
                    ParameterCheckCard(
                        extra, extra.name ?: "参数名称暂不可用", extra.source, null,
                        materialIds, onAnchor, sources, open,
                    )
                }
            }
        }
        ExternalSourceList(sources, open, "product-precaution-${group.groupKey}-sources", showCounts = true)
    }
}

@Composable
private fun ParameterCheckCard(
    check: ParameterCheck, name: String, source: ParameterSource?, ask: String?,
    materialIds: Set<String>, onAnchor: (Anchor) -> Unit,
    sources: List<ExternalSource>, open: OpenSources,
) {
    val anchor = parameterAnchor(check, materialIds)
    val present = check.status == "PRESENT"
    val requirement = check.requirement
    val below = requirement?.verdict == "BELOW"
    val external = check.external
    // 材料没写或低于参考要求的项默认展开，其余先折叠，避免逐条堆满屏幕。
    var expanded by rememberSaveable(name, check.status, check.dimensionId) {
        mutableStateOf(!present || below)
    }
    // 徽章说的是「这条数值从哪来」：有外部标称时以外部出处为准，没有才回到参数清单来源。
    val referenceSource = external?.source ?: source
    val matchNote = external?.let { externalMatchShort(it.match) ?: "未确认型号" }
    val warnLabel = when {
        below -> "低于参考要求"
        external?.match == "SERIES" -> externalMatchShort("SERIES")
        else -> null
    }
    CollapsibleParameterCard(
        title = name,
        summary = checkSummary(check, matchNote != warnLabel),
        badgeLabel = referenceSource?.let { sourceBadge(it) },
        badgeVerification = referenceSource?.let { verificationOf(it) } ?: SOURCE_NONE,
        warnLabel = warnLabel,
        expanded = expanded,
        onToggle = { expanded = !expanded },
    ) {
        if (present) {
            if (anchor != null) {
                HorizontalDivider()
                SoftText("原文：「${anchor.quote}」")
                EditAction("查看材料原文", { onAnchor(anchor) }, Modifier.fillMaxWidth(), secondary = true)
            } else CalmMeta("原文定位暂不可用")
        } else {
            // 给了现成问法就别再补一句通用提示，两张卡说的是同一件事。
            if (ask.isNullOrBlank()) CalmMeta("可补充包含该参数的商品材料，或向卖家询问。")
            ask?.takeIf { it.isNotBlank() }?.let {
                CalmMeta("可以这样问卖家")
                StrongText(it)
                CopyQuestion(it)
            }
        }
        check.why?.takeIf { it.isNotBlank() }?.let { CalmMeta(it) }
        check.issue?.takeIf { it.isNotBlank() }?.let { StrongText(it) }
        external?.let {
            ExternalValueBlock(it, sources, open)
            // 外部标称与参数清单指向同一页时不再贴第二遍。
            val externalUrl = sourceLink(it.source)
            if (source != null && sourceLink(source) != null && sourceLink(source) != externalUrl) {
                SourceReference(source, "参数清单出处", sources, open)
            }
        } ?: SourceReference(source, null, sources, open)
        requirement?.let { detail ->
            HorizontalDivider()
            CalmMeta("用途参考 · ${detail.metric}")
            StrongText("参考要求：${detail.requiredValue}")
            if (detail.verdict in setOf("MEETS", "BELOW") && present)
                detail.actualValue?.let { SoftText("材料实际值：$it") }
            StrongText(requirementLabel(detail.verdict), fontWeight = FontWeight.SemiBold)
            detail.note?.takeIf { it.isNotBlank() }?.let { CalmMeta(it) }
        }
    }
}

/** 联网搜到的外部标称：数值、认到的商品、核验状态与出处网址一起给出。 */
@Composable
private fun ExternalValueBlock(external: ParameterExternal, sources: List<ExternalSource>, open: OpenSources) {
    HorizontalDivider()
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        StrongText("外部标称 · ${external.value}", fontWeight = FontWeight.SemiBold)
        externalMatchLabel(external.match)?.let { label ->
            EditChip(label, if (external.match == "EXACT") EditPalette.Mint else EditPalette.Butter,
                if (external.match == "EXACT") EditPalette.Forest else EditPalette.Ink)
        }
    }
    external.matchedTitle?.takeIf { it.isNotBlank() }?.let { CalmMeta("搜到的是「$it」") }
    external.note?.takeIf { it.isNotBlank() }?.let { CalmMeta(it) }
    SourceReference(external.source, null, sources, open)
}

/** 折叠卡：折叠态只有标题＋徽章＋两行摘要，展开才出原文、参考值与出处细节。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CollapsibleParameterCard(
    title: String,
    summary: String,
    badgeLabel: String?,
    badgeVerification: String,
    warnLabel: String? = null,
    expanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    EditCard(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                .clickable(role = Role.Button, onClick = onToggle).padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                // 标题占位不拉伸，徽章跟在后面同行；宽度不够时 FlowRow 自己换行，不裁切。
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(title, Modifier.weight(1f, fill = false), color = EditPalette.Ink,
                        fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        badgeLabel?.let { VerificationBadge(it, badgeVerification) }
                        warnLabel?.let { EditChip(it, EditPalette.Butter, EditPalette.Ink) }
                    }
                }
                Text(
                    summary.trimEnd('。', '！', '；') + " · " + if (expanded) "收起" else "展开",
                    color = EditPalette.Subtext, fontSize = 14.sp, lineHeight = 21.sp,
                    maxLines = if (expanded) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis,
                )
            }
            StudioGlyph("chevron", Modifier.size(18.dp).rotate(if (expanded) 90f else 0f), EditPalette.Subtext)
        }
        if (expanded) content()
    }
}

/** 每条外部参数自带的出处行：网址直接可点可复制，细节交给末尾归并后的来源卡。 */
@Composable
private fun SourceReference(
    source: ParameterSource?, label: String?, sources: List<ExternalSource>, open: OpenSources,
) {
    if (source == null) return
    label?.let { CalmMeta(it) }
    val url = sourceLink(source)
    if (url == null) {
        CalmMeta(if (verificationOf(source) == SOURCE_NONE) "本项没有外部出处网址（模型常识或来源未记录）。"
            else "本项的出处网址打不开，按未核验处理。")
        return
    }
    ExternalSourceLink(url)
    val index = sources.indexOfFirst { it.key == normalizeSourceUrl(url) }
    if (index >= 0) TextButton(onClick = { open.toggle(index) }) {
        Text(if (open.isOpen(index)) "收起来源详情" else "查看来源详情")
    }
}

/** 联网补充信息：摘要先行、来源已按网址归并去重、资料原文与抓取时间折叠在卡内。 */
@Composable
private fun ExternalSourceList(
    sources: List<ExternalSource>, open: OpenSources, rulesKey: String, showCounts: Boolean,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (sources.isEmpty()) {
            CalmMeta("本次没有联网补充的外部资料，上面各项来自材料本身或模型常识。")
            return@Column
        }
        CalmSection("联网补充信息")
        val verified = sources.count { it.verification == SOURCE_VERIFIED }
        // 顶部摘要已经报过来源计数的页面（会话页）不再报第二遍，商品页顶部只报了参数计数。
        val counts = if (showCounts) "共 ${sources.size} 个来源 · 已核验 $verified · 未核验 ${sources.size - verified}。" else ""
        CalmMeta("${counts}已核验＝抓到了资料原文和网址；未核验＝只有网址，内容还没逐字核对。")
        var rulesOpen by rememberSaveable(rulesKey) { mutableStateOf(false) }
        TextButton(onClick = { rulesOpen = !rulesOpen }) {
            Text(if (rulesOpen) "收起说明" else "这些状态怎么来的")
        }
        if (rulesOpen) CalmMeta(
            "这里不联网复抓，网址能否打开以点开为准；来源卡是这条网址的整体状态，每条参数以自己的参数行为准。"
        )
        val allOpen = sources.indices.all { open.isOpen(it) }
        EditAction(
            if (allOpen) "收起全部来源详情" else "展开全部来源详情",
            { open.setAll(!allOpen, sources.size) }, Modifier.fillMaxWidth(), secondary = true,
        )
        sources.forEachIndexed { index, source ->
            key(source.key) { SourceDetailCard(index, source, open.isOpen(index), { open.toggle(index) }) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SourceDetailCard(index: Int, source: ExternalSource, expanded: Boolean, onToggle: () -> Unit) {
    EditCard(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                .clickable(role = Role.Button, onClick = onToggle).padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                CalmMeta("来源 ${index + 1} · 覆盖 ${source.params.size} 项")
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        source.title ?: sourceHost(source.url) ?: "外部资料",
                        Modifier.weight(1f, fill = false),
                        color = EditPalette.Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        VerificationBadge(externalSourceBadge(source), source.verification)
                    }
                }
            }
            StudioGlyph("chevron", Modifier.size(18.dp).rotate(if (expanded) 90f else 0f), EditPalette.Subtext)
        }
        // 折叠态也必须看见网址本身；打不开的网址按原文展示，不给假按钮。
        val url = source.url
        when {
            url != null && source.verification != SOURCE_INVALID -> ExternalSourceLink(url)
            url != null -> SoftText("出处网址打不开：$url")
            else -> CalmMeta("这条来源没有可用出处网址，按未核验处理。")
        }
        if (expanded) {
            HorizontalDivider()
            if (source.quotes.isEmpty()) CalmMeta("未记录资料原文片段。")
            source.quotes.forEach { SoftText("资料原文：「$it」") }
            CalmMeta("抓取时间：${formatFetchedAt(source.fetchedAt) ?: "未提供"}")
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                source.params.forEach { EditChip(paramRefLabel(it), EditPalette.Sky, EditPalette.Ink) }
            }
        }
    }
}

@Composable
private fun StrongText(text: String, fontWeight: FontWeight = FontWeight.Normal) {
    Text(text, color = EditPalette.Ink, fontSize = 15.sp, lineHeight = 22.sp, fontWeight = fontWeight)
}

@Composable
private fun SoftText(text: String, color: Color = EditPalette.Subtext) {
    Text(text, color = color, fontSize = 14.sp, lineHeight = 21.sp)
}

@Composable
private fun CopyQuestion(question: String) {
    val context = LocalContext.current
    TextButton(onClick = { copyToClipboard(context, "购前问法", question, "已复制问法") }) { Text("复制问法") }
}

private fun checkSummary(check: ParameterCheck, showMatchNote: Boolean): String = buildString {
    append(parameterStatus(check.status))
    check.actualValue?.takeIf { it.isNotBlank() }?.let { append(" · 材料值：$it") }
    check.external?.let {
        append(" · 外部标称：${it.value}")
        // 徽章上已经写了「同系列待确认」，摘要里不再重复第三遍。
        if (showMatchNote) append("（${externalMatchShort(it.match) ?: "未确认型号"}）")
    }
}

/** 来源详情展开态：只存卡片序号，跨配置变更可保存，总按钮与单卡共用一份。 */
private class OpenSources(private val state: MutableState<String>) {
    private val indexes: Set<Int> get() = state.value.split(',').mapNotNull { it.trim().toIntOrNull() }.toSet()
    fun isOpen(index: Int): Boolean = index in indexes
    fun toggle(index: Int) {
        val current = indexes
        state.value = (if (index in current) current - index else current + index).sorted().joinToString(",")
    }
    fun setAll(all: Boolean, size: Int) {
        state.value = if (all) List(size) { it }.joinToString(",") else ""
    }
}

@Composable
private fun rememberOpenSources(sectionKey: String): OpenSources {
    val state = rememberSaveable(sectionKey) { mutableStateOf("") }
    return remember(state) { OpenSources(state) }
}
