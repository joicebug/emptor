package com.emptor.app.ui.products

import com.emptor.app.ui.components.displayMaterialText
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.emptor.app.ui.DataState
import com.emptor.app.ui.analysisHeadline
import com.emptor.app.ui.dialogue.glass
import com.emptor.app.ui.theme.Mono
import com.emptor.engine.api.JobStatus
import com.emptor.app.ui.UiStatus
import com.emptor.app.ui.components.*
import com.emptor.app.ui.theme.severityLabel
import com.emptor.engine.api.Anchor
import com.emptor.engine.api.AnchorImage
import com.emptor.engine.api.ConfirmPoint
import com.emptor.engine.api.MaterialInfo
import com.emptor.engine.api.ProductGroup
import com.emptor.engine.api.AnalysisPhase

/**
 * UI-only inputs: counts and identities must be supplied by D's real listGroups response.
 * Not an EngineApi or substitute for grouping.
 */
internal data class GroupDirectoryRow(
    val key: String,
    val title: String,
    val materialCount: Int,
    val pendingCount: Int,
) {
    val ungrouped: Boolean get() = key == "UNGROUPED"
}

internal fun orderedGroupRows(rows: List<GroupDirectoryRow>): List<GroupDirectoryRow> =
    rows.sortedWith(compareBy<GroupDirectoryRow> { it.ungrouped }.thenBy { it.title })

internal fun comparableGroupCount(rows: List<GroupDirectoryRow>): Int =
    rows.filter { !it.ungrouped && it.materialCount > 0 }.map { it.key }.distinct().size

internal fun canCompareGroups(rows: List<GroupDirectoryRow>): Boolean = comparableGroupCount(rows) >= 2

internal fun comparisonUnavailableText(rows: List<GroupDirectoryRow>): String {
    val count = comparableGroupCount(rows)
    val ungrouped = rows.filter { it.ungrouped }.sumOf { it.materialCount }
    return "已归类 $count 个商品，横向对照至少需要两个。" +
        if (ungrouped > 0) "另有 $ungrouped 份未归类材料，请检查原文并明确商品归属。" else "请补充另一件商品的材料并核对。"
}

internal fun groupRows(data: DataState<List<ProductGroup>>): DataState<List<GroupDirectoryRow>> =
    DataState(
        data.status,
        data.value?.filterNot { it.groupKey != "UNGROUPED" && isJunkProductTitle(it.title) }
            ?.map { GroupDirectoryRow(it.groupKey, displayMaterialText(it.title).ifBlank { it.title }, it.materialCount, it.pendingCount) },
        data.message,
    )

internal fun materialGroupKey(key: String?): String = key?.takeIf { it.isNotBlank() } ?: "UNGROUPED"
internal fun groupMaterials(key: String, rows: List<MaterialInfo>) =
    rows.filter { it.state != "DELETED" && materialGroupKey(it.groupKey) == key }
internal fun groupPoints(key: String, rows: List<ConfirmPoint>, materials: List<MaterialInfo>): List<ConfirmPoint> {
    val ids = materials.map { it.materialId }.toSet()
    // 未归类组以前一律返回空，导致「锚点全在未归类材料上」的确认点在界面上无处可看
    // （P80：这类点标记 scope=UNGROUPED，跨商品比较需人工复核，不能直接藏掉）。
    if (key == "UNGROUPED") {
        // 自己筛一遍未归类材料：调用方可能把全部材料传进来，不能靠它已经筛过。
        val ungroupedIds = materials
            .filter { it.state != "DELETED" && materialGroupKey(it.groupKey) == key }
            .map { it.materialId }.toSet()
        return rows.filter { p ->
            p.groupKey.isNullOrEmpty() && p.anchors.isNotEmpty() && p.anchors.all { it.materialId in ungroupedIds }
        }
    }
    return rows.filter { it.groupKey == key && it.anchors.all { a -> a.materialId in ids } }
}

