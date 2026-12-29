package com.emptor.app.ui.decision

import com.emptor.app.ui.components.displayMaterialText
import com.emptor.app.ui.DataState
import com.emptor.app.ui.UiStatus

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalDensity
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

/** A pinned footer must not consume the reading viewport in compact or enlarged-text layouts. */
internal fun scrollPointActions(widthDp: Float, heightDp: Float, fontScale: Float): Boolean =
    heightDp < 420f || widthDp < 340f || fontScale >= 1.3f

/** 真实详情页统一列表式界面：可点击原文用 ›，动作是独立按钮，不伪装成导航。 */
@Composable
fun PointDetailScreen(
    detail: DataState<ConfirmPoint>,
    actionNotice: String?,
    actionSubmitting: Boolean = false,
    actionError: Boolean = false,
    readOnly: Boolean = false,
    onOpenAnchor: (Anchor) -> Unit,
    onCopySuggestion: (String) -> Unit,
    onRecordAction: (PointAction) -> Unit,
    onAddMaterial: () -> Unit,
    onBackToList: () -> Unit,
) {
    val point = detail.value
    var pendingConfirmation by remember(point?.sessionId, point?.pointId, readOnly) {
        mutableStateOf<PointAction?>(null)
    }
    if (pendingConfirmation != null && !actionSubmitting && !readOnly && point?.status == "PENDING") {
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

    BoxWithConstraints(Modifier.fillMaxSize()) {
    val actionsInList = scrollPointActions(maxWidth.value, maxHeight.value, LocalDensity.current.fontScale)
    val actionable = point.status == "PENDING" && !readOnly
    Column(Modifier.fillMaxSize()) {
    LazyColumn(
        modifier = Modifier.weight(1f),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                CalmMeta("${dimLabel(point.dim)} · ${riskLabel(point.risk)}")
                EditHeadline(displayMaterialText(point.title))
                CalmMeta("${severityLabel(point.severity)} · ${pointStatusLabel(point.status)}")
                if (point.scope == "UNGROUPED") {
                    CalmNote(
                        "这条点没有归入某个商品",
                        "引用材料还没分组，可能是跨商品比较。请人工复核后再据此决定。",
                    )
                }
            }
        }
        item {
            Column(Modifier.fillMaxWidth().background(EditPalette.Cream, RoundedCornerShape(16.dp)).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                CalmMeta("建议这样问")
                Text(displayMaterialText(point.suggestion), color = EditPalette.Ink, fontSize = 19.sp, lineHeight = 28.sp,
                    fontWeight = FontWeight.Medium)
                EditAction("复制问法", { onCopySuggestion(displayMaterialText(point.suggestion)) },
                    Modifier.fillMaxWidth(), enabled = point.suggestion.isNotBlank())
            }
        }
        item {
            CalmSection("原文依据", "${point.anchors.take(3).size} 处")
        }
        point.anchors.take(3).groupBy { it.materialId }.values.forEachIndexed { materialIndex, anchors ->
            item { CalmMeta("材料 ${materialIndex + 1}") }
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
            if (point.status == "PENDING" && !readOnly) {
                CalmSection("其他处理方式")
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        onClick = { pendingConfirmation = PointAction.FALSE_POSITIVE },
                        enabled = !actionSubmitting,
                    ) {
                        Text("标记误报", color = EditPalette.Forest)
                    }
                    TextButton(
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        onClick = { pendingConfirmation = PointAction.SUPPLEMENTED },
                        enabled = !actionSubmitting,
                    ) {
                        Text("已补充材料", color = EditPalette.Forest)
                    }
                }
            } else {
                CalmNote("处理结果", pointStatusLabel(point.status))
            }
            actionNotice?.let {
                CalmNote(if (actionError) "操作未完成" else "操作反馈", it)
            }
        }
        if (!readOnly) item {
            CalmRow("添加材料", "补充新的交易信息", onAddMaterial, leading = "+")
        }
        if (actionsInList && actionable) item {
            PointPrimaryActions(actionSubmitting, onRecordAction, stacked = true)
        }
    }
    if (!actionsInList && actionable) {
        HorizontalDivider(color = EditPalette.Outline)
        PointPrimaryActions(actionSubmitting, onRecordAction, stacked = false)
    }
    }
    }
}

@Composable
private fun PointPrimaryActions(submitting: Boolean, onAction: (PointAction) -> Unit, stacked: Boolean) {
    if (stacked) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            EditAction(if (submitting) "正在记录…" else "已确认", { onAction(PointAction.CONFIRMED) },
                Modifier.fillMaxWidth(), enabled = !submitting)
            EditAction("先跳过", { onAction(PointAction.SKIPPED) }, Modifier.fillMaxWidth(),
                enabled = !submitting, secondary = true)
        }
    } else {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            EditAction("先跳过", { onAction(PointAction.SKIPPED) }, Modifier.weight(1f),
                enabled = !submitting, secondary = true)
            EditAction(if (submitting) "正在记录…" else "已确认", { onAction(PointAction.CONFIRMED) },
                Modifier.weight(2f), enabled = !submitting)
        }
    }
}
