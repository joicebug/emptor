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
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import com.emptor.engine.pipeline.Pipeline
import com.emptor.engine.view.ViewBuilder
import org.json.JSONObject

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
    fun `用户手输的说明在材料清单里标成 USER_NOTE`() = runBlocking {
        val sessionId = ok(api.createSession("来源身份"))
        val jobId = ok(api.submitMaterials(sessionId, listOf(SubmitItem(kind = "TEXT", text = "卖家说包邮", trigger = "USER_PASTE"))))
        await(jobId)

        val materials = ok(api.getMaterials(sessionId))

        assertEquals(1, materials.size)
        assertEquals("USER_NOTE", materials.single().provenance)
    }

    @Test
    fun `显式标成 OBSERVED 的内容不被当成用户说明`() = runBlocking {
        val sessionId = ok(api.createSession("来源身份"))
        val jobId = ok(
            api.submitMaterials(
                sessionId,
                listOf(SubmitItem(kind = "TEXT", text = "4500包邮的", trigger = "USER_SHARE", provenance = "OBSERVED")),
            ),
        )
        await(jobId)

        val materials = ok(api.getMaterials(sessionId))

        assertEquals("OBSERVED", materials.single().provenance)
    }

    @Test
    fun `listPoints 校验会话存在`() {
        val result = api.listPoints("ses_20260101_zz")
        assertEquals("E_SESSION_MISSING", (result as EngineResult.Err).code)
    }

    @Test
    fun `C 手动读屏包入库并进入分析任务`() = runBlocking {
        val store = MaterialStore(root)
        val pipeline = Pipeline(ViewBuilder(root), store::bySession, root)
        val engine = EngineApiImpl(root, uriReader = { null }, pipeline = pipeline)
        val sid = ok(engine.createSession("采集测试"))
        val folder = File(root, "materials/$sid").apply { mkdirs() }
        val raw = File(folder, "cap_test.json")
        raw.writeText("""{"root":{"cls":"android.widget.TextView","vid":"","text":"包邮","desc":"","box":[0,0,100,100],"click":false,"children":[]},"truncated":false}""")
        File(folder, "cap_test.bundle.json").writeText(JSONObject()
            .put("schema_version", "1.0").put("session_id", sid)
            .put("source_app", "com.android.chrome").put("captured_at", 1L)
            .put("source_kind", "A11Y_TREE").put("trigger", "USER_CAPTURE")
            .put("raw_path", "materials/$sid/${raw.name}").put("masked", 0).toString())
        val jobId = ok(engine.analyzeCapturedMaterials(sid))
        withTimeout(5_000) {
            while (ok(engine.getJobStatus(jobId)).state in listOf(JobState.QUEUED, JobState.RUNNING)) delay(20)
        }
        assertEquals(JobState.DONE, ok(engine.getJobStatus(jobId)).state)
        val material = ok(engine.getMaterials(sid)).single()
        assertEquals("A11Y_TREE", material.kind)
        assertEquals("PROMOTED", material.state)
        assertEquals(1, pipeline.loadReport(jobId, sid)?.viewed)
        assertTrue(ok(engine.getMaterialText(material.materialId)).contains("包邮"))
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

    @Test
    fun `同一份材料的多条原因聚合为一份材料、多条原因`() {
        val jobs = JobStore(root)
        val job = jobs.create("ses_20261118_a2")
        jobs.done(
            job.jobId,
            skipped = listOf(
                "mt_0002: E_IMAGE_BROKEN 这张图损坏或不是有效图片",
                "mt_0002: 尚未配置模型，原始材料已保存",
                "mt_0003: E_NO_IMAGE 图片暂时读不了（这台机器没配 OCR）",
            ),
            truncated = listOf("mt_0001"),
        )

        val status = ok(api.getJobStatus(job.jobId))

        // E06：抬头口径是「3 份材料，4 条原因」，不是把 3 条原因说成 3 份料
        assertEquals(3, status.problemMaterials)
        assertEquals(4, status.problemReasons)
        // 明细不合并：A 要能逐条展开，折叠是 A 的事
        assertEquals(3, status.skipped.size)
    }

    @Test
    fun `全局提示不冒充材料问题：进 notices，不进 skipped`() {
        val jobs = JobStore(root)
        val job = jobs.create("ses_20261118_a3")
        jobs.done(
            job.jobId,
            skipped = listOf(
                "mt_0002: E_NO_IMAGE 图片没有 OCR 引擎",
                // 校验器丢了一条找不到出处的结论：是全局提示，不是哪份材料没分析到
                "查证丢弃 1 条候选（2 处出处）",
            ),
        )

        val status = ok(api.getJobStatus(job.jobId))

        assertEquals(1, status.skipped.size)
        assertEquals("mt_0002", status.skipped.single().materialId)
        assertEquals(listOf("查证丢弃 1 条候选（2 处出处）"), status.notices)
        // 抬头只数真实材料问题：1 份材料、1 条原因，不是 2 份
        assertEquals(1, status.problemMaterials)
        assertEquals(1, status.problemReasons)
    }

    @Test
    fun `分析过的材料能取逐行识别结果`() = runBlocking {
        val store = MaterialStore(root)
        val pipeline = Pipeline(ViewBuilder(root), store::bySession, root)
        val engine = EngineApiImpl(root, uriReader = { null }, pipeline = pipeline)
        val sid = ok(engine.createSession("逐行"))
        val jobId = ok(
            engine.submitMaterials(
                sid,
                listOf(SubmitItem(kind = "TEXT", text = "4500包邮的\n保修三个月", trigger = "USER_PASTE")),
            ),
        )
        withTimeout(5_000) {
            while (ok(engine.getJobStatus(jobId)).state in listOf(JobState.QUEUED, JobState.RUNNING)) delay(20)
        }

        val material = ok(engine.getMaterials(sid)).single()
        val lines = ok(engine.getMaterialLines(material.materialId))

        assertEquals("TEXT", lines.kind)
        assertEquals("text-1.0", lines.extractorVersion)
        assertTrue(lines.lines.any { it.text.contains("4500") })
        // TEXT 没有图片坐标：A 只能按顺序对照，不能画框
        assertTrue(lines.lines.all { it.box == null })
    }

    @Test
    fun `没分析过的材料取逐行结果报未生成`() {
        val sid = ok(api.createSession("未分析"))
        val material = MaterialStore(root).stageText(sid, "com.test", "还没核对", "USER_PASTE")

        val result = api.getMaterialLines(material.materialId)

        assertTrue(result is EngineResult.Err)
        // 不现场重跑 OCR：这次的框和之后分析出来的对不上
        assertEquals("E_NOT_FOUND", (result as EngineResult.Err).code)
    }

    private suspend fun await(jobId: String): JobStatus {
        var status: JobStatus? = null
        withTimeout(5_000) {
            do {
                status = ok(api.getJobStatus(jobId))
                if (status!!.state in listOf(JobState.QUEUED, JobState.RUNNING)) delay(20)
            } while (status!!.state in listOf(JobState.QUEUED, JobState.RUNNING))
        }
        return status!!
    }

    private fun <T> ok(result: EngineResult<T>): T = when (result) {
        is EngineResult.Ok -> result.data
        is EngineResult.Err -> throw AssertionError("期望成功，实际 ${result.code}：${result.message}")
    }
}
