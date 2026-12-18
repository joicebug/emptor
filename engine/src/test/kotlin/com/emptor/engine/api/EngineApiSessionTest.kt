package com.emptor.engine.api

import com.emptor.engine.store.JobStore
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
 * 删除交易是硬删除：会话连同材料原文、索引行、任务记录、视图与报告一起从本机清理，
 * 不可恢复；有处理中任务时拒绝。
 */
class EngineApiSessionTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val root: File get() = tmp.root
    private val api: EngineApiImpl by lazy { EngineApiImpl(root, uriReader = { null }) }

    @Test
    fun `删除后列表不再返回该交易，材料与落盘产物一并清理`() {
        val keep = ok(api.createSession("留下"))
        val gone = ok(api.createSession("删掉"))
        val material = MaterialStore(root).stageText(gone, "com.test", "到手 1999，七天可退", "USER_PASTE")
        val keepMaterial = MaterialStore(root).stageText(keep, "com.test", "留下的材料", "USER_PASTE")

        // 造齐会话级产物：任务行、视图、流水线报告、提示层报告、抓屏交接包
        val jobs = JobStore(root)
        val goneJob = jobs.create(gone)
        jobs.done(goneJob.jobId)
        val keepJob = jobs.create(keep)
        jobs.done(keepJob.jobId)
        arrayOf(
            "views/$gone/material.json",
            "reports/materials/$gone/pipeline_job.json",
            "reports/precautions/$gone.json",
            "reports/precautions/$gone.use_case.json",
            "product-capture/materials/$gone/handoff.json",
        ).forEach { relative ->
            val file = File(root, relative)
            file.parentFile?.mkdirs()
            file.writeText("{}", Charsets.UTF_8)
        }

        ok(api.deleteSession(gone))

        val listed = ok(api.listSessions()).map { it.sessionId }
        assertEquals(listOf(keep), listed)
        assertFalse(listed.contains(gone))

        // 材料索引与原文目录都没了，其他会话不受影响
        assertTrue(MaterialStore(root).bySession(gone).isEmpty())
        assertFalse(File(root, "materials/$gone").exists())
        assertEquals(listOf(keepMaterial.materialId), MaterialStore(root).bySession(keep).map { it.materialId })
        assertTrue(File(root, "materials/$keep").exists())
        assertNotNull(ok(api.getMaterialText(keepMaterial.materialId)))

        // 会话行与任务行删除，其他任务保留
        val index = JSONObject(File(root, "sessions.json").readText(Charsets.UTF_8))
        val rows = index.getJSONArray("sessions")
        assertFalse((0 until rows.length()).any { rows.getJSONObject(it).getString("session_id") == gone })
        assertTrue(jobs.forSession(gone).isEmpty())
        assertNotNull(jobs.get(keepJob.jobId))
        assertNull(SessionStore(root).get(gone))

        // 视图/报告/抓屏交接目录与文件删除
        listOf(
            "views/$gone",
            "reports/materials/$gone",
            "reports/precautions/$gone.json",
            "reports/precautions/$gone.use_case.json",
            "product-capture/materials/$gone",
        ).forEach { relative ->
            assertFalse("应该被清理：$relative", File(root, relative).exists())
        }

        // 删掉后再操作一律报会话不存在
        val fetch = api.getMaterials(gone)
        assertTrue(fetch is EngineResult.Err)
        assertEquals("E_SESSION_MISSING", (fetch as EngineResult.Err).code)
        assertEquals("E_NOT_FOUND", (api.getMaterialText(material.materialId) as EngineResult.Err).code)
        val append = runBlocking {
            api.submitMaterials(
                gone,
                listOf(SubmitItem(kind = "TEXT", text = "再来一条", trigger = "USER_PASTE", provenance = "SHARED")),
            )
        }
        assertEquals("E_SESSION_MISSING", (append as EngineResult.Err).code)
    }

    @Test
    fun `重复删除报会话不存在，会话索引里不留该行`() {
        val sessionId = ok(api.createSession("删两次"))

        ok(api.deleteSession(sessionId))
        val second = api.deleteSession(sessionId)
        assertTrue(second is EngineResult.Err)
        assertEquals("E_SESSION_MISSING", (second as EngineResult.Err).code)
        assertNull(ok(api.listSessions()).firstOrNull { it.sessionId == sessionId })

        val index = JSONObject(File(root, "sessions.json").readText(Charsets.UTF_8))
        val rows = index.getJSONArray("sessions")
        assertFalse((0 until rows.length()).any { rows.getJSONObject(it).getString("session_id") == sessionId })
        assertNull(SessionStore(root).get(sessionId))
    }

    @Test
    fun `有处理中任务时拒绝删除，会话与材料仍在`() {
        val sessionId = ok(api.createSession("正在处理"))
        MaterialStore(root).stageText(sessionId, "com.test", "材料", "USER_PASTE")
        val job = JobStore(root).create(sessionId)

        val result = api.deleteSession(sessionId)
        assertTrue(result is EngineResult.Err)
        assertEquals("E_JOB_BUSY", (result as EngineResult.Err).code)
        assertNotNull(ok(api.listSessions()).firstOrNull { it.sessionId == sessionId })
        assertEquals(1, ok(api.getMaterials(sessionId)).size)
        assertEquals(job.jobId, JobStore(root).forSession(sessionId).single().jobId)
    }

    private fun <T> ok(result: EngineResult<T>): T = when (result) {
        is EngineResult.Ok -> result.data
        is EngineResult.Err -> throw AssertionError("期望成功，实际 ${result.code}: ${result.message}")
    }
}
