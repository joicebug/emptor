package com.emptor.app

import com.emptor.app.ui.products.ComparisonCell
import com.emptor.app.ui.products.ComparisonDimension
import com.emptor.app.ui.products.ProductMaterialSection
import com.emptor.app.ui.products.comparisonText
import com.emptor.app.ui.products.ungroupedFirst
import org.junit.Assert.assertEquals
import org.junit.Test

class ProductPresentationTest {
    @Test
    fun ungroupedIsFirstWithoutReorderingRealGroups() {
        val groups = listOf(
            ProductMaterialSection("b", "商品 B", emptyList()),
            ProductMaterialSection(null, "", emptyList()),
            ProductMaterialSection("a", "商品 A", emptyList()),
        )
        assertEquals(listOf(null, "b", "a"), ungroupedFirst(groups).map { it.groupKey })
    }

    @Test
    fun missingComparisonValuesAreExplicitWithoutInventingData() {
        assertEquals("—（没写）", comparisonText(null))
        assertEquals("—（没写）", comparisonText(ComparisonCell(" ")))
        assertEquals("卖家原文", comparisonText(ComparisonCell("卖家原文")))
    }

    @Test
    fun comparisonDimensionsMatchP66() {
        assertEquals(listOf("价格", "运费", "保修", "退换", "发货", "发票"),
            ComparisonDimension.entries.map { it.title })
    }
}
