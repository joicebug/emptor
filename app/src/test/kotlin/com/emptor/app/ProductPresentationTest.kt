package com.emptor.app

import com.emptor.app.ui.products.GroupDirectoryRow
import com.emptor.app.ui.products.canCompareGroups
import com.emptor.app.ui.products.orderedGroupRows
import com.emptor.app.ui.products.ComparisonCell
import com.emptor.app.ui.products.ComparisonDimension
import com.emptor.app.ui.products.ProductMaterialSection
import com.emptor.app.ui.products.comparisonText
import com.emptor.engine.api.CellStatus
import com.emptor.app.ui.products.productDirectoryOrder
import org.junit.Assert.assertEquals
import org.junit.Test

class ProductPresentationTest {
    @Test
    fun ungroupedIsLastAndProductsAreSortedByTitle() {
        val groups = listOf(
            ProductMaterialSection("b", "商品 B", emptyList()),
            ProductMaterialSection(null, "", emptyList()),
            ProductMaterialSection("a", "商品 A", emptyList()),
        )
        assertEquals(listOf("a", "b", null), productDirectoryOrder(groups).map { it.groupKey })
    }

    @Test
    fun directoryKeepsUngroupedLastAndNeverCountsItForComparison() {
        val ungrouped = GroupDirectoryRow("UNGROUPED", "", 3, 0)
        val a = GroupDirectoryRow("a", "A", 6, 1)
        val b = GroupDirectoryRow("b", "B", 2, 0)
        assertEquals(listOf("a", "b", "UNGROUPED"), orderedGroupRows(listOf(b, ungrouped, a)).map { it.key })
        assertEquals(false, canCompareGroups(listOf(a, ungrouped)))
        assertEquals(false, canCompareGroups(listOf(a, a, ungrouped)))
        assertEquals(true, canCompareGroups(listOf(a, b, ungrouped)))
    }

    @Test
    fun missingComparisonValuesAreExplicitWithoutInventingData() {
        assertEquals("未分析", comparisonText(null))
        assertEquals("未分析", comparisonText(ComparisonCell(" ")))
        assertEquals("材料里未见", comparisonText(ComparisonCell(null, status = CellStatus.ABSENT)))
        assertEquals("卖家原文", comparisonText(ComparisonCell("卖家原文", materialId="m", quote="卖家原文", status = CellStatus.PRESENT)))
    }

    @Test
    fun comparisonDimensionsMatchP66() {
        assertEquals(listOf("价格", "运费", "保修", "退换", "发货", "发票"),
            ComparisonDimension.entries.map { it.title })
    }
}
