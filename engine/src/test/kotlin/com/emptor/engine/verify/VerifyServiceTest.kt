package com.emptor.engine.verify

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
import com.emptor.engine.view.Fixtures
import com.emptor.engine.view.ViewBuilder
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * ④ 的整段：真 MaterialStore + 真 ViewBuilder + 真 Analyzer（③ 用假模型）＋ 假查证模型。
 * 验的是「一轮查证能不能落成 findings.json，重跑会不会覆盖历史」。
 */
class VerifyServiceTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var root: File
    private lateinit var store: MaterialStore
    private lateinit var analysis: AnalysisService
    private lateinit var prompts: PromptRepository
    private lateinit var schemas: SchemaRepository
    private lateinit var viewBuilder: ViewBuilder

    @Before
    fun setUp() {
        root = tmp.newFolder("engine")
        store = MaterialStore(root)
        viewBuilder = ViewBuilder(root)
        prompts = PromptRepository(DirTextSource(File(Fixtures.repoRoot, "prompts")))
        schemas = SchemaRepository(DirTextSource(File(Fixtures.repoRoot, "contracts/schemas")))
        analysis = AnalysisService(
            root,
            viewBuilder,
            Analyzer(FakeModelClient { view, _ -> pointsFor(view) }, prompts, schemas),
        )
    }

    @Test
    fun `一轮查证写出 findings json 且能回读`() {
        val material = store.stageText(SESSION, "com.emptor.app", "运费到付，验货宝走平台", "USER_PASTE")
        runBlocking { analysis.analyze(material) }

        val service = serviceReturning(
            """{"candidates":[{"type":"ABSENCE","statement":"三份材料都没有约定发货时间","impact":"USAGE","grade":"IN_MATERIAL",
                "refs":[{"kind":"material","material_id":"${material.materialId}","quote":"运费到付","box":null}]}]}""",
        )

        val result = runBlocking { service.verifySession(SESSION, listOf(material)) }

        assertEquals(1, result.kept)
        assertEquals("fd_0001", result.findings.single().findingId)
        val file = File(root, "materials/$SESSION/findings.json")
        assertTrue(file.isFile)
        val reloaded = service.loadFindings(SESSION)
        assertEquals(1, reloaded.size)
        assertEquals("ABSENCE", reloaded.single().type)
        assertEquals(Finding.ACTIVE, reloaded.single().state)
    }

    @Test
    fun `重跑把上一轮标成 SUPERSEDED 号继续往后发 版本加一`() {
        val material = store.stageText(SESSION, "com.emptor.app", "运费到付，验货宝走平台", "USER_PASTE")
        runBlocking { analysis.analyze(material) }
        val body = """{"candidates":[{"type":"ABSENCE","statement":"三份材料都没有约定发货时间","impact":"USAGE","refs":[
            {"kind":"material","material_id":"${material.materialId}","quote":"运费到付","box":null}]}]}"""

        val first = serviceReturning(body)
        runBlocking { first.verifySession(SESSION, listOf(material)) }

        val second = serviceReturning(body)
        val result = runBlocking { second.verifySession(SESSION, listOf(material)) }

        assertEquals("fd_0002", result.findings.single().findingId)
        assertEquals(2, result.findings.single().version)
        val all = second.loadFindings(SESSION)
        assertEquals(2, all.size)
        assertEquals(Finding.SUPERSEDED, all.first { it.findingId == "fd_0001" }.state)
        assertEquals(Finding.ACTIVE, all.first { it.findingId == "fd_0002" }.state)
    }

    @Test
    fun `没有点的材料跳过而不是当作没问题`() {
        val material = store.stageText(SESSION, "com.emptor.app", "还没分析过", "USER_PASTE")

        val service = serviceReturning("""{"candidates":[]}""")
        val result = runBlocking { service.verifySession(SESSION, listOf(material)) }

        assertEquals(0, result.kept)
        assertEquals(listOf(material.materialId), result.skipped)
        assertFalse(File(root, "materials/$SESSION/findings.json").isFile)
    }

    @Test
    fun `模型两次都输出坏 JSON 报 E_SCHEMA_INVALID`() {
        val material = store.stageText(SESSION, "com.emptor.app", "运费到付", "USER_PASTE")
        runBlocking { analysis.analyze(material) }

        val service = serviceReturning("这不是 JSON")
        val error = runCatching { runBlocking { service.verifySession(SESSION, listOf(material)) } }
            .exceptionOrNull() as? EngineFailure

        assertEquals(ErrorCode.SCHEMA_INVALID, error?.code)
        assertTrue(error!!.message!!.contains("已试 2 次"))
        assertFalse(File(root, "materials/$SESSION/findings.json").isFile)
    }

    @Test
    fun `模型第一次坏第二次好 只落一次盘`() {
        val material = store.stageText(SESSION, "com.emptor.app", "运费到付", "USER_PASTE")
        runBlocking { analysis.analyze(material) }

        var calls = 0
        val good = """{"candidates":[{"type":"ABSENCE","statement":"三份材料都没有约定发货时间","impact":"USAGE","refs":[
            {"kind":"material","material_id":"${material.materialId}","quote":"运费到付","box":null}]}]}"""
        val client = object : ModelClient {
            override suspend fun extractPoints(viewJson: String, prompt: String) = error("不该走到 ③")
            override suspend fun verify(pointsJson: String, sourcesJson: String, prompt: String): String {
                calls++
                return if (calls == 1) "断掉了" else good
            }
        }

        val service = VerifyService(root, viewBuilder, analysis, client, prompts, Verifier())
        val result = runBlocking { service.verifySession(SESSION, listOf(material)) }

        assertEquals(2, calls)
        assertEquals(1, result.kept)
    }

    @Test
    fun `校验不过的候选不进文件但计入 rejected`() {
        val material = store.stageText(SESSION, "com.emptor.app", "运费到付", "USER_PASTE")
        runBlocking { analysis.analyze(material) }

        val service = serviceReturning(
            """{"candidates":[{"type":"ABSENCE","statement":"三份材料都没有约定发货时间","impact":"USAGE","refs":[
                {"kind":"material","material_id":"${material.materialId}","quote":"不存在的句子","box":null}]}]}""",
        )
        val result = runBlocking { service.verifySession(SESSION, listOf(material)) }

        assertEquals(0, result.kept)
        val lead = result.leads.single()
        assertEquals("QUOTE_MISS", lead.reason)
        assertEquals(0, result.rejectedRefs)
        assertEquals(1, result.unverifiedRefs)
        // 线索要落盘，A 才读得到
        assertEquals(1, com.emptor.engine.verify.LeadStore(root).load(SESSION).size)
    }

    private fun serviceReturning(candidateJson: String): VerifyService {
        val client = object : ModelClient {
            override suspend fun extractPoints(viewJson: String, prompt: String) = error("不该走到 ③")
            override suspend fun verify(pointsJson: String, sourcesJson: String, prompt: String) = candidateJson
        }
        return VerifyService(root, viewBuilder, analysis, client, prompts, Verifier())
    }

    /** ③ 的假模型：从 View 里取第一行字当 quote；page_kind 原样回填（D 判的页型，模型不许改）。 */
    private fun pointsFor(viewJson: String): String {
        val view = JSONObject(viewJson)
        val firstText = view.getJSONArray("items").getJSONObject(0).getString("text")
        val quote = firstText.split('，', '。').first()
        val pageKind = view.optString("page_kind").ifEmpty { "OTHER" }
        return """{"schema_version":"1.0","material_id":"${view.getString("material_id")}",
            "page_kind":"$pageKind","points":[{"dim":"COND","state":"VALUE","value_raw":"$quote","quote":"$quote","box":null}],
            "unreadable":[]}"""
    }

    private companion object {
        const val SESSION = "ses_20261117_a1"
    }
}