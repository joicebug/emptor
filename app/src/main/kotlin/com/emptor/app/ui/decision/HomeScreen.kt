package com.emptor.app.ui.decision

import com.emptor.app.ui.components.displayMaterialText
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.emptor.app.ui.DataState
import com.emptor.app.ui.analysisHeadline
import com.emptor.app.ui.UiStatus
import com.emptor.app.ui.components.CalmMeta
import com.emptor.app.ui.components.CalmNote
import com.emptor.app.ui.components.CalmRow
import com.emptor.app.ui.components.CalmSection
import com.emptor.app.ui.components.EditAction
import com.emptor.app.ui.components.EditEyebrow
import com.emptor.app.ui.components.EditHeadline
import com.emptor.app.ui.components.EditPalette
import com.emptor.app.ui.components.EditCard
import com.emptor.app.ui.theme.severityLabel
import com.emptor.engine.api.SessionSummary
import com.emptor.engine.api.ConfirmPoint
import com.emptor.engine.api.Anchor
import com.emptor.engine.api.AnalysisStatus
import com.emptor.engine.api.AnalysisPhase

/**
 * A single responsibility per left-navigation destination. Real summary data only;
 * no fake points or D-owned pagination. Detail, evidence and feedback remain separate.
 */
@Composable
fun HomeScreen(
    section: DecisionSection,
    sessionId: String?,
    summaryState: DataState<SessionSummary>,
    onOpenPoint: (String) -> Unit,
    onSelectSection: (DecisionSection) -> Unit,
    onRetry: () -> Unit,
    onAddMaterial: () -> Unit,
    onOpenSession: () -> Unit,
    listState: LazyListState = rememberLazyListState(),
    pointsState: DataState<List<ConfirmPoint>> = DataState(UiStatus.EMPTY),
    onOpenAnchor: (Anchor) -> Unit = {},
    onCopySuggestion: (String) -> Unit = {},
    analysisState: DataState<AnalysisStatus> = DataState(UiStatus.EMPTY),
    onModelSettings: () -> Unit = onOpenSession,
    leadsState: DataState<List<com.emptor.engine.api.UnverifiedLead>> = DataState(UiStatus.EMPTY),
    onOpenLeadAnchor: (Anchor) -> Unit = {},
) {
    LaunchedEffect(section) { listState.scrollToItem(0) }
    val summary = summaryState.value
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                EditHeadline(
                    when (section) {
                        DecisionSection.OVERVIEW -> "交易核对"
                        DecisionSection.CHECKLIST -> "待确认"
                        DecisionSection.EVIDENCE -> "原文依据"
                        DecisionSection.FEEDBACK -> "处理反馈"
                    },
                )
            }
        }

        if (sessionId == null) {
            item {
                CalmNote("还没有开始的交易", "先创建会话，才能查看这笔交易的核对内容。")
            }
            item { EditAction("创建交易会话", onOpenSession, Modifier.fillMaxWidth()) }
        } else {
        if (section == DecisionSection.OVERVIEW) item {
            com.emptor.app.ui.components.UnverifiedLeadsSection(sessionId, leadsState, onOpenLeadAnchor, onRetry)
        }
        val phase = analysisState.value?.phase
        if (analysisState.value?.ended == true) item { CalmMeta("历史交易 · 只读") }
        if (analysisState.status == UiStatus.ERROR || phase in listOf(AnalysisPhase.MODEL_REQUIRED, AnalysisPhase.INCOMPLETE, AnalysisPhase.PROCESSING)) {
            item {
                when (phase) {
                    AnalysisPhase.MODEL_REQUIRED -> {
                        CalmNote(analysisHeadline(analysisState), "材料保存在本机，尚不能完成核对。")
                        EditAction("配置模型", onModelSettings, Modifier.fillMaxWidth())
                    }
                    AnalysisPhase.PROCESSING -> CalmNote(analysisHeadline(analysisState), "现有结果可能不是最新结果，请查看材料进度。")
                    AnalysisPhase.INCOMPLETE -> {
                        CalmNote(analysisHeadline(analysisState), "存在未分析、失败或可能截断的材料，请查看材料与处理进度。")
                        EditAction("查看材料", onAddMaterial, Modifier.fillMaxWidth(), secondary = true)
                    }
                    else -> CalmNote(analysisHeadline(analysisState), analysisState.message ?: "请刷新后重试。")
                }
            }
        }
        if (section != DecisionSection.OVERVIEW) {
            when (pointsState.status) {
                UiStatus.LOADING -> item { CalmMeta("正在读取…") }
                UiStatus.ERROR -> {
                    item { CalmNote("读取失败", pointsState.message ?: "请重新加载") }
                    item { EditAction("重新加载", onRetry, Modifier.fillMaxWidth()) }
                }
                UiStatus.EMPTY -> item { CalmNote("暂无记录", "补充交易材料后再查看。") }
                UiStatus.READY -> {
                    val points = pointsState.value.orEmpty()
                    when (section) {
                        DecisionSection.EVIDENCE -> {
                            val grouped = points.flatMap { point -> point.anchors.map { point to it } }
                                .groupBy { it.second.materialId }
                            if (grouped.isEmpty()) item { CalmMeta("暂无原文依据") }
                            grouped.forEach { (materialId, entries) ->
                                item { CalmSection("材料原文", "${entries.size} 处引用") }
                                itemsIndexed(entries) { _, (point, anchor) ->
                                    CalmRow(displayMaterialText(point.title), anchor.quote, { onOpenAnchor(anchor) }, leading = "▧")
                                }
                            }
                        }
                        DecisionSection.CHECKLIST, DecisionSection.FEEDBACK -> {
                            val visible = if (section == DecisionSection.CHECKLIST)
                                points.filter { it.status == "PENDING" }
                            else points.filter { it.status != "PENDING" }
                            if (visible.isEmpty()) item {
                                CalmMeta(if (section == DecisionSection.CHECKLIST) "没有待确认事项" else "暂无处理记录")
                            }
                            itemsIndexed(visible, key = { _, point -> point.pointId }) { index, point ->
                                val supporting = if (section == DecisionSection.CHECKLIST) {
                                    val base = "${severityLabel(point.severity)} · ${displayMaterialText(point.suggestion)}"
                                    // 未归类的点没有分组约束，跨商品比较需人工复核（P80）。
                                    if (point.scope == "UNGROUPED") "未归类 · 跨商品需复核 · $base" else base
                                } else when (point.status) {
                                    "CONFIRMED" -> "已确认"
                                    "SKIPPED" -> "已跳过"
                                    "FALSE_POSITIVE" -> "已标记误报"
                                    "SUPPLEMENTED" -> "已补充材料"
                                    else -> "状态待核对"
                                }
                                CalmRow(displayMaterialText(point.title), supporting, { onOpenPoint(point.pointId) },
                                    leading = (index + 1).toString().padStart(2, '0'))
                            }
                        }
                        else -> Unit
                    }
                }
            }
        } else when (summaryState.status) {
            UiStatus.LOADING -> item {
                CalmNote("正在读取", "正在获取这笔交易的待确认事项。")
            }
            UiStatus.ERROR -> {
                item { CalmNote("加载失败", summaryState.message ?: "暂时无法读取。") }
                item { EditAction("重新加载", onRetry, Modifier.fillMaxWidth()) }
            }
            UiStatus.EMPTY -> {
                item {
                    CalmNote(
                        if (phase == AnalysisPhase.COMPLETE) "本轮没有待确认事项"
                        else if (phase == AnalysisPhase.NO_MATERIALS) "尚未添加交易材料"
                        else "暂无可展示的确认点",
                        if (phase == AnalysisPhase.COMPLETE) "仅代表本轮材料中没有生成待确认事项，不代表交易安全。"
                        else "补充材料或完成核对后，这里会显示结果。",
                    )
                }
                item { EditAction("添加交易材料", onAddMaterial, Modifier.fillMaxWidth()) }
            }
            UiStatus.READY -> {
                item {
                    EditCard(Modifier.fillMaxWidth(), background = EditPalette.Cream) {
                        Text("待确认事项", color = EditPalette.Subtext, fontSize = 14.sp)
                        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                            Text((summary?.unconfirmedCount ?: 0).toString(), color = EditPalette.Forest,
                                fontSize = 56.sp, lineHeight = 60.sp, fontWeight = FontWeight.Bold)
                            Text("件", color = EditPalette.Subtext, fontSize = 18.sp,
                                modifier = Modifier.padding(bottom = 8.dp))
                        }
                        CalmMeta("按重要程度逐项核对")
                    }
                }
                summary?.items?.firstOrNull()?.let { first ->
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            CalmSection("优先确认", severityLabel(first.severity))
                            Text(first.title, color = EditPalette.Ink, fontSize = 19.sp,
                                lineHeight = 27.sp, fontWeight = FontWeight.SemiBold)
                            val question = first.suggestion?.takeIf { it.isNotBlank() }
                            if (question != null) {
                                Column(Modifier.fillMaxWidth().background(EditPalette.Cream, RoundedCornerShape(14.dp)).padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                    CalmMeta("建议这样问")
                                    Text(question, color = EditPalette.Ink, fontSize = 18.sp, lineHeight = 27.sp)
                                }
                                EditAction("复制问法", { onCopySuggestion(question) }, Modifier.fillMaxWidth())
                            }
                            EditAction("查看原文与详情", { onOpenPoint(first.pointId) }, Modifier.fillMaxWidth(),
                                secondary = question != null)
                        }
                    }
                }
                item {
                    EditAction("查看全部待确认事项", { onSelectSection(DecisionSection.CHECKLIST) },
                        Modifier.fillMaxWidth(), secondary = true)
                    CalmRow("补充材料", "添加截图、页面记录或文字", onAddMaterial, leading = "+")
                }
            }
        }
        }
    }
}
