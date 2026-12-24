package com.emptor.engine.api

import com.emptor.engine.analyze.AnalysisService
import com.emptor.engine.analyze.Analyzer
import com.emptor.engine.analyze.DirTextSource
import com.emptor.engine.analyze.HttpModelClient
import com.emptor.engine.analyze.ModelConfig
import com.emptor.engine.analyze.PromptRepository
import com.emptor.engine.analyze.SchemaRepository
import com.emptor.engine.analyze.SessionExtractionService
import com.emptor.engine.group.AiGrouper
import com.emptor.engine.group.GroupStore
import com.emptor.engine.group.ProductGrouper
import com.emptor.engine.pipeline.Pipeline
import com.emptor.engine.pipeline.PipelineReport
import com.emptor.engine.store.ErrorCode
import com.emptor.engine.store.Material
import com.emptor.engine.store.MaterialStore
import com.emptor.engine.view.Fixtures
import com.emptor.engine.view.ViewBuilder
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.ServerSocket

/**
 * P1-05：模型 / 网络错误码从 HttpModelClient 一路透传到 JobStatus.error 的端到端回归。
 *
 * 不走真网络：本地 MockWebServer 扮演 chat/completions；Pipeline 里用真的 HttpModelClient、
 * Analyzer、SessionExtractionService、AiGrouper 与 ProductGrouper，只有端口是本机的。
 *
 * 覆盖：
 * - HTTP 401/402/503/504 与真实读超时 → JobStatus.state=FAILED、error=对应 E_MODEL_*；
 * - 模型归组失败退纯规则 → JobStatus.groupingSource=RULE_FALLBACK（原文仍在）；
 * - 断网失败保留原文 → 恢复后 retryAnalysis 成功 → getMaterials 数量不增、不重复入库。
 */
