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
 * 分组器的验收：同商品滚多页不分裂、两个商品不合并、结构无关的页面不打断链条、
 * 没有标题也没有前序的材料进未归类；用户手动改过的组，重算不许覆盖。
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

    /** 一份读屏树：每个 vid 一个子节点，标题放在第一个节点的 text 上。 */
    private fun tree(vids: List<String>, title: String): ByteArray {
        val nodes = vids.mapIndexed { index, vid ->
            val body = if (index == 0) title else ""
            """{"vid":"$vid","text":"$body","children":[]}"""
        }
        return """{"root":{"vid":"","text":"","children":[${nodes.joinToString(",")}]},"truncated":false}"""
            .toByteArray(Charsets.UTF_8)
    }

    private fun stageTree(vids: List<String>, title: String, at: Long) {
        store.stageBytes(
            sessionId = session,
            sourceApp = "com.taobao.taobao",
            sourceKind = MaterialStore.KIND_A11Y_TREE,
            extension = "json",
            bytes = tree(vids, title),
            trigger = "USER_CAPTURE",
            capturedAt = at,
        )
    }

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

    /** 淘宝详情页首屏的「第一个 text」常是区块碎片；结构骨架没变就仍算同一商品。 */
    @Test
    fun structuralOverlapKeepsFragmentedTitlesTogether() {
        build()
        val skeleton = listOf("id/tab_bar", "id/shop_card", "id/price_area", "id/detail_root", "id/buy_bar")
        stageTree(skeleton, "直播讲解", 1_000L)
        stageTree(skeleton + "id/spec_root", "参数规格", 2_000L)
        stageTree(skeleton + "id/cert_root", "机构认证", 3_000L)

        val result = grouper.assign(session)

        assertEquals(1, result.groups.size)
        assertEquals(3, result.materialGroups.size)
        assertEquals(0, result.ungrouped)
    }

    @Test
    fun differentSkeletonStartsNewGroup() {
        build()
        stageTree(listOf("id/a1", "id/a2", "id/a3", "id/a4"), "联想 R7000 2024", 1_000L)
        stageTree(listOf("id/b1", "id/b2", "id/b3", "id/b4"), "惠普 战66 七代", 2_000L)

        val result = grouper.assign(session)

        assertEquals(2, result.groups.size)
        assertEquals(0, result.ungrouped)
    }

    /** 加载中/弹窗页（节点很少）不进组，也不许把前后同一商品的链条切断。 */
    @Test
    fun tinyTreeDoesNotBreakTheChain() {
        build()
        val skeleton = listOf("id/tab_bar", "id/shop_card", "id/price_area", "id/buy_bar")
        stageTree(skeleton, "联想 R7000 2024", 1_000L)
        stageTree(listOf("id/loading"), "", 1_500L)
        stageTree(skeleton, "参数规格", 2_000L)

        val result = grouper.assign(session)

        assertEquals(1, result.groups.size)
        assertEquals(2, result.materialGroups.size)
        assertEquals(1, result.ungrouped)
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

    @Test
    fun untitledPagesWithOutOfOrderTimesStayTogether() {
        build()
        stageTree((1..20).map { "v$it" }, "", 3_000L)
        stageTree((21..40).map { "w$it" }, "", 1_000L)
        stageTree((41..60).map { "x$it" }, "", 2_000L)

        val result = grouper.assign(session)

        assertEquals(1, result.groups.size)
        assertEquals(3, result.materialGroups.size)
    }
}