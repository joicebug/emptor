package com.emptor.app.ui.products

import androidx.compose.foundation.horizontalScroll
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

internal data class ComparisonCell(val text: String?, val pointId: String? = null)
internal data class ComparisonColumn(val title: String, val cells: Map<ComparisonDimension, ComparisonCell>)

internal fun comparisonText(cell: ComparisonCell?): String =
    cell?.text?.takeIf { it.isNotBlank() } ?: "—（没写）"

/** Render the supplied column order without ranking or making recommendations. */
@Composable
internal fun ProductComparison(
    columns: List<ComparisonColumn>,
    onOpenPoint: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        CalmSection("横向对照")
        CalmMeta("仅展示各商品已有的说明与缺失项，不作排序或购买推荐。")
        if (columns.size < 2) {
            CalmMeta("至少需要两个已归组商品才能对照。")
            return@Column
        }
        Column(Modifier.horizontalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("对照维度", Modifier.width(80.dp), color = EditPalette.Subtext)
                columns.forEach { Text(it.title, Modifier.width(144.dp), color = EditPalette.Ink) }
            }
            ComparisonDimension.entries.forEach { dimension ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(dimension.title, Modifier.width(80.dp), color = EditPalette.Subtext)
                    columns.forEach { column ->
                        val cell = column.cells[dimension]
                        Column(Modifier.width(144.dp)) {
                            Text(comparisonText(cell), color = EditPalette.Ink)
                            cell?.pointId?.takeIf { it.isNotBlank() }?.let { id ->
                                TextButton(onClick = { onOpenPoint(id) }) { Text("查看确认点") }
                            }
                        }
                    }
                }
            }
        }
    }
}
