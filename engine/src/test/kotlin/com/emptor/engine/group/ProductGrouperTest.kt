package com.emptor.engine.group

import com.emptor.engine.store.MaterialStore
import com.emptor.engine.store.SOURCE_MANUAL
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * D1 的三条验收：同商品滚多页不分裂、两个商品不合并、没有标题也没有前序的材料进未归类。
 * 另加一条：用户手动改过的组，重算不许覆盖。
 */
class ProductGrouperTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val session = "ses_20261130_p1"

    private lateinit var materialsDir: File
    private lateinit var store: MaterialStore
    private lateinit var grouper: ProductGrouper

    private fun build() {
        materialsDir = tmp.newFolder("materials")
        store = MaterialStore(materialsDir) { true }
        grouper = ProductGrouper(store, GroupStore(materialsDir))
    }

    private fun text(title: String, page: Int): String = "$title\n第 $page 页参数"

    @Test
    fun sameProductAcrossPagesStaysOneGroup() {
        build()
        repeat(5) { page -> store.stageText(session, "local", text("联想 R7000 2024 拯救者", page), "USER_PASTE") }

        val result = grouper.assign(session)

        assertEquals(1, result.groups.size)
        assertEquals(5, result.materialGroups.size)
        assertEquals(0, result.ungrouped)
    }

    @Test
    fun twoProductsDoNotMerge() {
        build()
        repeat(3) { page -> store.stageText(session, "local", text("联想 R7000 2024 拯救者", page), "USER_PASTE") }
        repeat(3) { page -> store.stageText(session, "local", text("惠普 战66 七代", page), "USER_PASTE") }

        val result = grouper.assign(session)

        assertEquals(2, result.groups.size)
        assertEquals(
            setOf("联想 R7000 2024 拯救者", "惠普 战66 七代"),
            result.groups.map { it.title }.toSet(),
        )
    }

    @Test
    fun materialWithoutTitleAndPredecessorGoesUngrouped() {
        build()
        // 会话第一份就是图片：没有标题、没有前序，不许猜组。
        store.stageImage(session, "local", byteArrayOf(1, 2, 3), "USER_PASTE")

        val result = grouper.assign(session)

        assertTrue(result.groups.isEmpty())
        assertEquals(1, result.ungrouped)
        assertTrue(result.materialGroups.isEmpty())
    }

    @Test
    fun manualGroupSurvivesRecompute() {
        build()
        val first = store.stageText(session, "local", text("联想 R7000 2024 拯救者", 0), "USER_PASTE")
        grouper.assign(session)
        store.setProductGroups(session, mapOf(first.materialId to "g_0002"), SOURCE_MANUAL)

        val again = grouper.assign(session)

        val saved = store.bySession(session).first { it.materialId == first.materialId }
        assertEquals("g_0002", saved.productKey)
        assertEquals(SOURCE_MANUAL, saved.productKeySource)
        assertTrue(again.groups.any { it.groupKey == "g_0002" })
    }
}