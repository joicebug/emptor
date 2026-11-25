package com.emptor.app.ui.decision

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import com.emptor.app.ui.UiStatus
import com.emptor.app.ui.components.CalmMeta
import com.emptor.app.ui.components.CalmNote
import com.emptor.app.ui.components.CalmRow
import com.emptor.app.ui.components.CalmSection
import com.emptor.app.ui.components.EditAction
import com.emptor.app.ui.components.EditEyebrow
import com.emptor.app.ui.components.EditHeadline
import com.emptor.app.ui.components.EditPalette
import com.emptor.engine.api.SessionSummary
import com.emptor.engine.api.ConfirmPoint
import com.emptor.engine.api.Anchor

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
) {
    LaunchedEffect(section) { listState.scrollToItem(0) }
    val summary = summaryState.value
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 22.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(17.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                EditEyebrow("DECISIONS", EditPalette.Forest)
                EditHeadline(
                    when (section) {
                        DecisionSection.OVERVIEW -> "决策总览"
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
        } else if (section != DecisionSection.OVERVIEW) {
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
                                item { CalmSection("材料 $materialId", "${entries.size} 处引用") }
                                itemsIndexed(entries) { _, (point, anchor) ->
                                    CalmRow(point.title, anchor.quote, { onOpenAnchor(anchor) }, leading = "▧")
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
                                val supporting = if (section == DecisionSection.CHECKLIST) point.suggestion
                                else when (point.status) {
                                    "CONFIRMED" -> "已确认"
                                    "SKIPPED" -> "已跳过"
                                    "FALSE_POSITIVE" -> "已标记误报"
                                    "SUPPLEMENTED" -> "已补充材料"
                                    else -> "状态待核对"
                                }
                                CalmRow(point.title, supporting, { onOpenPoint(point.pointId) },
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
                        "当前没有待确认事项",
                        "补充材料后，这里会列出要先问清的事。",
                    )
                }
                item { EditAction("添加交易材料", onAddMaterial, Modifier.fillMaxWidth()) }
            }
            UiStatus.READY -> {
                        item {
                            CalmNote(
                                "还有 ${summary?.unconfirmedCount ?: 0} 件事待确认",
                                "按重要程度核对。",
                            )
                        }
                        summary?.items?.firstOrNull()?.let { first ->
                            item {
                                CalmSection("先看这一件")
                                CalmNote(first.title, first.suggestion?.takeIf { it.isNotBlank() } ?: "查看建议问法与原文")
                                first.suggestion?.takeIf { it.isNotBlank() }?.let { question ->
                                    EditAction("复制问法", { onCopySuggestion(question) }, Modifier.fillMaxWidth())
                                }
                                CalmRow("查看详情", "原文依据与处理方式", { onOpenPoint(first.pointId) }, leading = "01")
                            }
                        }
                        item {
                            EditAction(
                                "打开待确认清单",
                                { onSelectSection(DecisionSection.CHECKLIST) },
                                Modifier.fillMaxWidth(),
                            )
                        }
                        item {
                            CalmRow("添加交易材料", "继续补充截图或文字", onAddMaterial, leading = "+")
                        }
            }
        }
    }
}
