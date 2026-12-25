package com.emptor.app.ui.products

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.text.font.FontWeight
import com.emptor.app.ui.components.VisualBanner
import com.emptor.app.ui.components.EvidenceMotif
import com.emptor.engine.api.GroupTable
import com.emptor.engine.api.CellStatus
import com.emptor.engine.api.Anchor
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.emptor.app.ui.components.CalmMeta
import com.emptor.app.ui.components.CalmSection
import com.emptor.app.ui.components.EditPalette

/** Display data only, not a replacement for the engine's CROSS contract. */
internal enum class ComparisonDimension(val title: String) {
    PRICE("价格"), SHIPPING("运费"), WARRANTY("保修"), RETURNS("退换"),
    DISPATCH("发货"), INVOICE("发票")
}

internal data class ComparisonCell(val text: String?, val pointId: String? = null, val materialId: String? = null, val quote: String? = null, val status: CellStatus = CellStatus.UNANALYZED, val box: List<Double>? = null)
internal data class ComparisonColumn(val title: String, val cells: Map<ComparisonDimension, ComparisonCell>, val groupKey: String = "")

internal fun comparisonText(cell: ComparisonCell?): String =
    when (cell?.status) {
        CellStatus.PRESENT -> if (!cell.materialId.isNullOrBlank() && !cell.quote.isNullOrBlank()) cell.text?.takeIf { it.isNotBlank() } ?: "未分析" else "原文依据尚未核实"
        CellStatus.ABSENT -> "材料里未见"
        else -> "未分析"
    }

internal fun comparisonClickable(cell: ComparisonCell?): Boolean = when(cell?.status) {
    CellStatus.PRESENT -> !cell.text.isNullOrBlank() && !cell.materialId.isNullOrBlank() && !cell.quote.isNullOrBlank()
    CellStatus.ABSENT -> true
    else -> false
}

internal fun comparisonAnchor(cell: ComparisonCell?): Anchor? {
    if (cell?.status != CellStatus.PRESENT || !comparisonClickable(cell)) return null
    return Anchor(requireNotNull(cell.materialId), cell.box, requireNotNull(cell.quote))
}

internal fun comparisonColumns(table: GroupTable): List<ComparisonColumn>? {
    if (table.groupKeys.size != table.titles.size || table.groupKeys.distinct().size != table.groupKeys.size ||
        table.rows.map { it.dim } != ComparisonDimension.entries.map { it.name } ||
        table.rows.any { it.cells.size != table.groupKeys.size }) return null
    return table.groupKeys.mapIndexedNotNull { index, key ->
        if (key == "UNGROUPED") null else ComparisonColumn(table.titles[index], ComparisonDimension.entries.associateWith { dim ->
            val cell = table.rows[dim.ordinal].cells[index]
            ComparisonCell(cell.value, materialId=cell.materialId, quote=cell.quote,status=cell.status,box=cell.box)
        }, key)
    }
}

/** Render the supplied column order without ranking or making recommendations. */
@Composable
internal fun ProductComparison(
    columns: List<ComparisonColumn>,
    onOpenPoint: (String) -> Unit,
    onOpenGroup: (String) -> Unit = {},
    onOpenAnchor: (Anchor) -> Unit = {},
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        VisualBanner("六维并列","仅展示各商品已有说明与缺失项，不作排序或购买推荐。",EvidenceMotif.COMPARE)
        // P1-05 / P1-06：价格按原文条件读，颜色规格以已确认选档为准，候选不当已选。
        CalmMeta("价格是各商品材料写明的口径：补贴价、原价、以旧换新价各有适用条件，不默认享受补贴、不重复减免、不取最低数字；以查看原文为准。")
        CalmMeta("表内数字来自各商品自己的材料；同一型号不同颜色/规格的价格要看对应商品页已确认的选档，候选项不算已选，选中态不明时请到商品页人工核对。")
        if (columns.size < 2) {
            CalmMeta("至少需要两个已归组商品才能对照。")
            return@Column
        }
        Column(Modifier.horizontalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("对照维度", Modifier.width(80.dp), color = EditPalette.Subtext)
                columns.forEach { Text(it.title, Modifier.width(152.dp).background(EditPalette.Mint.copy(alpha=.55f),RoundedCornerShape(10.dp)).padding(10.dp), color = EditPalette.Ink,fontWeight=FontWeight.SemiBold) }
            }
            ComparisonDimension.entries.forEach { dimension ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(dimension.title, Modifier.width(80.dp), color = EditPalette.Subtext)
                    columns.forEach { column ->
                        val cell = column.cells[dimension]
                        Column(Modifier.width(152.dp).heightIn(min=64.dp).background(EditPalette.Cream,RoundedCornerShape(10.dp)).padding(10.dp)) {
                            Text(comparisonText(cell), color = if(cell?.status==CellStatus.PRESENT) EditPalette.Ink else EditPalette.Subtext)
                            val anchor = comparisonAnchor(cell)
                            if (anchor != null) TextButton(onClick={onOpenAnchor(anchor)}){Text("查看原文")}
                            else if (cell?.status == CellStatus.ABSENT && column.groupKey.isNotBlank()) TextButton(onClick={onOpenGroup(column.groupKey)}){Text("查看商品")}
                            cell?.pointId?.takeIf { comparisonClickable(cell) && it.isNotBlank() }?.let { id ->
                                TextButton(onClick = { onOpenPoint(id) }) { Text("查看确认点") }
                            }
                        }
                    }
                }
            }
        }
    }
}
