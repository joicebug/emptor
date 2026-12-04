package com.emptor.engine.api

import com.emptor.engine.group.GroupStore
import com.emptor.engine.group.ProductGrouper
import com.emptor.engine.store.MaterialStore
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.UUID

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

    @Test
    fun `定向抓屏固定归属，同组重试幂等且其他组不能抢走`() = runBlocking {
        val (sessionId, _) = twoProducts()
        val (groupA, groupB) = ok(api.listGroups(sessionId))
        val bundle = screenshotBundle(sessionId)
        assertEquals(2, ok(api.getMaterials(sessionId)).size)

        val captured = ok(api.saveProductCapture(sessionId, groupA.groupKey, bundle))
        assertEquals(captured, ok(api.saveProductCapture(sessionId, groupA.groupKey, bundle)))
        val error = api.saveProductCapture(sessionId, groupB.groupKey, screenshotBundle(sessionId))
        assertEquals("E_INVALID_ACTION", (error as EngineResult.Err).code)

        val store = MaterialStore(root) { true }
        ProductGrouper(store, GroupStore(root)).assign(sessionId)
        val materials = ok(api.getMaterials(sessionId))
        assertEquals(3, materials.size)
        assertEquals(groupA.groupKey, materials.single { it.materialId == captured }.groupKey)
        assertEquals("STAGING", materials.single { it.materialId == captured }.state)
    }

    @Test
    fun `过期商品组与结束交易都拒收抓屏`() = runBlocking {
        val (sessionId, _) = twoProducts()
        val group = ok(api.listGroups(sessionId)).first().groupKey
        val bundle = screenshotBundle(sessionId)
        val missing = api.saveProductCapture(sessionId, "g_missing", bundle)
        assertEquals("E_NOT_FOUND", (missing as EngineResult.Err).code)

        ok(api.endSession(sessionId))
        val ended = api.saveProductCapture(sessionId, group, bundle)
        assertEquals("E_SESSION_ENDED", (ended as EngineResult.Err).code)
        assertEquals(2, ok(api.getMaterials(sessionId)).size)
    }

    private fun screenshotBundle(sessionId: String): String {
        val folder = File(root, "$PRODUCT_CAPTURE_HANDOFF/materials/$sessionId").apply { mkdirs() }
        val stem = "cap_${UUID.randomUUID()}"
        val raw = File(folder, "$stem.png").apply { writeBytes(byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47)) }
        return File(folder, "$stem.bundle.json").apply {
            writeText(JSONObject()
                .put("schema_version", "1.0").put("session_id", sessionId)
                .put("source_app", "com.android.chrome").put("captured_at", 1L)
                .put("source_kind", "IMAGE").put("trigger", "USER_CAPTURE")
                .put("raw_path", "materials/$sessionId/${raw.name}").put("masked", 0).toString())
        }.name
    }

    private fun <T> ok(result: EngineResult<T>): T = when (result) {
        is EngineResult.Ok -> result.data
        is EngineResult.Err -> throw AssertionError("期望成功，实际 ${result.code}：${result.message}")
    }
}
