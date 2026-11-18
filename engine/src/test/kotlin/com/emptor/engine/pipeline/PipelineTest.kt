package com.emptor.engine.pipeline

import com.emptor.engine.analyze.AnalysisService
import com.emptor.engine.analyze.Analyzer
import com.emptor.engine.analyze.DirTextSource
import com.emptor.engine.analyze.FakeModelClient
import com.emptor.engine.analyze.PromptRepository
import com.emptor.engine.analyze.SchemaRepository
import com.emptor.engine.store.MaterialStore
import com.emptor.engine.verify.Verifier
import com.emptor.engine.verify.VerifyService
import com.emptor.engine.view.Fixtures
import com.emptor.engine.view.ViewBuilder
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 六步链：落盘之后接着跑到 ⑤，每一步的成败都要在报告里看得见。
 *
 * 这里用真 [AnalysisService]／[VerifyService]（假模型 + 真提示词），因为它们之间的接缝
 * 才是要验的东西；`CompareService` 单独测，这里不重复。
 */
class PipelineTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var root: File
    private lateinit var store: MaterialStore
    private lateinit var viewBuilder: ViewBuilder
    private lateinit var prompts: PromptRepository
    private lateinit var schemas: SchemaRepository

    private val goldenPoints: String by lazy {
        File(Fixtures.repoRoot, "contracts/fixtures/used-camera/points/mt_0003.points.json")
            .readText(Charsets.UTF_8)
    }

    @Before
    fun setUp() {
        root = tmp.newFolder("engine")
        store = MaterialStore(root)
        viewBuilder = ViewBuilder(root)
        prompts = PromptRepository(DirTextSource(File(Fixtures.repoRoot, "prompts")))
        schemas = SchemaRepository(DirTextSource(File(Fixtures.repoRoot, "contracts/schemas")))
    }

    private fun analysis(respond: (String, String) -> String = { _, _ -> goldenPoints }) =
        AnalysisService(root, viewBuilder, Analyzer(FakeModelClient(respond), prompts, schemas))

    /** golden 是 mt_0003 的点；换到实际材料号与页型上，否则 Analyzer 的一致性检查会整条拒绝。 */
    private fun goldenFor(viewJson: String): String {
        val view = org.json.JSONObject(viewJson)
        val id = view.optString("material_id", "mt_0003")
        val pageKind = view.optString("page_kind", "").ifBlank { "OTHER" }
        return org.json.JSONObject(goldenPoints)
            .put("material_id", id)
            .put("page_kind", pageKind)
            .toString()
    }

    private fun pipeline(
        analysis: AnalysisService? = null,
        verify: VerifyService? = null,
        materialsOf: (String) -> List<com.emptor.engine.store.Material> = { sid -> store.bySession(sid) },
    ) = Pipeline(
        viewBuilder = viewBuilder,
        materialsOf = materialsOf,
        reportDir = root,
        analysis = analysis,
        verify = verify,
    )

    private fun stageText(sessionId: String = "ses_test", text: String = "卖家说包邮。\n保修两年。"): String =
        store.stageText(sessionId, "com.emptor.app", text, "USER_PASTE").materialId

    @Test
    fun `没配模型时只建 View，job 仍算成功`() = runBlocking {
        stageText()

        val report = pipeline().run("ses_test", "job_x")

        assertEquals(1, report.viewed)
        assertEquals(0, report.analyzed)
        assertTrue(report.failures.toString(), report.ok)
    }

    @Test
    fun `配了模型就把点算出来并落盘`() = runBlocking {
        val id = stageText()

        val report = pipeline(analysis = analysis { view, _ -> goldenFor(view) }).run("ses_test", "job_y")

        assertEquals(1, report.viewed)
        assertEquals(1, report.analyzed)
        assertTrue(report.failures.toString(), report.ok)
        assertTrue(File(root, "materials/ses_test/$id.points.json").isFile)
    }

    @Test
    fun `读屏树被截断时进报告的 truncated 列，不影响成败`() = runBlocking {
        val tree = """
            {"root":{"cls":"android.widget.FrameLayout","vid":"","text":"","desc":"",
            "box":[0,0,100,100],"click":false,"children":[]},"truncated":true}
        """.trimIndent()
        val id = store.stageBytes(
            "ses_test",
            "com.emptor.app",
            MaterialStore.KIND_A11Y_TREE,
            "json",
            tree.toByteArray(Charsets.UTF_8),
            "AUTO_CAPTURE",
        ).materialId

        val report = pipeline().run("ses_test", "job_trunc")

        assertEquals(1, report.viewed)
        assertEquals(listOf(id), report.truncated)
        assertTrue(report.failures.toString(), report.ok)
        // 报告落盘后读回来也要带着，不然 A 重启 App 就丢了
        assertEquals(listOf(id), pipeline().loadReport("job_trunc", "ses_test")!!.truncated)
    }

    @Test
    fun `图片没有 OCR 时记 skipped，不算失败`() = runBlocking {
        store.stageImage("ses_test", "com.emptor.app", byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47), "USER_CAPTURE")

        val report = pipeline(analysis = analysis()).run("ses_test", "job_img")

        assertEquals(0, report.viewed)
        assertTrue(report.skipped.toString(), report.skipped.any { it.contains("E_NO_IMAGE") })
        assertTrue(report.ok)
    }

    @Test
    fun `模型两次吐坏 JSON 时整条 job 失败且报告落盘`() = runBlocking {
        stageText()

        val report = pipeline(analysis = analysis { _, _ -> "这不是 JSON" }).run("ses_test", "job_bad")

        assertFalse(report.ok)
        assertTrue(report.failures.toString(), report.failures.any { it.contains("E_SCHEMA_INVALID") })

        val loaded = pipeline().loadReport("job_bad", "ses_test")
        assertNotNull(loaded)
        assertEquals(0, loaded!!.analyzed)
        assertTrue(loaded.failures.toString(), loaded.failures.isNotEmpty())
    }

    @Test
    fun `只跑本次新入库的材料`() = runBlocking {
        val first = stageText()
        val second = store.stageText("ses_test", "com.emptor.app", "第二份材料。", "USER_PASTE").materialId

        val report = pipeline().run("ses_test", "job_part", materialIds = listOf(second))

        assertEquals(1, report.viewed)
        assertEquals(first, store.bySession("ses_test").first().materialId)
    }

    @Test
    fun `④ 接上时空会话也不报错`() = runBlocking {
        val verify = VerifyService(
            materialsDir = root,
            viewBuilder = viewBuilder,
            analysis = analysis(),
            client = FakeModelClient { _, _ -> goldenPoints },
            prompts = prompts,
            verifier = Verifier(),
        )

        val report = pipeline(analysis = analysis(), verify = verify).run("ses_empty", "job_none")

        assertEquals(0, report.viewed)
        assertEquals(0, report.findings)
        assertTrue(report.ok)
    }
}