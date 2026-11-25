package com.emptor.app.ui.decision

import com.emptor.app.ui.DataState
import com.emptor.app.ui.UiStatus

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.emptor.app.data.PointAction
import com.emptor.app.ui.components.CalmMeta
import com.emptor.app.ui.components.CalmNote
import com.emptor.app.ui.components.CalmRow
import com.emptor.app.ui.components.CalmSection
import com.emptor.app.ui.components.EditAction
import com.emptor.app.ui.components.EditEyebrow
import com.emptor.app.ui.components.EditHeadline
import com.emptor.app.ui.components.EditPalette
import com.emptor.app.ui.theme.dimLabel
import com.emptor.app.ui.theme.riskLabel
import com.emptor.app.ui.theme.severityLabel
import com.emptor.engine.api.Anchor
import com.emptor.engine.api.ConfirmPoint

private fun pointStatusLabel(status: String): String = when (status) {
    "PENDING" -> "待确认"
    "CONFIRMED" -> "已确认"
    "SKIPPED" -> "已跳过"
    "FALSE_POSITIVE" -> "已标记误报"
    "SUPPLEMENTED" -> "已补充材料"
    else -> "状态待核对"
}

/** 真实详情页统一列表式界面：可点击原文用 ›，动作是独立按钮，不伪装成导航。 */
@Composable
fun PointDetailScreen(
    detail: DataState<ConfirmPoint>,
    actionNotice: String?,
    actionSubmitting: Boolean = false,
    actionError: Boolean = false,
    onOpenAnchor: (Anchor) -> Unit,
    onCopySuggestion: (String) -> Unit,
    onRecordAction: (PointAction) -> Unit,
    onAddMaterial: () -> Unit,
    onBackToList: () -> Unit,
) {
    val point = detail.value
    var pendingConfirmation by remember(point?.pointId) {
        mutableStateOf<PointAction?>(null)
    }
    if (pendingConfirmation != null && !actionSubmitting) {
        val choice = pendingConfirmation!!
        AlertDialog(
            onDismissRequest = { pendingConfirmation = null },
            title = { Text(if (choice == PointAction.SUPPLEMENTED) "确认已补充材料？" else "确认标记误报？") },
            text = {
                Text(
                    if (choice == PointAction.SUPPLEMENTED)
                        "请先确认新材料已提交。此操作将向服务记录“已补充”，不会代替上传或分析。"
                    else "系统判断可能有误。提交后将记录你的反馈，原始材料仍会保留。",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingConfirmation = null
                    onRecordAction(choice)
                }) { Text("确认提交", color = EditPalette.Forest) }
            },
            dismissButton = {
                TextButton(onClick = { pendingConfirmation = null }) {
                    Text("返回", color = EditPalette.Subtext)
                }
            },
        )
    }
    if (detail.status != UiStatus.READY || point == null) {
        Column(Modifier.fillMaxWidth().padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            EditEyebrow("CONFIRM POINT / DETAIL", EditPalette.Forest)
            EditHeadline(when (detail.status) {
                UiStatus.LOADING -> "正在读取详情"
                UiStatus.EMPTY -> "暂时没有详情"
                UiStatus.ERROR -> "详情暂不可用"
                UiStatus.READY -> "没有内容"
            })
            CalmNote("暂时无法查看确认点",
                detail.message ?: "请返回列表重试。")
            EditAction("返回清单", onBackToList, Modifier.fillMaxWidth())
        }
        return
    }

    LazyColumn(
        contentPadding = PaddingValues(start = 22.dp, end = 22.dp, top = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(15.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                EditEyebrow("POINT DETAIL / " + dimLabel(point.dim), EditPalette.Forest)
                EditHeadline(point.title)
                CalmMeta("${severityLabel(point.severity)} · ${riskLabel(point.risk)} · " +
                    pointStatusLabel(point.status))
            }
        }
        item {
            CalmSection("建议问法")
            CalmNote("可以发给对方的问题", point.suggestion)
            EditAction("复制建议问法", { onCopySuggestion(point.suggestion) },
                Modifier.fillMaxWidth())
        }
        item {
            CalmSection("查看原文依据", "最多 3 处")
        }
        point.anchors.take(3).groupBy { it.materialId }.forEach { (materialId, anchors) ->
            item { CalmSection("材料 $materialId") }
            itemsIndexed(anchors) { index, anchor ->
                CalmRow(
                    title = if (anchor.box == null) "文字出处" else "定位原文",
                    supporting = anchor.quote,
                    onClick = { onOpenAnchor(anchor) },
                    leading = (index + 1).toString().padStart(2, '0'),
                )
            }
        }
        item {
            CalmSection("处理这条问题")
            if (point.status == "PENDING") {
                CalmMeta("记录处理结果，不改动原始材料。")
                EditAction(
                    if (actionSubmitting) "正在记录，请稍候" else "已确认",
                    { onRecordAction(PointAction.CONFIRMED) },
                    Modifier.fillMaxWidth(), enabled = !actionSubmitting,
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    TextButton(
                        onClick = { onRecordAction(PointAction.SKIPPED) },
                        enabled = !actionSubmitting,
                    ) {
                        Text("先跳过", color = EditPalette.Forest)
                    }
                    TextButton(
                        onClick = { pendingConfirmation = PointAction.FALSE_POSITIVE },
                        enabled = !actionSubmitting,
                    ) {
                        Text("标记误报", color = EditPalette.Forest)
                    }
                }
                CalmMeta("如果已经补充了材料，可将这一项标记为“已补充”。")
                TextButton(
                    onClick = { pendingConfirmation = PointAction.SUPPLEMENTED },
                    enabled = !actionSubmitting,
                ) {
                    Text("已补充材料 · 记录反馈", color = EditPalette.Forest)
                }
            } else {
                CalmNote("处理结果", pointStatusLabel(point.status))
            }
            actionNotice?.let {
                CalmNote(if (actionError) "操作未完成" else "操作反馈", it)
            }
        }
        item {
            CalmSection("继续操作")
            CalmRow("前往添加材料", "完成提交后从决策清单重新打开本项，记录“已补充”", onAddMaterial, leading = "+")
            CalmRow("返回确认清单", "查看剩余待确认事项", onBackToList, leading = "←")
        }
        item {
            CalmMeta("请依据原文信息自行核实，谨慎作出交易决定。")
        }
    }
}
