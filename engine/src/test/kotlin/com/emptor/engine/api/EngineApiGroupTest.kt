package com.emptor.engine.api

import com.emptor.engine.group.GroupStore
import com.emptor.engine.group.ProductGrouper
import com.emptor.engine.store.MaterialStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** 2026-11-30 D3：商品组三接口与统计字段。 */
class EngineApiGroupTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val root: File get() = tmp.root
    private val api: EngineApiImpl by lazy { EngineApiImpl(root, uriReader = { null }) }

    private fun twoProducts(): Pair<String, Pair<String, String>> {
        val sessionId = ok(api.createSession("两商品"))
        val store = MaterialStore(root) { true }
        val a = store.stageText(sessionId, "com.test", "联想 R7000 2024", "USER_PASTE")
        val b = store.stageText(sessionId, "com.test", "戴尔 灵越 2025", "USER_PASTE")
        ProductGrouper(store, GroupStore(root)).assign(sessionId)
        return sessionId to (a.materialId to b.materialId)
    }

    @Test
    fun `分组后 listGroups 带统计、getMaterials 带标题与归属`() {
        val (sessionId, ids) = twoProducts()

        val groups = ok(api.listGroups(sessionId))
        assertEquals(2, groups.size)
        assertEquals(listOf(1, 1), groups.map { it.materialCount })
        assertTrue(groups.all { it.pendingCount == 0 })

        val materials = ok(api.getMaterials(sessionId))
        assertEquals("联想 R7000 2024", materials.first { it.materialId == ids.first }.title)
        assertNotNull(materials.first { it.materialId == ids.first }.groupKey)
    }

    @Test
    fun `改归属后统计变化，未知组报 NOT_FOUND`() {
        val (sessionId, ids) = twoProducts()
        val target = ok(api.listGroups(sessionId)).first().groupKey
        val sourceGroup = ok(api.listGroups(sessionId)).first { it.groupKey != target }.groupKey

        ok(api.setMaterialGroup(sessionId, listOf(ids.second), target))

        val after = ok(api.listGroups(sessionId))
        assertEquals(2, after.first { it.groupKey == target }.materialCount)
        assertEquals(0, after.first { it.groupKey == sourceGroup }.materialCount)

        val err = api.setMaterialGroup(sessionId, listOf(ids.first), "g_9999")
        assertEquals("E_NOT_FOUND", (err as EngineResult.Err).code)

        val missing = api.setMaterialGroup(sessionId, listOf("mt_9999"), null)
        assertEquals("E_NOT_FOUND", (missing as EngineResult.Err).code)
    }

    @Test
    fun `没有抽点结果时横表六行全空`() {
        val (sessionId, _) = twoProducts()

        val table = ok(api.getGroupTable(sessionId))

        assertEquals(6, table.rows.size)
        assertEquals(listOf("PRICE", "SHIPPING", "WARRANTY", "RETURNS", "DISPATCH", "INVOICE"), table.rows.map { it.dim })
        assertTrue(table.rows.all { row -> row.cells.all { it.value == null && it.materialId == null } })
    }

    @Test
    fun `listSessions 带商品数`() {
        val (sessionId, _) = twoProducts()

        val sessions = ok(api.listSessions())

        assertEquals(2, sessions.first { it.sessionId == sessionId }.groupCount)
        assertEquals(0, sessions.first { it.sessionId == sessionId }.pendingCount)
    }

    @Test
    fun `未归类材料在 listGroups 末尾单列一行`() {
        val (sessionId, ids) = twoProducts()

        ok(api.setMaterialGroup(sessionId, listOf(ids.first), null))

        val groups = ok(api.listGroups(sessionId))
        val ungrouped = groups.last()
        assertEquals("UNGROUPED", ungrouped.groupKey)
        assertEquals("未归类", ungrouped.title)
        assertEquals(1, ungrouped.materialCount)
        assertEquals(0, ungrouped.pendingCount)
    }

    private fun <T> ok(result: EngineResult<T>): T = when (result) {
        is EngineResult.Ok -> result.data
        is EngineResult.Err -> throw AssertionError("期望成功，实际 ${result.code}：${result.message}")
    }
}