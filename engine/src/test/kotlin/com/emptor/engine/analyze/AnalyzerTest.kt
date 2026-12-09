package com.emptor.engine.analyze

import com.emptor.engine.store.EngineFailure
import com.emptor.engine.store.ErrorCode
import com.emptor.engine.view.Align
import com.emptor.engine.view.ExtractorVersion
import com.emptor.engine.view.Fixtures
import com.emptor.engine.view.Kind
import com.emptor.engine.view.ViewDoc
import com.emptor.engine.view.ViewItem
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AnalyzerTest {

    private val prompts = PromptRepository(DirTextSource(File(Fixtures.repoRoot, "prompts")))
    private val schemas = SchemaRepository(DirTextSource(File(Fixtures.repoRoot, "contracts/schemas")))

    private val golden: String =
        File(Fixtures.repoRoot, "contracts/fixtures/used-camera/points/mt_0003.points.json")
            .readText(Charsets.UTF_8)

    private fun textView(pageKind: String? = "CHAT"): ViewDoc = ViewDoc(
        materialId = "mt_0003",
        kind = Kind.TEXT,
        width = 0,
        height = 0,
        extractorVersion = ExtractorVersion.TEXT,
        pageKind = pageKind,
        items = listOf(
            ViewItem("运费到付", null, Align.LEFT, 0, ""),
            ViewItem("验货宝走平台", null, Align.LEFT, 0, ""),
        ),
    )

    private fun analyzer(client: ModelClient) = Analyzer(client, prompts, schemas)

    @Test
    fun `golden 输出解析成三个点`() {
        val doc = runBlocking { analyzer(FakeModelClient { _, _ -> golden }).extract(textView()) }

        assertEquals("mt_0003", doc.materialId)
        assertEquals("CHAT", doc.pageKind)
        assertEquals(3, doc.points.size)
        assertEquals("运费到付", doc.points.first().quote)
        assertTrue(doc.points.all { it.box == null })
    }

    /**
     * P84 批次协议只点名 material_id / page_kind / points / unreadable 四个字段，
     * 模型照着吐是合规的；但 points.schema 还要求 schema_version。
     * 这条回归守住「模型按批次说明吐对了，不该被判成缺必填字段」。
     */
    @Test
    fun `批次回包缺 schema_version 时补齐后照收`() {
        val view = textView()
        val batchReply = """{"materials":[{"material_id":"mt_0003","page_kind":"CHAT",""" +
            """"points":[],"unreadable":[]}]}"""
        val client = FakeModelClient { _, _ -> batchReply }

        val docs = runBlocking {
            analyzer(client).extractBatch(
                payload = org.json.JSONObject(),
                views = mapOf("mt_0003" to view),
                images = emptyList(),
            )
        }

        assertEquals(1, docs.size)
        assertEquals("mt_0003", docs.first().materialId)
        assertEquals("CHAT", docs.first().pageKind)
    }

    @Test
    fun `第一次结构不对、第二次对了就算成功`() {
        var calls = 0
        val client = FakeModelClient { _, _ ->
            calls++
            if (calls == 1) """{"schema_version":"1.0","material_id":"mt_0003"}""" else golden
        }

        val doc = runBlocking { analyzer(client).extract(textView()) }

        assertEquals(3, doc.points.size)
        assertEquals(2, calls)
    }

    @Test
    fun `两次都不对报 E_SCHEMA_INVALID`() {
        var calls = 0
        val client = FakeModelClient { _, _ ->
            calls++
            """{"schema_version":"1.0","material_id":"mt_0003","page_kind":"CHAT","points":[{"dim":"PRICE"}],"unreadable":[]}"""
        }

        val failure = assertThrows(EngineFailure::class.java) {
            runBlocking { analyzer(client).extract(textView()) }
        }

        assertEquals(ErrorCode.SCHEMA_INVALID, failure.code)
        assertTrue(failure.message.orEmpty().contains("已试 2 次"))
        assertEquals(2, calls)
    }

    @Test
    fun `输出里包着 markdown 围栏也能解析`() {
        val fenced = "```json\n$golden\n```"
        val doc = runBlocking { analyzer(FakeModelClient { _, _ -> fenced }).extract(textView()) }
        assertEquals(3, doc.points.size)
    }

    @Test
    fun `material_id 与输入不一致被拒而非静默接受`() {
        val wrong = golden.replace("\"mt_0003\"", "\"mt_0001\"")
        val failure = assertThrows(EngineFailure::class.java) {
            runBlocking { analyzer(FakeModelClient { _, _ -> wrong }).extract(textView()) }
        }
        assertEquals(ErrorCode.SCHEMA_INVALID, failure.code)
    }

    @Test
    fun `输入没给 page_kind 时模型只能填 OTHER`() {
        val guessed = golden // 里面写的是 CHAT
        val failure = assertThrows(EngineFailure::class.java) {
            runBlocking { analyzer(FakeModelClient { _, _ -> guessed }).extract(textView(pageKind = null)) }
        }
        assertEquals(ErrorCode.SCHEMA_INVALID, failure.code)
    }

    @Test
    fun `TEXT 材料出现坐标被拒`() {
        val withBox = golden.replaceFirst(
            "\"box\": null",
            "\"box\": [1.0, 2.0, 30.0, 4.0]",
        )
        val failure = assertThrows(EngineFailure::class.java) {
            runBlocking { analyzer(FakeModelClient { _, _ -> withBox }).extract(textView()) }
        }
        assertEquals(ErrorCode.SCHEMA_INVALID, failure.code)
    }

    @Test
    fun `同一维度同一句原文重复出现只留一条`() {
        val duplicated = """
            {"schema_version":"1.0","material_id":"mt_0003","page_kind":"CHAT",
             "points":[
               {"dim":"COND","state":"VALUE","value_raw":"运费到付","quote":"运费到付","box":null},
               {"dim":"COND","state":"VALUE","value_raw":"运费到付","quote":"运费到付","box":null},
               {"dim":"BASIS","state":"VALUE","value_raw":"验货宝走平台","quote":"验货宝走平台","box":null}
             ],
             "unreadable":[]}
        """.trimIndent()

        val doc = runBlocking { analyzer(FakeModelClient { _, _ -> duplicated }).extract(textView()) }
        assertEquals(2, doc.points.size)
    }

    @Test
    fun `带图时 payload 多一段 quote 约束，图也送到了`() {
        val client = FakeVisionModelClient { _, _ -> golden }

        runBlocking { analyzer(client).extract(textView(), byteArrayOf(1, 2, 3)) }

        assertArrayEquals(byteArrayOf(1, 2, 3), client.lastImage)
        // 约束必须在：模型看图后容易按图上字形改写 quote，那样 ④ 的严格子串会整条丢掉。
        assertTrue(client.lastPayload.contains("quote 必须逐字取自上面的 items"))
        assertTrue(client.lastPayload.contains("\"material_id\""))
    }

    @Test
    fun `不带图时 payload 就是 View 的 JSON`() {
        val client = FakeVisionModelClient { _, _ -> golden }

        runBlocking { analyzer(client).extract(textView()) }

        assertNull(client.lastImage)
        assertFalse(client.lastPayload.contains("随附的是这张原图"))
    }
}