package com.emptor.engine.pipeline

import com.emptor.engine.analyze.AnalysisService
import com.emptor.engine.analyze.Analyzer
import com.emptor.engine.analyze.DirTextSource
import com.emptor.engine.analyze.FakeModelClient
import com.emptor.engine.analyze.ModelClient
import com.emptor.engine.analyze.PromptRepository
import com.emptor.engine.analyze.SchemaRepository
import com.emptor.engine.store.EngineFailure
import com.emptor.engine.store.ErrorCode
import com.emptor.engine.store.MaterialStore
import com.emptor.engine.verify.Finding
import com.emptor.engine.verify.FindingsStore
import com.emptor.engine.verify.MaterialRef
import com.emptor.engine.verify.Verifier
import com.emptor.engine.verify.VerifyService
import com.emptor.engine.view.Fixtures
import com.emptor.engine.view.OcrEngine
import com.emptor.engine.view.OcrResult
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
        grouper: com.emptor.engine.group.MaterialGrouper? = null,
        fallback: com.emptor.engine.group.MaterialGrouper? = null,
        grouperIsModel: Boolean = false,
        builder: ViewBuilder = viewBuilder,
    ) = Pipeline(
        viewBuilder = builder,
        materialsOf = materialsOf,
        reportDir = root,
        analysis = analysis,
        verify = verify,
        grouper = grouper,
        fallbackGrouper = fallback,
        grouperIsModel = grouperIsModel,
    )

    private fun stageText(sessionId: String = "ses_test", text: String = "卖家说包邮。\n保修两年。"): String =
        store.stageText(sessionId, "com.emptor.app", text, "USER_PASTE").materialId

    @Test
    fun `AI 归组失败退规则：报告标 RULE_FALLBACK，但这一轮不算失败`() = runBlocking {
        store.stageText("ses_f", "com.emptor.app", "联想 R7000 商品页\n价格 6999", "USER_PASTE")
        val groups = com.emptor.engine.group.GroupStore(root)
        val rule = com.emptor.engine.group.ProductGrouper(store, groups)
        val broken = object : com.emptor.engine.group.MaterialGrouper {
            override suspend fun reassign(sessionId: String): com.emptor.engine.group.GroupAssignment =
                throw IllegalStateException("模型吐了坏 JSON")
        }

        val report = pipeline(grouper = broken, fallback = rule, grouperIsModel = true)
            .run("ses_f", "job_f")

        // 降级不等于失败：材料都处理完了，用户还能看到商品分组（规则猜的）。
        // 但报告必须说清「这轮的分组不是模型判的」，否则跨商品误报会被当成模型结论。
        assertTrue(report.failures.toString(), report.ok)
        assertEquals(Pipeline.GROUPING_RULE_FALLBACK, report.groupingSource)
    }

    @Test
    fun `AI 归组与规则兜底都失败时 failure 串仍保留模型错误码`() = runBlocking {
        store.stageText("ses_gf", "com.emptor.app", "联想 R7000 商品页\n价格 6999", "USER_PASTE")
        val broken = object : com.emptor.engine.group.MaterialGrouper {
            override suspend fun reassign(sessionId: String): com.emptor.engine.group.GroupAssignment =
                throw EngineFailure(ErrorCode.MODEL_QUOTA, "模型调用失败（HTTP 402，余额或额度不足）：quota")
        }
        val brokenFallback = object : com.emptor.engine.group.MaterialGrouper {
            override suspend fun reassign(sessionId: String): com.emptor.engine.group.GroupAssignment =
                throw IllegalStateException("规则兜底也失败")
        }

        val report = pipeline(grouper = broken, fallback = brokenFallback, grouperIsModel = true)
            .run("ses_gf", "job_gf")

        assertFalse(report.ok)
        assertEquals(1, report.failures.size)
        assertTrue(
            "归组失败的 failure 串要带 E_MODEL_QUOTA，codeOf 才能透传：${report.failures}",
            report.failures.single().contains(ErrorCode.MODEL_QUOTA),
        )
        assertEquals(Pipeline.GROUPING_NONE, report.groupingSource)
    }

    @Test
    fun `规则兜底也没分出组：报告标 RULE_UNKNOWN，不装成降级成功`() = runBlocking {
        store.stageText("ses_u", "com.emptor.app", "某商品\n价格 100", "USER_PASTE")
        val broken = object : com.emptor.engine.group.MaterialGrouper {
            override suspend fun reassign(sessionId: String): com.emptor.engine.group.GroupAssignment =
                throw IllegalStateException("模型吐了坏 JSON")
        }
        // 规则兜底跑完了，但一个组都没分出来：这不是「有效兜底」，是「只能给 UNKNOWN」。
        // 两者混在一起统计，fallback_rate 会失真——后者等于没分组，④ 完全失去组内依据。
        val empty = object : com.emptor.engine.group.MaterialGrouper {
            override suspend fun reassign(sessionId: String): com.emptor.engine.group.GroupAssignment =
                com.emptor.engine.group.GroupAssignment(emptyList(), emptyMap(), 1, 0)
        }

        val report = pipeline(grouper = broken, fallback = empty, grouperIsModel = true)
            .run("ses_u", "job_u")

        assertTrue(report.failures.toString(), report.ok)
        assertEquals(Pipeline.GROUPING_RULE_UNKNOWN, report.groupingSource)
    }

    @Test
    fun `模型归组成功时报告标 AI`() = runBlocking {
        store.stageText("ses_ai", "com.emptor.app", "联想 R7000 商品页\n价格 6999", "USER_PASTE")
        val groups = com.emptor.engine.group.GroupStore(root)
        val ok = object : com.emptor.engine.group.MaterialGrouper {
            override suspend fun reassign(sessionId: String): com.emptor.engine.group.GroupAssignment =
                com.emptor.engine.group.GroupAssignment(emptyList(), emptyMap(), 0, 0)
        }

        val report = pipeline(grouper = ok, grouperIsModel = true).run("ses_ai", "job_ai")

        assertEquals(Pipeline.GROUPING_AI, report.groupingSource)
    }

    @Test
    fun `没配模型时只建 View，job 仍算成功`() = runBlocking {
        stageText()

        val report = pipeline().run("ses_test", "job_x")

        assertEquals(1, report.viewed)
        assertEquals(0, report.analyzed)
        assertTrue(report.failures.toString(), report.ok)
    }

    @Test
    fun `落盘后自动归组：不同商品分成两组`() = runBlocking {
        store.stageText("ses_g", "com.emptor.app", "联想 R7000 2024 商品页\n价格 6999", "USER_PASTE")
        store.stageText("ses_g", "com.emptor.app", "惠普 战66 商品页\n价格 5299", "USER_PASTE")
        val groups = com.emptor.engine.group.GroupStore(root)
        val grouper = com.emptor.engine.group.ProductGrouper(store, groups)

        val report = pipeline(grouper = grouper).run("ses_g", "job_g")

        assertTrue(report.failures.toString(), report.ok)
        assertEquals(2, groups.load("ses_g").size)
        assertEquals(2, store.bySession("ses_g").mapNotNull { it.productKey }.distinct().size)
    }

    @Test
    fun `运行期配置后重试离线材料并完成核验`() = runBlocking {
        val client = FakeModelClient { view, _ -> goldenFor(view) }
        val analyze = AnalysisService(root, viewBuilder, Analyzer(client, prompts, schemas))
        val verify = VerifyService(root, viewBuilder, analyze, client, prompts, Verifier())
        val compare = com.emptor.engine.compare.CompareService(root, client, prompts,
            com.emptor.engine.compare.ConfirmRules(emptyList()))
        val chain = Pipeline(viewBuilder, store::bySession, root, analyze, verify, compare)
        var configured = false
        val api = com.emptor.engine.api.EngineApiImpl(root, { null }, compare = compare,
            runtimePipeline = { if (configured) chain else null }, modelConfigured = { configured },
            materialStore = store)
        fun <T> ok(r: com.emptor.engine.api.EngineResult<T>): T =
            (r as com.emptor.engine.api.EngineResult.Ok<T>).data
        suspend fun await(id: String) {
            kotlinx.coroutines.withTimeout(5000) {
                while (ok(api.getJobStatus(id)).state in listOf(com.emptor.engine.api.JobState.QUEUED,
                        com.emptor.engine.api.JobState.RUNNING)) kotlinx.coroutines.delay(10)
            }
            assertEquals(com.emptor.engine.api.JobState.DONE, ok(api.getJobStatus(id)).state)
        }
        val sid = ok(api.createSession("回归测试"))
        val text = Fixtures.usedCamera("texts/mt_0003.txt").readText(Charsets.UTF_8)
        await(ok(api.submitMaterials(sid, listOf(com.emptor.engine.api.SubmitItem("TEXT", text = text)))))
        assertEquals(com.emptor.engine.api.AnalysisPhase.MODEL_REQUIRED, ok(api.getAnalysisStatus(sid)).phase)
        configured = true
        assertEquals(com.emptor.engine.api.AnalysisPhase.INCOMPLETE, ok(api.getAnalysisStatus(sid)).phase)
        await(ok(api.retryAnalysis(sid)))
        assertEquals(com.emptor.engine.api.AnalysisPhase.COMPLETE, ok(api.getAnalysisStatus(sid)).phase)
        assertEquals(0, ok(api.getAnalysisStatus(sid)).pendingCount)
        assertEquals("PROMOTED", ok(api.getMaterials(sid)).single().state)
        assertEquals(2, ok(api.listJobs(sid)).size)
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
        // P38：这句会原样进 A 的 JobStatus，必须是人话——不带错误码、不甩内部术语
        val reason = report.skipped.single()
        assertTrue(reason, reason.contains("图片暂时读不了"))
        assertFalse(reason, reason.contains("E_"))
        assertTrue(report.ok)
    }

    @Test
    fun `图片损坏与没配 OCR 分开报，不把文件问题说成配置问题`() = runBlocking {
        store.stageImage("ses_test", "com.emptor.app", byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47), "USER_CAPTURE")
        val broken = ViewBuilder(
            root,
            ocr = object : OcrEngine {
                override suspend fun recognize(image: File): OcrResult =
                    throw EngineFailure(ErrorCode.IMAGE_BROKEN, "文件损坏或不是有效图片")
            },
        )

        val report = pipeline(builder = broken).run("ses_test", "job_broken")

        assertEquals(0, report.viewed)
        val reason = report.skipped.single()
        assertTrue(reason, reason.contains("损坏或不是有效图片"))
        // E05：损坏是文件问题，换个文件就好，不能把人引去配 OCR
        assertFalse(reason, reason.contains("没配 OCR"))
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

    @Test
    fun `补料时 ④ 仍覆盖本会话所有出过点的材料`() = runBlocking {
        val fixture = File(Fixtures.repoRoot, "contracts/fixtures/used-camera/texts/mt_0003.txt")
            .readText(Charsets.UTF_8).trim()
        val first = stageText(text = fixture)
        val analysis = analysis { view, _ -> goldenFor(view) }
        val verify = VerifyService(
            materialsDir = root,
            viewBuilder = viewBuilder,
            analysis = analysis,
            client = verifyClient(),
            prompts = prompts,
            verifier = Verifier(),
        )
        val firstJob = pipeline(analysis = analysis, verify = verify).run("ses_test", "job_1")

        val second = store.stageText("ses_test", "com.emptor.app", fixture, "USER_PASTE").materialId
        val secondJob = pipeline(analysis = analysis, verify = verify)
            .run("ses_test", "job_2", materialIds = listOf(second))

        // 旧口径：④ 只看本批，第一份材料算出的结论被整批标成 SUPERSEDED，首屏凭空少一条（P33）
        val active = FindingsStore(root).load("ses_test").filter { it.state == Finding.ACTIVE }
        assertTrue("$firstJob / $secondJob / $active", active.any { row ->
            row.refs.any { (it as? MaterialRef)?.materialId == first }
        })
    }

    /** ④ 的假模型：只对 `groups[0]` 那份材料出一条结论。 */
    private fun verifyClient() = object : ModelClient {
        override suspend fun extractPoints(viewJson: String, prompt: String): String = goldenFor(viewJson)
        override suspend fun verify(pointsJson: String, sourcesJson: String, prompt: String): String =
            candidateOn(pointsJson)
    }

    /** 引用 `groups[0]` 那份材料：④ 看到哪些材料，这条结论就落在谁头上，正好用来验覆盖面。 */
    private fun candidateOn(payload: String): String {
        val group = org.json.JSONObject(payload).getJSONArray("groups").getJSONObject(0)
        val id = group.getString("material_id")
        return """{"candidates":[{"type":"ABSENCE","statement":"没有约定发票与开票方式","impact":"MONEY",
            "refs":[{"kind":"material","material_id":"$id","quote":"运费到付","box":null}]}]}"""
    }
}