class V3ModelErrorTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var server: MockWebServer

    /** 断网恢复用例里在同一个端口上「重新上线」的模型服务；@After 一并关掉。 */
    private var recoveryServer: MockWebServer? = null

    private val sampleText: String by lazy {
        File(Fixtures.repoRoot, "contracts/fixtures/used-camera/texts/mt_0003.txt")
            .readText(Charsets.UTF_8)
            .trim()
    }

    private val goldenPoints: String by lazy {
        File(Fixtures.repoRoot, "contracts/fixtures/used-camera/points/mt_0003.points.json")
            .readText(Charsets.UTF_8)
    }

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
    }

    @After
    fun tearDown() {
        recoveryServer?.shutdown()
        server.shutdown()
    }

    private fun <T> ok(result: EngineResult<T>): T = when (result) {
        is EngineResult.Ok -> result.data
        is EngineResult.Err -> throw AssertionError("期望成功，实际 ${result.code}：${result.message}")
    }

    private suspend fun await(api: EngineApiImpl, jobId: String, timeoutMs: Long = 15_000): JobStatus {
        var status = ok(api.getJobStatus(jobId))
        withTimeout(timeoutMs) {
            while (status.state == JobState.QUEUED || status.state == JobState.RUNNING) {
                delay(10)
                status = ok(api.getJobStatus(jobId))
            }
        }
        return status
    }

    /**
     * 装配与 ProductionEngine 同形状的链路：真 HttpModelClient + 会话级抽取 + AI 归组 + 规则兜底。
     * 给了 [baseUrl] 就用它（断网恢复用例指向随后才上线的本地端口），否则用 @Before 起的 server。
     */
    private fun buildApi(
        root: File,
        timeoutSeconds: Long = 5,
        baseUrl: String = server.url("/v1").toString(),
    ): EngineApiImpl {
        val store = MaterialStore(root) { true }
        val viewBuilder = ViewBuilder(root)
        val prompts = PromptRepository(DirTextSource(File(Fixtures.repoRoot, "prompts")))
        val schemas = SchemaRepository(DirTextSource(File(Fixtures.repoRoot, "contracts/schemas")))

        fun runtimePipeline(): Pipeline {
            val client = HttpModelClient(
                ModelConfig(
                    baseUrl = baseUrl,
                    apiKey = "sk-test",
                    model = "test-model",
                    timeoutSeconds = timeoutSeconds,
                ),
            )
            val analyzer = Analyzer(client, prompts, schemas)
            val groups = GroupStore(root)
            return Pipeline(
                viewBuilder = viewBuilder,
                materialsOf = { sid -> store.bySession(sid) },
                reportDir = root,
                analysis = AnalysisService(root, viewBuilder, analyzer),
                grouper = AiGrouper(
                    materials = store,
                    groups = groups,
                    client = client,
                    prompts = prompts,
                    linesOf = { material -> listOfNotNull(store.titleOf(material)) },
                ),
                fallbackGrouper = ProductGrouper(store, groups),
                grouperIsModel = true,
                sessionExtraction = SessionExtractionService(root, analyzer, allowRawImages = true),
            )
        }

        return EngineApiImpl(
            rootDir = root,
            uriReader = { null },
            runtimePipeline = { runtimePipeline() },
            modelConfigured = { true },
            materialStore = store,
        )
    }

    private suspend fun submitText(api: EngineApiImpl, sessionId: String, text: String): JobStatus {
        val job = ok(
            api.submitMaterials(
                sessionId,
                listOf(SubmitItem(kind = "TEXT", text = text, trigger = "USER_PASTE")),
            ),
        )
        return await(api, job)
    }

    private fun pipelineReport(root: File, jobId: String, sessionId: String): PipelineReport =
        Pipeline(ViewBuilder(root), { emptyList<Material>() }, root).loadReport(jobId, sessionId)
            ?: throw AssertionError("没有落盘报告：$jobId")

    /** 模型不可用：抽取先失败（code 进 JobStatus.error），归组也失败 → 退规则 → RULE_FALLBACK。 */
    private fun assertModelFailureMapped(status: Int, expected: String) = runBlocking {
        val root = tmp.newFolder("model-error-$status")
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                MockResponse().setResponseCode(status).setBody("mock upstream $status")
        }
        val api = buildApi(root)
        val sid = ok(api.createSession("P1-05 模型错误 $status"))

        val job = ok(
            api.submitMaterials(
                sid,
                listOf(SubmitItem(kind = "TEXT", text = sampleText, trigger = "USER_PASTE")),
            ),
        )
        val st = await(api, job)

        assertEquals("JobStatus.error 应为 $expected", expected, st.error)
        assertEquals(JobState.FAILED, st.state)
        assertEquals(Pipeline.GROUPING_RULE_FALLBACK, st.groupingSource)

        // 失败不等于丢材料：原文仍在，且因为本轮没算完仍是 STAGING（不冒充可用的出处）。
        val mats = ok(api.getMaterials(sid))
        assertEquals(1, mats.size)
        assertEquals("STAGING", mats.single().state)
        assertEquals(sampleText, ok(api.getMaterialText(mats.single().materialId)))
        assertEquals(AnalysisPhase.INCOMPLETE, ok(api.getAnalysisStatus(sid)).phase)

        // 规则兜底确实分出了组，用户还能看见本地规则的分组结果。
        val groups = ok(api.listGroups(sid))
        assertEquals(groups.toString(), 1, groups.size)
        assertEquals(1, groups.single().materialCount)

        // 落盘报告里保留可读失败串（材料号 + 错误码 + 模型调用失败文案），codeOf 才能捞出来。
        val report = pipelineReport(root, job, sid)
        assertTrue(report.failures.toString(), report.failures.isNotEmpty())
        assertTrue(report.failures.toString(), report.failures.first().contains(expected))
        assertTrue(report.failures.toString(), report.failures.first().contains("模型调用失败（"))
    }

    @Test
    fun `HTTP 401 透传 E_MODEL_AUTH 到 JobStatus error 且分组退规则`() =
        assertModelFailureMapped(401, ErrorCode.MODEL_AUTH)

    @Test
    fun `HTTP 402 透传 E_MODEL_QUOTA 到 JobStatus error 且分组退规则`() =
        assertModelFailureMapped(402, ErrorCode.MODEL_QUOTA)

    @Test
    fun `HTTP 503 透传 E_MODEL_NETWORK 到 JobStatus error 且分组退规则`() =
        assertModelFailureMapped(503, ErrorCode.MODEL_NETWORK)

    @Test
    fun `HTTP 504 透传 E_MODEL_TIMEOUT 到 JobStatus error 且分组退规则`() =
        assertModelFailureMapped(504, ErrorCode.MODEL_TIMEOUT)

    @Test
    fun `真实读超时（非 HTTP 状态）也透传 E_MODEL_TIMEOUT 并退规则`() = runBlocking {
        val root = tmp.newFolder("socket-timeout")
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE)
        }
        val api = buildApi(root, timeoutSeconds = 1)
        val sid = ok(api.createSession("真实读超时"))

        val st = submitText(api, sid, sampleText)

        assertEquals(JobState.FAILED, st.state)
        assertEquals(ErrorCode.MODEL_TIMEOUT, st.error)
        assertEquals(Pipeline.GROUPING_RULE_FALLBACK, st.groupingSource)
        val mat = ok(api.getMaterials(sid)).single()
        assertEquals(sampleText, ok(api.getMaterialText(mat.materialId)))
        val report = pipelineReport(root, ok(api.listJobs(sid)).first().jobId, sid)
        assertTrue(report.failures.toString(), report.failures.any { it.contains(ErrorCode.MODEL_TIMEOUT) })
    }

    @Test
    fun `分析成功但模型归组 402：job DONE、error 为空，groupingSource=RULE_FALLBACK`() = runBlocking {
        val root = tmp.newFolder("grouping-fallback")
        server.dispatcher = FakeModelDispatcher().apply { failGrouping = 402 }
        val api = buildApi(root)
        val sid = ok(api.createSession("归组失败退规则"))

        val st = submitText(api, sid, sampleText)

        // 降级成功不算 job 失败：材料已分析、分组有本地规则结果，但必须如实说「分组是猜的」。
        assertEquals(st.error, JobState.DONE, st.state)
        assertNull(st.error)
        assertEquals(Pipeline.GROUPING_RULE_FALLBACK, st.groupingSource)

        val mat = ok(api.getMaterials(sid)).single()
        assertEquals("PROMOTED", mat.state)
        assertEquals(sampleText, ok(api.getMaterialText(mat.materialId)))
        assertEquals(AnalysisPhase.COMPLETE, ok(api.getAnalysisStatus(sid)).phase)
        assertTrue("分析仍应落盘 points", File(root, "materials/$sid/${mat.materialId}.points.json").isFile)

        val groups = ok(api.listGroups(sid))
        assertEquals(1, groups.size)
        assertEquals(1, groups.single().materialCount)

        val report = pipelineReport(root, ok(api.listJobs(sid)).first().jobId, sid)
        assertTrue(report.failures.toString(), report.ok)
        assertEquals(Pipeline.GROUPING_RULE_FALLBACK, report.groupingSource)
    }

    @Test
    fun `模型回坏 JSON 仍是 E_SCHEMA_INVALID，不会被新模型错误码吞掉`() = runBlocking {
        val root = tmp.newFolder("schema-invalid")
        server.dispatcher = FakeModelDispatcher().apply { badExtraction = true }
        val api = buildApi(root)
        val sid = ok(api.createSession("格式错"))

        val st = submitText(api, sid, sampleText)

        // 模型真的回了 200 且内容不是 JSON：这是「输出格式错」，不是网络/鉴权/额度/超时。
        assertEquals(JobState.FAILED, st.state)
        assertEquals(ErrorCode.SCHEMA_INVALID, st.error)
        // 归组那边模型正常回了合法方案，所以分组来源仍是 AI——两条错误口径互不污染。
        assertEquals(Pipeline.GROUPING_AI, st.groupingSource)
        val mat = ok(api.getMaterials(sid)).single()
        assertEquals("STAGING", mat.state)
        assertEquals(sampleText, ok(api.getMaterialText(mat.materialId)))
        val report = pipelineReport(root, ok(api.listJobs(sid)).first().jobId, sid)
        assertTrue(report.failures.toString(), report.failures.all { it.contains(ErrorCode.SCHEMA_INVALID) })
    }

    @Test
    fun `断网失败保留原文，恢复后 retryAnalysis 成功且 getMaterials 不增不重复`() = runBlocking {
        val root = tmp.newFolder("recovery")
        // 先占一个空闲端口再放掉：模型服务此刻不在线，连接必然被拒（真实断网，不是假码）。
        val port = ServerSocket(0).use { it.localPort }
        val baseUrl = "http://127.0.0.1:$port/v1"
        val api = buildApi(root, timeoutSeconds = 5, baseUrl = baseUrl)
        val sid = ok(api.createSession("断网恢复"))

        val firstJob = ok(
            api.submitMaterials(
                sid,
                listOf(SubmitItem(kind = "TEXT", text = sampleText, trigger = "USER_PASTE")),
            ),
        )
        val failed = await(api, firstJob)

        assertEquals(JobState.FAILED, failed.state)
        assertEquals(ErrorCode.MODEL_NETWORK, failed.error)
        assertEquals(Pipeline.GROUPING_RULE_FALLBACK, failed.groupingSource)

        val before = ok(api.getMaterials(sid))
        assertEquals(1, before.size)
        assertEquals("STAGING", before.single().state)
        assertEquals(sampleText, ok(api.getMaterialText(before.single().materialId)))
        assertEquals(AnalysisPhase.INCOMPLETE, ok(api.getAnalysisStatus(sid)).phase)
        assertEquals(1, ok(api.listJobs(sid)).size)

        // 网络恢复：同一个端口起本地 mock 模型服务；抽取与归组都按正常回复。
        val recovered = MockWebServer().apply {
            dispatcher = FakeModelDispatcher()
            start(port)
        }
        recoveryServer = recovered

        val retryJob = ok(api.retryAnalysis(sid))
        assertNotEquals(firstJob, retryJob)
        val done = await(api, retryJob)

        assertEquals("error=${done.error}", JobState.DONE, done.state)
        assertNull(done.error)
        assertEquals(Pipeline.GROUPING_AI, done.groupingSource)
        assertEquals(AnalysisPhase.COMPLETE, ok(api.getAnalysisStatus(sid)).phase)
        assertEquals(0, ok(api.getAnalysisStatus(sid)).needsAnalysisCount)

        // 恢复后不新增、不重复入库：同一 materialId、同一条索引、原文不变。
        val after = ok(api.getMaterials(sid))
        assertEquals("重试后材料数不能增加", before.size, after.size)
        assertEquals(before.single().materialId, after.single().materialId)
        assertEquals("PROMOTED", after.single().state)
        assertEquals(sampleText, ok(api.getMaterialText(after.single().materialId)))
        assertEquals(2, ok(api.listJobs(sid)).size)

        // 再点一次重试（材料已出过点）也不新增材料、不重复入库。
        val again = await(api, ok(api.retryAnalysis(sid)))
        assertEquals("error=${again.error}", JobState.DONE, again.state)
        val againMats = ok(api.getMaterials(sid))
        assertEquals(1, againMats.size)
        assertEquals(before.single().materialId, againMats.single().materialId)
        assertEquals(1, ok(api.getAnalysisStatus(sid)).materialCount)
    }

    /**
     * 本地可切换的「模型」：按请求体分流会话抽取与 AI 归组；[failAll] / [failGrouping] 模拟上游报错。
     * 正常时返回通过 schema 的 points（抽取）与包含全部材料号的归组方案（归组）。
     */
    private inner class FakeModelDispatcher : Dispatcher() {

        @Volatile
        var failAll: Int? = null

        @Volatile
        var failGrouping: Int? = null

        @Volatile
        var badExtraction: Boolean = false

        override fun dispatch(request: RecordedRequest): MockResponse {
            failAll?.let { return error(it) }
            val body = JSONObject(request.body.readUtf8())
            val user = body.getJSONArray("messages").getJSONObject(1).getString("content")
            val payload = runCatching { JSONObject(user) }.getOrNull()
                ?: return MockResponse().setResponseCode(400).setBody("unexpected non-object user content")
            return when {
                payload.has("pages") -> failGrouping?.let { error(it) } ?: chat(groupingReply(payload))
                payload.has("session_id") && payload.has("materials") ->
                    if (badExtraction) chat("这不是 JSON") else chat(batchExtractionReply(payload))
                else -> if (badExtraction) chat("这不是 JSON") else chat(goldenFor(user))
            }
        }

        private fun error(status: Int): MockResponse =
            MockResponse().setResponseCode(status).setBody("mock upstream $status")
    }

    private fun chat(content: String): MockResponse {
        val reply = JSONObject().put(
            "choices",
            JSONArray().put(
                JSONObject()
                    .put("finish_reason", "stop")
                    .put("message", JSONObject().put("content", content)),
            ),
        )
        return MockResponse()
            .setHeader("Content-Type", "application/json")
            .setBody(reply.toString())
    }

    /** 单材料回包：golden points 换成本次输入的 material_id / page_kind，避免一致性检查整条拒绝。 */
    private fun goldenFor(viewJson: String): String {
        val view = JSONObject(viewJson)
        val id = view.optString("material_id", "mt_0003")
        val pageKind = view.optString("page_kind", "").ifBlank { "OTHER" }
        return JSONObject(goldenPoints)
            .put("material_id", id)
            .put("page_kind", pageKind)
            .toString()
    }

    /** 会话级抽取回包：`{"materials":[pointsDoc, …]}`，每份按输入里的 View 对齐 id 与 page_kind。 */
    private fun batchExtractionReply(payload: JSONObject): String {
        val materials = payload.getJSONArray("materials")
        val docs = JSONArray()
        for (i in 0 until materials.length()) {
            val entry = materials.getJSONObject(i)
            val id = entry.getString("material_id")
            val pageKind = if (entry.isNull("page_kind")) {
                "OTHER"
            } else {
                entry.optString("page_kind", "OTHER").ifBlank { "OTHER" }
            }
            docs.put(JSONObject(goldenPoints).put("material_id", id).put("page_kind", pageKind))
        }
        return JSONObject().put("materials", docs).toString()
    }

    /** 归组回包：把本批 pages 的材料号原样分成一组（组名非空、无 dropped）。 */
    private fun groupingReply(payload: JSONObject): String {
        val pages = payload.getJSONArray("pages")
        val ids = JSONArray()
        for (i in 0 until pages.length()) ids.put(pages.getJSONObject(i).getString("material_id"))
        return JSONObject()
            .put(
                "groups",
                JSONArray().put(JSONObject().put("title", "测试商品").put("material_ids", ids)),
            )
            .put("ungrouped", JSONArray())
            .toString()
    }
}
