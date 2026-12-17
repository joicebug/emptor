package com.emptor.engine.analyze

import com.emptor.engine.store.MaterialStore
import com.emptor.engine.view.Fixtures
import com.emptor.engine.view.ViewBuilder
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * P84 会话级抽取：一次请求、多份 points、按材料落盘。
 *
 * 验的是 D 的编排（切批、拆分、回写、预算、truncated），不验模型好坏。
 */
class SessionExtractionServiceTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var root: File
    private lateinit var store: MaterialStore
    private lateinit var viewBuilder: ViewBuilder
    private lateinit var analyzer: Analyzer
    private lateinit var client: BatchClient

    @Before
    fun setUp() {
        root = tmp.newFolder("engine")
        store = MaterialStore(root)
        viewBuilder = ViewBuilder(root)
        val prompts = PromptRepository(DirTextSource(File(Fixtures.repoRoot, "prompts")))
        val schemas = SchemaRepository(DirTextSource(File(Fixtures.repoRoot, "contracts/schemas")))
        client = BatchClient()
        analyzer = Analyzer(client, prompts, schemas)
    }

    @Test
    fun `同一会话两页材料一次调用并分别落盘`() = runBlocking {
        val first = stage("第一页。\n价格 100")
        val second = stage("第二页。\n价格 200")
        val service = SessionExtractionService(root, analyzer)

        val result = service.analyze(listOf(first, second))

        assertEquals(1, client.calls)
        assertEquals(2, result.analyzed)
        assertEquals(2, JSONObject(client.lastPayload).getJSONArray("materials").length())
        assertTrue(File(root, "materials/ses_batch/${first.first.materialId}.points.json").isFile)
        assertTrue(File(root, "materials/ses_batch/${second.first.materialId}.points.json").isFile)
        assertTrue(File(root, "materials/ses_batch/payload-manifest.json").isFile)
    }

    @Test
    fun `超预算时切成两批，各自落盘`() = runBlocking {
        val first = stage("第一页。\n价格 100")
        val second = stage("第二页。\n价格 200")
        val service = SessionExtractionService(root, analyzer, maxPayloadChars = 400)

        val result = service.analyze(listOf(first, second))

        assertEquals(2, client.calls)
        assertEquals(2, result.analyzed)
        assertEquals(2, result.batches)
    }

    @Test
    fun `已有旧点的材料不重跑`() = runBlocking {
        val first = stage("第一页。\n价格 100")
        val service = SessionExtractionService(root, analyzer)

        service.analyze(listOf(first))
        val again = service.analyze(listOf(first))

        assertEquals(1, client.calls)
        assertEquals(0, again.analyzed)
        assertEquals(1, again.reused)
    }

    @Test
    fun `truncated 标记会进入 payload`() = runBlocking {
        val tree = """
            {"root":{"cls":"android.widget.FrameLayout","vid":"","text":"","desc":"",
            "box":[0,0,100,100],"click":false,"children":[]},"truncated":true}
        """.trimIndent()
        val material = store.stageBytes(
            "ses_batch", "com.emptor.app", MaterialStore.KIND_A11Y_TREE, "json",
            tree.toByteArray(Charsets.UTF_8), "AUTO_CAPTURE",
        )
        val view = viewBuilder.build(material)
        val service = SessionExtractionService(root, analyzer)

        val result = service.analyze(listOf(material to view))

        assertTrue(client.lastPayload, client.lastPayload.contains("\"truncated\":true"))
        assertEquals(listOf(material.materialId), result.truncated)
    }

    @Test
    fun `遮盖开启时只送文本，manifest 记 suppressed 而不是缺图`() = runBlocking {
        val (material, view) = a11y(screenshot = "shot.png")
        val service = SessionExtractionService(
            root, analyzer,
            allowRawImages = false,
        )

        val result = service.analyze(listOf(material to view))

        assertEquals(0, client.lastImages)
        assertTrue(result.notices.any { it.contains("遮盖未实现") })
        val manifest = JSONObject(
            File(root, "materials/ses_batch/payload-manifest.json").readText(Charsets.UTF_8),
        )
        assertEquals(
            material.materialId,
            manifest.getJSONArray("suppressed_material_ids").getString(0),
        )
        assertEquals(0, manifest.getJSONArray("missing_image_material_ids").length())
    }

    @Test
    fun `允许发图但截图文件不在时记 missing_image_material_ids`() = runBlocking {
        val (material, view) = a11y(screenshot = "not-there.png")
        val service = SessionExtractionService(root, analyzer, allowRawImages = true)

        val result = service.analyze(listOf(material to view))

        assertTrue(result.notices.any { it.contains("该带图但没读到图") })
        val manifest = JSONObject(
            File(root, "materials/ses_batch/payload-manifest.json").readText(Charsets.UTF_8),
        )
        assertEquals(
            material.materialId,
            manifest.getJSONArray("missing_image_material_ids").getString(0),
        )
        assertEquals(0, manifest.getJSONArray("suppressed_material_ids").length())
    }

    @Test
    fun `模型漏一份材料时整批失败，不写半套点`() = runBlocking {
        client.dropSecond = true
        val first = stage("第一页。\n价格 100")
        val second = stage("第二页。\n价格 200")
        val service = SessionExtractionService(root, analyzer)

        val result = service.analyze(listOf(first, second))

        assertEquals(0, result.analyzed)
        assertTrue(result.failures.single(), result.failures.single().contains("缺少材料"))
        assertTrue(!File(root, "materials/ses_batch/${first.first.materialId}.points.json").exists())
    }

    @Test
    fun `首批超时后自动重试一次，材料不丢`() = runBlocking {
        // 2026-12-17 实测：第 5/10 批 InterruptedIOException: timeout，4 份材料没有点
        client.failTimes = 1
        val first = stage("第一页。\n价格 100")
        val second = stage("第二页。\n价格 200")
        val service = SessionExtractionService(root, analyzer)

        val result = service.analyze(listOf(first, second))

        assertEquals(2, client.calls)
        assertEquals(2, result.analyzed)
        assertTrue(result.failures.toString(), result.failures.isEmpty())
    }

    @Test
    fun `重试后仍然超时才记失败，并写明重试次数`() = runBlocking {
        client.failTimes = 2
        val first = stage("第一页。\n价格 100")
        val service = SessionExtractionService(root, analyzer)

        val result = service.analyze(listOf(first))

        assertEquals(0, result.analyzed)
        assertEquals(2, client.calls)
        assertTrue(result.failures.single(), result.failures.single().contains("已重试 1 次"))
        assertTrue(result.failures.single(), result.failures.single().contains("timeout"))
    }

    private suspend fun stage(text: String): Pair<com.emptor.engine.store.Material, com.emptor.engine.view.ViewDoc> {
        val material = store.stageText("ses_batch", "com.emptor.app", text, "USER_PASTE")
        return material to viewBuilder.build(material)
    }

    /** 一份带截图的读屏材料；截图文件不一定要存在，测的是策略与 manifest。 */
    private suspend fun a11y(
        screenshot: String?,
    ): Pair<com.emptor.engine.store.Material, com.emptor.engine.view.ViewDoc> {
        val tree = """
            {"root":{"cls":"android.widget.FrameLayout","vid":"","text":"商品 100 元","desc":"",
            "box":[0,0,100,100],"click":false,"children":[]},"truncated":false}
        """.trimIndent()
        val base = store.stageBytes(
            "ses_batch", "com.emptor.app", MaterialStore.KIND_A11Y_TREE, "json",
            tree.toByteArray(Charsets.UTF_8), "AUTO_CAPTURE",
        )
        val material = if (screenshot == null) base else base.copy(screenshotPath = screenshot)
        return material to viewBuilder.build(material)
    }

    /** 按 payload 里的 materials[] 逐份回一份点；可模拟「少给一份」「前几次超时」。 */
    private class BatchClient : ModelClient {
        var calls = 0
        var lastPayload = ""
        var lastImages = 0
        var dropSecond = false
        var failTimes = 0

        override suspend fun extractPoints(viewJson: String, prompt: String): String = error("只走批量入口")

        override suspend fun extractPointsWithImages(
            viewJson: String,
            prompt: String,
            images: List<ByteArray>,
        ): String {
            calls++
            if (failTimes > 0) {
                failTimes--
                throw java.io.InterruptedIOException("timeout")
            }
            lastPayload = viewJson
            lastImages = images.size
            val root = JSONObject(ModelOutput.extractJsonObject(viewJson) ?: viewJson)
            val materials = root.getJSONArray("materials")
            val docs = ArrayList<String>()
            for (index in 0 until materials.length()) {
                if (dropSecond && index == 1) continue
                val entry = materials.getJSONObject(index)
                val view = entry.getJSONObject("view")
                val id = view.getString("material_id")
                val pageKind = view.optString("page_kind", "OTHER").ifBlank { "OTHER" }
                val text = view.getJSONArray("items").getJSONObject(0).getString("text")
                val quote = text.split('。', '，').first()
                docs += """
                    {"schema_version":"1.0","material_id":"$id","page_kind":"$pageKind",
                     "points":[{"dim":"COND","state":"VALUE","value_raw":"$quote","quote":"$quote","box":null}],
                     "unreadable":[]}
                """.trimIndent()
            }
            return """{"materials":[${docs.joinToString(",")}]}"""
        }

        override suspend fun verify(pointsJson: String, sourcesJson: String, prompt: String): String =
            """{"candidates":[]}"""
    }
}