@Composable
internal fun ProductDirectory(
    title: String,
    groups: DataState<List<GroupDirectoryRow>>,
    historical: Boolean,
    onBack: () -> Unit,
    onCapture: () -> Unit,
    onComparison: () -> Unit,
    onGroup: (String) -> Unit,
    onRetry: () -> Unit,
    onDialogue: () -> Unit,
    onEnd: () -> Unit,
    onDelete: () -> Unit = {},
    processing: Boolean = false,
    changing: Boolean = false,
    notice: String? = null,
    pendingShareCount: Int = 0,
    headline: String? = null,
    sessionId: String? = null,
    leads: DataState<List<com.emptor.engine.api.UnverifiedLead>> = DataState(UiStatus.EMPTY),
    onLeadAnchor: (Anchor) -> Unit = {},
    roundLines: List<String> = emptyList(),
    precaution: PrecautionState = PrecautionState(),
    onRetryPrecaution: () -> Unit = {},
    onSaveUseCase: (PurchaseUseCase) -> Unit = {},
    onRecheckPrecaution: (() -> Unit)? = null,
    onJourney: () -> Unit = {},
) {
    var confirmEnd by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    var confirmDelete by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    if (confirmEnd) androidx.compose.material3.AlertDialog(onDismissRequest={confirmEnd=false}, title={Text("结束本次交易？")}, text={Text("结束后保留材料与记录，不再接收新材料。")}, confirmButton={TextButton(onClick={confirmEnd=false; onEnd()}){Text("结束交易")}}, dismissButton={TextButton(onClick={confirmEnd=false}){Text("取消")}})
    if (confirmDelete) androidx.compose.material3.AlertDialog(onDismissRequest={confirmDelete=false}, title={Text("删除这笔交易？")}, text={Text("交易会从目录消失；材料原文、核对记录与报告会一起从本机删除，无法恢复。")}, confirmButton={TextButton(onClick={confirmDelete=false; onDelete()}){Text("删除交易")}}, dismissButton={TextButton(onClick={confirmDelete=false}){Text("取消")}})
    LazyColumn(contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) { Box(Modifier.weight(1f)) { BackRow("交易目录",onBack) }; RefreshIcon(onRetry) } }
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                EditHeadline(title, Modifier.weight(1f))
                if (!historical) TextButton(onClick = onCapture, enabled=!changing, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("开始监听")
                }
            }
            if (historical) CalmMeta("历史交易 · 只读")
            headline?.let { CalmMeta(it) }
            roundLines.forEach { CalmMeta(it) }
        }
        val rows = orderedGroupRows(groups.value.orEmpty())
        val real = rows.filter { !it.ungrouped && it.materialCount > 0 }
        if (groups.value != null) {
            item { MetricStrip(listOf("商品" to real.size.toString(),"材料" to rows.sumOf { it.materialCount }.toString(),"待确认" to rows.sumOf { it.pendingCount }.toString())) }
            item {
                if (groups.status == UiStatus.READY && !processing && canCompareGroups(rows)) {
                    ArtActionCard("横向对照", "${comparableGroupCount(rows)} 个商品 · 六维并列", EvidenceMotif.COMPARE, onComparison)
                } else {
                    VisualBanner("横向对照", if (processing || groups.status == UiStatus.LOADING) "正在核对商品归属，请稍候刷新结果。"
                        else if (groups.status == UiStatus.ERROR) "商品归属尚未读取成功，请重试。"
                        else comparisonUnavailableText(rows), EvidenceMotif.COMPARE)
                    if (groups.status == UiStatus.READY && !processing && rows.any { it.ungrouped && it.materialCount > 0 })
                        TextButton(onClick = { onGroup("UNGROUPED") }) { Text("查看未归类材料") }
                }
            }
        }
        if (processing || groups.status == UiStatus.LOADING) item { CalmMeta("正在辨认商品…") }
        if (groups.status == UiStatus.ERROR) item {
            CalmNote("无法读取商品目录", groups.message ?: "请重新读取")
            EditAction("重试", onRetry, Modifier.fillMaxWidth())
        }
        items(rows, key = { it.key }) { row ->
            if (row.ungrouped) CalmRow("未归类", "${row.materialCount} 份材料 · ${row.pendingCount} 件待确认 · 不参与同组核对", { onGroup(row.key) }, leading = "▧")
            else CalmRow(row.title, "${row.materialCount} 份材料 · ${row.pendingCount} 件待确认", { onGroup(row.key) }, leading = "▤")
        }
        item(key = "session-precaution") {
            SessionPrecautionSection(sessionId, precaution, readOnly = historical, processing || changing,
                onRetryPrecaution, onSaveUseCase, onRecheck = onRecheckPrecaution.takeIf { rows.any { it.materialCount > 0 } })
        }
        item { UnverifiedLeadsSection(sessionId, leads, onLeadAnchor, onRetry) }
        notice?.let { item { CalmMeta(it) } }
        item { ArtActionCard(if(historical) "查看材料与核对记录" else "材料与核对",if(!historical && pendingShareCount>0) "${pendingShareCount} 份待提交 · 请确认后提交" else "添加材料、查看原文与真实核对进度",EvidenceMotif.DIALOG,onDialogue) }
        item { ArtActionCard("选档与对照", "需求 → 档位 → 对照 → 已购 → 履约提醒", EvidenceMotif.COMPARE, onJourney) }
        if (groups.status in listOf(UiStatus.EMPTY,UiStatus.READY) && rows.isEmpty()) item { DirectoryEmpty("暂无商品","添加材料后由系统分组。",EvidenceMotif.PACKAGE) }
        if (!historical) item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                TextButton(onClick={confirmEnd=true},enabled=!changing && !processing){Text("结束交易")}
                TextButton(onClick={confirmDelete=true},enabled=!changing && !processing){Text("删除交易")}
            }
        }
    }
}

