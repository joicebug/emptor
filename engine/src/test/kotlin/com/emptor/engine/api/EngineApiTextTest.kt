package com.emptor.engine.api

import com.emptor.engine.store.JobStore
import com.emptor.engine.store.MaterialStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 接口④ 的两条新增读接口与任务摘要（2026-11-18，按 A 的 `A_TO_D_DECISIONS` 落地）。
 */
class EngineApiTextTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val root: File get() = tmp.root
    private val api: EngineApiImpl by lazy { EngineApiImpl(root, uriReader = { null }) }

    @Test
    fun `TEXT 材料能取回全文`() {
        val sessionId = ok(api.createSession("取全文"))
        val material = MaterialStore(root).stageText(sessionId, "com.test", "4500包邮的，七天可退", "USER_PASTE")

        val text = ok(api.getMaterialText(material.materialId))

        assertEquals("4500包邮的，七天可退", text)
    }

    @Test
    fun `图片材料没有可读原文`() {
        val sessionId = ok(api.createSession("取全文"))
        val material = MaterialStore(root).stageImage(
            sessionId = sessionId,
            sourceApp = "com.test",
            bytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47),
            trigger = "USER_CAPTURE",
        )

        val result = api.getMaterialText(material.materialId)

        assertTrue(result is EngineResult.Err)
        // P36：图片不是「没有图」而是「没有可读的原文」，故用 E_NO_TEXT——A 据此提示
        // 「这张图得你自己看」，而不是「图丢了，重新传」。
        assertEquals("E_NO_TEXT", (result as EngineResult.Err).code)
    }

    @Test
    fun `材料不存在报 NOT_FOUND`() {
        val result = api.getMaterialText("mt_9999")
        assertEquals("E_NOT_FOUND", (result as EngineResult.Err).code)
    }

    @Test
    fun `还没跑过减法时 listPoints 是空列表`() {
        val sessionId = ok(api.createSession("空"))
        assertEquals(emptyList<ConfirmPoint>(), ok(api.listPoints(sessionId)))
    }

    @Test
    fun `listPoints 校验会话存在`() {
        val result = api.listPoints("ses_20260101_zz")
        assertEquals("E_SESSION_MISSING", (result as EngineResult.Err).code)
    }

    @Test
    fun `任务摘要带回没分析到的材料与截断标记`() {
        val jobs = JobStore(root)
        val job = jobs.create("ses_20261118_a1")
        jobs.done(
            job.jobId,
            skipped = listOf("mt_0002: E_NO_IMAGE 图片没有 OCR 引擎"),
            truncated = listOf("mt_0001"),
        )

        val status = ok(api.getJobStatus(job.jobId))

        assertEquals(JobState.DONE, status.state)
        assertNull(status.error)
        assertEquals(1, status.skipped.size)
        assertEquals("mt_0002", status.skipped.single().materialId)
        assertTrue(status.skipped.single().reason.contains("E_NO_IMAGE"))
        assertEquals(listOf("mt_0001"), status.truncated)
    }

    private fun <T> ok(result: EngineResult<T>): T = when (result) {
        is EngineResult.Ok -> result.data
        is EngineResult.Err -> throw AssertionError("期望成功，实际 ${result.code}：${result.message}")
    }
}