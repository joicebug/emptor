package com.emptor.app.ui.products

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.emptor.app.ui.DataState
import com.emptor.app.ui.UiStatus
import com.emptor.app.ui.components.*
import com.emptor.app.ui.theme.severityLabel
import com.emptor.engine.api.Anchor
import com.emptor.engine.api.ConfirmPoint
import com.emptor.engine.api.MaterialInfo

/**
 * UI-only inputs: counts and identities must be supplied by D's real listGroups response.
 * Not an EngineApi or substitute for grouping; no production route until v1.6 arrives.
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

internal fun canCompareGroups(rows: List<GroupDirectoryRow>): Boolean =
    rows.filterNot { it.ungrouped }.map { it.key }.distinct().size >= 2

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
) {
    LazyColumn(contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { BackRow("交易目录", onBack) }
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                EditHeadline(title, Modifier.weight(1f))
                if (!historical) TextButton(onClick = onCapture, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("开始监听")
                }
            }
            if (historical) CalmMeta("历史交易 · 只读")
        }
        when (groups.status) {
            UiStatus.LOADING -> item { CalmMeta("正在辨认商品…") }
            UiStatus.ERROR -> item {
                CalmNote("无法读取商品目录", groups.message ?: "请重新读取")
                EditAction("重试", onRetry, Modifier.fillMaxWidth())
            }
            else -> {
                val rows = orderedGroupRows(groups.value.orEmpty())
                val real = rows.filterNot { it.ungrouped }
                item { CalmMeta("${real.size} 个商品 · ${real.sumOf { it.materialCount }} 份材料 · ${real.sumOf { it.pendingCount }} 件待确认") }
                item {
                    if (canCompareGroups(rows)) CalmRow("横向对照", "${real.size} 个商品 · 六维并列", onComparison, leading = "▥")
                    else {
                        Text("横向对照", style = MaterialTheme.typography.titleMedium, color = EditPalette.Subtext)
                        CalmMeta("至少需要两个商品")
                    }
                }
                items(rows, key = { it.key }) { row ->
                    if (row.ungrouped) CalmRow("未归类", "${row.materialCount} 份材料 · 不参与核对",
                        { onGroup(row.key) }, leading = "▧")
                    else CalmRow(row.title, "${row.materialCount} 份材料 · ${row.pendingCount} 件待确认",
                        { onGroup(row.key) }, leading = "▤")
                }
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
    onAdd: () -> Unit,
    onCaptureOne: () -> Unit,
    onPoint: (String) -> Unit,
    onMaterial: (MaterialInfo) -> Unit,
    onChangeGroup: (MaterialInfo) -> Unit,
    onAnchor: (Anchor) -> Unit,
) {
    val pending = points.filter { it.status == "PENDING" }
    LazyColumn(contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { BackRow("商品目录", onBack) }
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                EditHeadline(if (group.ungrouped) "未归类" else group.title, Modifier.weight(1f))
                if (!historical && !group.ungrouped) TextButton(onClick = onAdd, modifier = Modifier.heightIn(min = 48.dp)) { Text("补充材料") }
            }
            CalmMeta(if (group.ungrouped) "${group.materialCount} 份材料 · 不参与核对"
                else "${group.materialCount} 份材料 · ${group.pendingCount} 件待确认")
            if (historical) CalmMeta("历史交易 · 只读")
            else if (!group.ungrouped) TextButton(onClick = onCaptureOne, modifier = Modifier.heightIn(min = 48.dp)) { Text("抓一张当前页面") }
        }
        if (!group.ungrouped) {
            item { CalmSection("待确认", group.pendingCount.toString()) }
            if (pending.isEmpty()) item { CalmMeta("这件商品还没有需要确认的事") }
            items(pending, key = { "point-" + it.pointId }) { point ->
                CalmRow(point.title, "${severityLabel(point.severity)} · ${point.suggestion}", { onPoint(point.pointId) })
            }
        }
        item { CalmSection("材料", group.materialCount.toString()) }
        items(materials.filter { it.state != "DELETED" }, key = { "material-" + it.materialId }) { material ->
            val label = when (material.kind) { "IMAGE" -> "截图 / 图片"; "TEXT" -> "文字材料"; else -> "读屏抓取" }
            CalmRow(label, "第 ${material.seq} 份", { onMaterial(material) }, leading = "▧")
            if (!historical) TextButton(onClick = { onChangeGroup(material) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("修改归属") }
        }
        if (!group.ungrouped) {
            item { CalmSection("原文依据") }
            points.forEach { point ->
                items(point.anchors.take(3), key = null) { anchor ->
                    CalmRow("材料 " + anchor.materialId, anchor.quote, { onAnchor(anchor) }, leading = "▧")
                }
            }
        }
    }
}