/** All points/materials must have been scoped by D before reaching this component. */
@Composable
internal fun ProductDetail(
    group: GroupDirectoryRow,
    points: List<ConfirmPoint>,
    materials: List<MaterialInfo>,
    historical: Boolean,
    onBack: () -> Unit,
    onCaptureOne: () -> Unit,
    captureInProgress: Boolean,
    onCancelCapture: (() -> Unit)?,
    captureNotice: String?,
    onCaptureSettings: () -> Unit,
    onPoint: (String) -> Unit,
    onMaterial: (MaterialInfo) -> Unit,
    onChangeGroup: (MaterialInfo) -> Unit,
    onAnchor: (Anchor) -> Unit,
    materialsStatus: UiStatus = UiStatus.READY,
    pointsStatus: UiStatus = UiStatus.READY,
    processing: Boolean = false,
    onRetry: () -> Unit = {},
    onRecheck: (() -> Unit)? = null,
    notice: String? = null,
    analysisPhase: AnalysisPhase? = null,
    analysisJob: JobStatus? = null,
    groupSummary: DataState<ComparisonColumn> = DataState(UiStatus.EMPTY),
    onRetrySummary: () -> Unit = {},
    onRename: ((String) -> Unit)? = null,
    sessionId: String? = null,
    readText: suspend (String,String) -> DataState<String> = { _,_ -> DataState(UiStatus.EMPTY) },
    readImage: suspend (String,String) -> DataState<AnchorImage> = { _,_ -> DataState(UiStatus.EMPTY) },
    onSupplementText: (String) -> Unit = {},
    onSupplementImages: (List<String>) -> Unit = {},
    precaution: PrecautionState = PrecautionState(),
    onRetryPrecaution: () -> Unit = {},
) {
    var supplementing by remember { mutableStateOf(false) }
    var supplementNote by remember { mutableStateOf("") }
    val pickSupplementImages = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isNotEmpty()) { onSupplementImages(uris.map { it.toString() }); supplementing = false }
    }
    if (supplementing) AlertDialog(
        onDismissRequest = { supplementing = false },
        title = { Text("补充材料 · " + group.title) },
        text = {
            Column {
                OutlinedTextField(
                    value = supplementNote, onValueChange = { supplementNote = it }, minLines = 3,
                    label = { Text("要补充的内容（用户说明，不当作卖家原话）") },
                )
                CalmMeta("这段会作为「用户说明」提交，只用于核对，不会被当成卖家的承诺。")
                TextButton(onClick = { pickSupplementImages.launch("image/*") }) { Text("选图片补充") }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val note = supplementNote.trim()
                    if (note.isNotEmpty()) { onSupplementText(note); supplementing = false }
                },
                enabled = supplementNote.isNotBlank(),
            ) { Text("提交") }
        },
        dismissButton = { TextButton(onClick = { supplementing = false }) { Text("取消") } },
    )
    val pending = points.filter { it.status == "PENDING" }
    var renaming by androidx.compose.runtime.remember(group.key) { androidx.compose.runtime.mutableStateOf(false) }
    var draft by androidx.compose.runtime.remember(group.key, group.title) { androidx.compose.runtime.mutableStateOf(group.title) }
    if (renaming && onRename != null) androidx.compose.material3.AlertDialog(
        onDismissRequest = { renaming = false },
        title = { Text("改组名") },
        text = {
            Column {
                androidx.compose.material3.OutlinedTextField(
                    value = draft, onValueChange = { draft = it.take(24) }, singleLine = true,
                    label = { Text("商品名") },
                )
                CalmMeta("改过的名字标为手动，重新分组不会覆盖。")
            }
        },
        confirmButton = {
            TextButton(onClick = { renaming = false; val name = draft.trim(); if (name.isNotEmpty()) onRename(name) }) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = { renaming = false }) { Text("取消") } },
    )
    LazyColumn(contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { BackRow("商品目录", onBack) }
        if (!group.ungrouped) item { ParameterPanel(group=group.key,historical=historical) }
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                EditHeadline(if (group.ungrouped) "未归类" else group.title, Modifier.weight(1f))
                if (onRename != null && !group.ungrouped) {
                    TextButton(onClick = { draft = group.title; renaming = true }, enabled = !historical && !processing) { Text("改名") }
                }
            }
            MetricStrip(if(group.ungrouped) listOf("未归类材料" to group.materialCount.toString(), "待确认" to group.pendingCount.toString()) else listOf("材料" to group.materialCount.toString(),"待确认" to group.pendingCount.toString()))
            if(group.ungrouped) {
                CalmNote("商品归属尚未确定", "可能缺少商品身份依据，也可能是归组未成功。具体原因需由引擎报告；请打开原文确认商品名称、规格或套餐。未归类材料不会冒充商品组。")
                if (!historical) CalmMeta("确认归属后，在材料卡片选择「修改归属」，可移到已有商品组，也可「新建商品组」把误合并的材料单独拆出。没有合适商品组时，保留未归类并补充该商品的关键页面。")
            }
            if (historical) CalmMeta("历史交易 · 只读")
            else if (!group.ungrouped) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val action = onCancelCapture ?: onCaptureSettings
                    @Composable
                    fun GlassChip(label: String, accent: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
                        Box(
                            Modifier
                                .glass(50)
                                .pressBounce(enabled = enabled, pressedScale = 0.95f, onClick = onClick)
                                .padding(horizontal = 14.dp, vertical = 9.dp),
                        ) {
                            Text(
                                label,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (!enabled) Mono.Hint else if (accent) Mono.Pine else Mono.BlackSoft,
                            )
                        }
                    }
                    GlassChip("抓一张当前页面", accent = true, enabled = !processing && !captureInProgress, onClick = onCaptureOne)
                    GlassChip("补充材料", enabled = !processing, onClick = { supplementing = true })
                    if (!processing && onRecheck != null) {
                        GlassChip("重新核对交易材料", onClick = onRecheck)
                    }
                    GlassChip(if (onCancelCapture != null) "取消抓屏" else "读取设置", enabled = onCancelCapture != null || !captureInProgress, onClick = action)
                }
                captureNotice?.let { CalmMeta(it) }
                CalmMeta("其他材料请在交易目录导入，导入后可在这里调整归属。")
            }
            if (!group.ungrouped) CalmMeta(analysisHeadline(analysisPhase, analysisJob))
            notice?.let { CalmMeta(it) }
        }
        if (!group.ungrouped) {
            item {
                CalmSection("商品信息归纳")
                Column(
                    Modifier.fillMaxWidth().glass(24).padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text("依据材料逐项核对", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Mono.Black)
                            Text("只列材料里写到的，未见项自动标出。", fontSize = 12.sp, color = Mono.Muted)
                        }
                        Box(
                            Modifier.size(36.dp).clip(RoundedCornerShape(11.dp)).background(Mono.PineTint),
                            contentAlignment = Alignment.Center,
                        ) {
                            LineIcon(Mark.Box, Mono.Pine, iconSize = 18.dp)
                        }
                    }
                    when (groupSummary.status) {
                        UiStatus.LOADING -> Text("正在读取商品归纳…", fontSize = 12.sp, color = Mono.Muted)
                        UiStatus.ERROR -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            CalmNote("归纳暂不可用", groupSummary.message ?: "请重新读取")
                            TextButton(onClick = onRetrySummary) { Text("重试") }
                        }
                        UiStatus.EMPTY -> Text("尚无商品归纳", fontSize = 12.sp, color = Mono.Muted)
                        UiStatus.READY -> {
                            val summary = groupSummary.value
                            Column(Modifier.fillMaxWidth().insetSlot(16)) {
                                ComparisonDimension.entries.forEachIndexed { idx, dim ->
                                    if (idx > 0) HorizontalDivider(Modifier.padding(horizontal = 12.dp), thickness = 0.5.dp, color = Mono.Border)
                                    val cell = summary?.cells?.get(dim)
                                    val source = cell?.materialId?.let { id -> materials.firstOrNull { it.materialId == id } }
                                    val anchor = if (source != null) comparisonAnchor(cell) else null
                                    if (anchor != null) {
                                        Row(
                                            Modifier.fillMaxWidth().pressBounce { onAnchor(anchor) }.padding(horizontal = 12.dp, vertical = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        ) {
                                            Box(
                                                Modifier.size(32.dp).clip(RoundedCornerShape(10.dp)).background(Mono.BadgeBg),
                                                contentAlignment = Alignment.Center,
                                            ) { LineIcon(Mark.Doc, Mono.Pine, iconSize = 15.dp) }
                                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                Text(dim.title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Mono.Black)
                                                Text("${comparisonText(cell)} · 查看原文", fontSize = 12.sp, color = Mono.PineDeep)
                                            }
                                            LineIcon(Mark.Next, Mono.Hint, iconSize = 14.dp)
                                        }
                                    } else {
                                        Row(
                                            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
                                            verticalAlignment = Alignment.Top,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        ) {
                                            Box(
                                                Modifier.size(32.dp).clip(RoundedCornerShape(10.dp)).background(Mono.ClayTint),
                                                contentAlignment = Alignment.Center,
                                            ) { LineIcon(Mark.Warn, Mono.Clay, iconSize = 15.dp) }
                                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                                Text(
                                                    "${dim.title} · ${if (cell?.status == com.emptor.engine.api.CellStatus.PRESENT) "原文依据尚未核实" else comparisonText(cell)}",
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    color = Mono.Black,
                                                )
                                                if (cell?.status == com.emptor.engine.api.CellStatus.ABSENT) {
                                                    Text(
                                                        when (dim) {
                                                            ComparisonDimension.PRICE -> "可能没截到价格区域，可补一张商品首屏截图或直接问卖家。"
                                                            ComparisonDimension.WARRANTY -> "材料未见保修说明，不代表该商品需要保修或没有保修。"
                                                            else -> "可能没有截到相关说明，可补充材料或直接问卖家。"
                                                        },
                                                        fontSize = 11.sp,
                                                        color = Mono.Muted,
                                                        lineHeight = 16.sp,
                                                    )
                                                    if (!historical && dim == ComparisonDimension.PRICE) {
                                                        TextButton(
                                                            onClick = onCaptureOne,
                                                            enabled = !processing && !captureInProgress,
                                                            contentPadding = PaddingValues(0.dp),
                                                        ) { Text("补充价格截图", fontSize = 12.sp) }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        // 待确认列表对已归组和未归类两类都显示：未归类的点以前整段被隐藏，
        // 用户看不到「锚点全在未归类材料上」的确认点（P80）。
        item { CalmSection("待确认", group.pendingCount.toString()) }
            if (pointsStatus == UiStatus.ERROR) item { CalmNote("确认点读取失败","请重新读取"); TextButton(onClick=onRetry){Text("重试")} }
            else if (pointsStatus == UiStatus.LOADING || processing) item { CalmMeta("正在读取核对结果…") }
            else if (pending.isEmpty()) item {
                CalmMeta(when {
                    group.pendingCount > 0 -> "确认点尚未同步，请刷新或重新核对。"
                    analysisPhase == AnalysisPhase.MODEL_REQUIRED -> analysisHeadline(analysisPhase,analysisJob)
                    analysisPhase != AnalysisPhase.COMPLETE -> "暂无已生成的确认点 · 核对尚未完成。"
                    else -> "这件商品目前没有待确认的事项"
                })
            }
            items(pending, key = { "point-" + it.pointId }) { point ->
                val base = "${severityLabel(point.severity)} · ${displayMaterialText(point.suggestion)}"
                CalmRow(displayMaterialText(point.title),
                    if (point.scope == "UNGROUPED") "未归类 · 跨商品需复核 · $base" else base,
                    { onPoint(point.pointId) })
            }
        item(key = "product-precaution") {
            ProductPrecautionSection(precaution, group.key, materials.filter { it.state != "DELETED" }.map { it.materialId }.toSet(),
                onRetryPrecaution, onAnchor)
        }
        item { CalmSection("材料", group.materialCount.toString()) }
        if (materialsStatus == UiStatus.ERROR) item { CalmNote("材料读取失败","请重新读取"); TextButton(onClick=onRetry){Text("重试")} }
        else if (materialsStatus == UiStatus.LOADING) item { CalmMeta("正在读取材料…") }
        items(materials.filter { it.state != "DELETED" }, key = { "material-" + it.materialId }) { material ->
            MaterialCard(material,sessionId,{ onMaterial(material) },readText,readImage,
                onChangeGroup=if(historical) null else ({ onChangeGroup(material) }),
                canChangeGroup=!processing && materialsStatus==UiStatus.READY)

        }
        if (!group.ungrouped) {
            item { CalmSection("原文依据") }
            points.forEach { point ->
                items(point.anchors.take(3), key = null) { anchor ->
                    CalmRow("材料原文", anchor.quote, { onAnchor(anchor) }, leading = "▧")
                }
            }
        }
    }
}
