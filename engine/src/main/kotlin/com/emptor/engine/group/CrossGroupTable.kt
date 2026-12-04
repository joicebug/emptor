package com.emptor.engine.group

import com.emptor.engine.analyze.PointsDoc
import com.emptor.engine.api.CellStatus
import com.emptor.engine.api.GroupTable
import com.emptor.engine.api.GroupTableCell
import com.emptor.engine.api.GroupTableRow
import com.emptor.engine.store.Material
import com.emptor.engine.store.MaterialStore

/**
 * 跨组对照表：一列一个商品，行是用户看得懂的六个维度。
 *
 * 数据源是各组已抽好的 `points.json`（不是确认点：确认点只在缺项时产生，拼表会大半为空）。
 * points 的 dim 是 WHO/WHAT/COND/UNTIL/MONEY/BASIS，和横表的六个属性不是同一套，
 * 所以这里用**规则关键词映射**，不调模型；找不到就留空。
 *
 * 留空必须分两种（E03）：
 * - 这组材料有 points、只是没命中 → [CellStatus.ABSENT]，A 显示「—（没写）」；
 * - 这组材料一份 points 都没有（模型没跑）→ [CellStatus.UNANALYZED]，A 显示「未分析」。
 * 合成一个 `null` 等于替卖家断言「他没写」，这是事实错误，不是 UI 瑕疵。
 */
class CrossGroupTable(
    private val materials: MaterialStore,
    private val groups: GroupStore,
    private val loadPoints: (Material) -> PointsDoc?,
) {

    fun build(sessionId: String): GroupTable {
        val rows = materials.bySession(sessionId).filter {
            it.state != MaterialStore.STATE_DELETED && !it.productKey.isNullOrBlank()
        }
        val byGroup = rows.groupBy { it.productKey!! }

        // 组名以 groups.json 为准；历史数据没有组表时用组内首份材料的标题补。
        val stored = groups.load(sessionId).map { it.groupKey to it.title }.toMap()
        val keys = byGroup.keys.sortedBy { keyOrder(it) }
        val titles = keys.mapIndexed { index, key ->
            stored[key]?.takeIf { it.isNotBlank() }
                ?: byGroup[key].orEmpty().sortedBy { it.seq }.firstNotNullOfOrNull { materials.titleOf(it) }
                ?: "待命名 ${index + 1}"
        }

        return GroupTable(
            groupKeys = keys,
            titles = titles,
            rows = COLUMNS.map { column ->
                GroupTableRow(
                    dim = column.dim,
                    cells = keys.map { key -> cellOf(byGroup[key].orEmpty(), column) },
                )
            },
        )
    }

    private fun cellOf(materials: List<Material>, column: Column): GroupTableCell {
        var analyzed = false
        for (material in materials.sortedBy { it.seq }) {
            val doc = loadPoints(material) ?: continue
            // 读到了 points.json 才算「跑过分析」；空数组也算，说明抽过但没抽到。
            analyzed = true
            for (point in doc.points) {
                val value = point.valueRaw
                val quote = point.quote
                // 关键词可能只出现在原文里（如 value_raw=「5999」、quote=「价格 5999」），两边都看。
                val haystack = listOfNotNull(value, quote).joinToString(" ")
                if (haystack.isBlank()) continue
                // 营销话术常带「价」字（赠价值 4500 元礼包），价格列必须有数字、且不能是赠品/权益。
                if (column.excluded.any { it in haystack }) continue
                if (column.requireDigit && haystack.none { it.isDigit() }) continue
                if (column.keywords.any { it in haystack }) {
                    return GroupTableCell(
                        value = (value ?: quote)?.trim()?.take(40),
                        materialId = material.materialId,
                        quote = (quote ?: value)?.trim(),
                        status = CellStatus.PRESENT,
                    )
                }
            }
        }
        // 空值分两种：分析过但没写（ABSENT），还是根本没跑过分析（UNANALYZED）。
        return GroupTableCell(
            value = null,
            materialId = null,
            quote = null,
            status = if (analyzed) CellStatus.ABSENT else CellStatus.UNANALYZED,
        )
    }

    private fun keyOrder(key: String?): Int {
        if (key == null) return Int.MAX_VALUE
        return key.substringAfterLast('_').toIntOrNull() ?: Int.MAX_VALUE - 1
    }

    private data class Column(
        val dim: String,
        val keywords: List<String>,
        val excluded: List<String> = emptyList(),
        val requireDigit: Boolean = false,
    )

    private companion object {
        val COLUMNS = listOf(
            Column(
                "PRICE",
                listOf("价格", "售价", "¥", "￥"),
                excluded = listOf("赠", "价值", "权益", "礼包", "优惠", "券", "免息"),
                requireDigit = true,
            ),
            Column("SHIPPING", listOf("运费", "包邮", "邮费", "快递费")),
            Column("WARRANTY", listOf("保修", "质保")),
            Column("RETURNS", listOf("退换", "退货", "包退")),
            Column("DISPATCH", listOf("发货", "当天", "次日")),
            Column("INVOICE", listOf("发票")),
        )
    }
}