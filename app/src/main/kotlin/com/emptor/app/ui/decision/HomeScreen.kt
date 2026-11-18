package com.emptor.app.ui.decision

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import com.emptor.app.ui.theme.riskLabel
import com.emptor.app.ui.theme.severityLabel
import com.emptor.engine.api.SessionSummary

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
) {
    LaunchedEffect(section) { listState.scrollToItem(0) }
    val summary = summaryState.value
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 22.dp, bottom = 110.dp),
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
                        "当前没有可展示的确认点，可能还未完成材料分析。没有提示不代表交易一定安全。",
                    )
                }
                item { EditAction("添加交易材料", onAddMaterial, Modifier.fillMaxWidth()) }
            }
            UiStatus.READY -> {
                when (section) {
                    DecisionSection.OVERVIEW -> {
                        item {
                            CalmNote(
                                "还有 ${summary?.unconfirmedCount ?: 0} 件事待确认",
                                "按重要程度核对。",
                            )
                        }
                        summary?.items?.firstOrNull()?.let { first ->
                            item {
                                CalmSection("先看这一件")
                                CalmRow(first.title, "查看建议问法与原文",
                                    { onOpenPoint(first.pointId) }, leading = "01")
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
                    DecisionSection.CHECKLIST,
                    DecisionSection.EVIDENCE,
                    DecisionSection.FEEDBACK -> {
                        item {
                            CalmMeta(
                                when (section) {
                                    DecisionSection.CHECKLIST -> "点击一项查看详情和建议问法"
                                    DecisionSection.EVIDENCE -> "先选择确认点，再打开对应原文"
                                    else -> "先选择确认点，再记录确认、跳过或误报"
                                },
                            )
                        }
                        itemsIndexed(
                            summary?.items.orEmpty(), key = { _, point -> point.pointId },
                        ) { index, point ->
                            CalmRow(
                                title = point.title,
                                supporting = "${severityLabel(point.severity)} · ${riskLabel(point.risk)}",
                                onClick = { onOpenPoint(point.pointId) },
                                leading = (index + 1).toString().padStart(2, '0'),
                            )
                        }
                        if (summary?.hasMore == true) {
                            item {
                                CalmNote(
                                    "还有事项未显示",
                                    "当前仅展示接口返回的事项，其余内容需要完整清单接口支持。",
                                )
                            }
                        }
                        item {
                            CalmRow(
                                "刷新确认清单", "获取最新状态",
                                onRetry, leading = "↻",
                            )
                        }
                    }
                }
            }
        }
    }
}
