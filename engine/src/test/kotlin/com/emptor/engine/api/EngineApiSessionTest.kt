package com.emptor.engine.api

import com.emptor.engine.store.MaterialStore
import com.emptor.engine.store.SessionStore
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 删除交易是软删除：列表里消失、不再收新材料，但材料与原文留在本机，不做自动清理。
 * 用户 2026-12-17 要求「会话列表里要有删除」，这是那条需求落到接口④的边界。
 */
class EngineApiSessionTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val root: File get() = tmp.root
    private val api: EngineApiImpl by lazy { EngineApiImpl(root, uriReader = { null }) }

    @Test
    fun `删除后列表不再返回该交易`() {
        val keep = ok(api.createSession("留下"))
        val gone = ok(api.createSession("删掉"))

        ok(api.deleteSession(gone))

        val listed = ok(api.listSessions()).map { it.sessionId }
        assertEquals(listOf(keep), listed)
        assertFalse(listed.contains(gone))
    }

    @Test
    fun `删除不销毁材料与原文，只是不再接新材料`() {
        val sessionId = ok(api.createSession("留料"))
        val material = MaterialStore(root).stageText(sessionId, "com.test", "到手 1999，七天可退", "USER_PASTE")
        assertEquals(1, ok(api.getMaterials(sessionId)).size)

        ok(api.deleteSession(sessionId))

        // 库里还在：索引行没被删，原文也还读得回来
        val rows = MaterialStore(root).bySession(sessionId)
        assertEquals(1, rows.size)
        assertEquals(material.materialId, rows.single().materialId)
        assertNotNull(ok(api.getMaterialText(material.materialId)))

        // 但已经不接受新材料
        val append = runBlocking {
            api.submitMaterials(
                sessionId,
                listOf(SubmitItem(kind = "TEXT", text = "再来一条", trigger = "USER_PASTE", provenance = "SHARED")),
            )
        }
        assertTrue(append is EngineResult.Err)
    }

    @Test
    fun `重复删除报会话不存在，原始行仍留在文件里`() {
        val sessionId = ok(api.createSession("删两次"))

        ok(api.deleteSession(sessionId))
        val second = api.deleteSession(sessionId)
        assertTrue(second is EngineResult.Err)
        assertEquals("E_SESSION_MISSING", (second as EngineResult.Err).code)
        assertNull(ok(api.listSessions()).firstOrNull { it.sessionId == sessionId })

        // 软删的痕迹在 sessions.json 里，误删时能照着这一行手工恢复
        val index = JSONObject(File(root, "sessions.json").readText(Charsets.UTF_8))
        val rows = index.getJSONArray("sessions")
        val row = (0 until rows.length()).map { rows.getJSONObject(it) }
            .first { it.getString("session_id") == sessionId }
        assertTrue(row.optLong("deleted_at") > 0)
        assertNull(SessionStore(root).get(sessionId))
    }

    private fun <T> ok(result: EngineResult<T>): T = when (result) {
        is EngineResult.Ok -> result.data
        is EngineResult.Err -> throw AssertionError("期望成功，实际 ${result.code}: ${result.message}")
    }
}
