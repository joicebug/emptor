package com.emptor.engine.analyze

import com.emptor.engine.store.EngineFailure
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 不打真网络：请求形状（URL、鉴权头、body 字段）与错误映射都在本地 mock 上验。
 * 「模型回答得好不好」不归单测管，那是 B 的提示词评测与 P22 的手工跑。
 */
class HttpModelClientTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun client(jsonMode: Boolean = true): HttpModelClient {
        val config = ModelConfig(
            baseUrl = server.url("/v1").toString(),
            apiKey = "sk-test",
            model = "test-model",
            timeoutSeconds = 5,
            jsonMode = jsonMode,
        )
        return HttpModelClient(config)
    }

    @Test
    fun `请求打到 chat completions 并带上模型与鉴权`() {
        server.enqueue(
            MockResponse().setHeader("Content-Type", "application/json").setBody(
                """{"choices":[{"finish_reason":"stop","message":{"content":"{\"ok\":true}"}}]}""",
            ),
        )

        val answer = runBlocking { client().extractPoints("""{"material_id":"mt_0001"}""", "你是抽取器") }

        assertEquals("""{"ok":true}""", answer)
        val request = server.takeRequest()
        assertEquals("/v1/chat/completions", request.path)
        assertEquals("Bearer sk-test", request.getHeader("Authorization"))

        val body = JSONObject(request.body.readUtf8())
        assertEquals("test-model", body.getString("model"))
        assertEquals(0.0, body.getDouble("temperature"), 0.0)
        assertEquals("json_object", body.getJSONObject("response_format").getString("type"))
        assertEquals(false, body.getBoolean("enable_thinking"))
        assertEquals("disabled", body.getJSONObject("thinking").getString("type"))

        val messages = body.getJSONArray("messages")
        assertEquals("system", messages.getJSONObject(0).getString("role"))
        assertEquals("你是抽取器", messages.getJSONObject(0).getString("content"))
        assertEquals("user", messages.getJSONObject(1).getString("role"))
        assertTrue(messages.getJSONObject(1).getString("content").contains("mt_0001"))
    }

    @Test
    fun `关掉 jsonMode 时不发 response_format`() {
        server.enqueue(
            MockResponse().setBody("""{"choices":[{"finish_reason":"stop","message":{"content":"{}"}}]}"""),
        )

        runBlocking { client(jsonMode = false).extractPoints("{}", "p") }

        val body = JSONObject(server.takeRequest().body.readUtf8())
        assertTrue(!body.has("response_format"))
    }

    @Test
    fun `带联网工具时也关闭思考且不写 response_format`() {
        server.enqueue(
            MockResponse().setBody("""{"choices":[{"finish_reason":"stop","message":{"content":"{\"ok\":true}"}}]}"""),
        )

        val answer = runBlocking {
            client().insightWithTools("{}", "p", """[{"type":"deepseek_web_search"}]""")
        }

        assertEquals("""{"ok":true}""", answer)
        val body = JSONObject(server.takeRequest().body.readUtf8())
        assertTrue(body.has("tools"))
        assertTrue(!body.has("response_format"))
        assertEquals(false, body.getBoolean("enable_thinking"))
        assertEquals("disabled", body.getJSONObject("thinking").getString("type"))
    }

    @Test
    fun `HTTP 500 翻成 E_SCHEMA_INVALID 并带上状态码`() {
        server.enqueue(MockResponse().setResponseCode(500).setBody("upstream boom"))

        val failure = assertThrows(EngineFailure::class.java) {
            runBlocking { client().extractPoints("{}", "p") }
        }

        assertTrue(failure.message.orEmpty().contains("HTTP 500"))
        assertTrue(failure.message.orEmpty().contains("upstream boom"))
    }

    @Test
    fun `截断后翻倍预算重试一次，第二次拿全就用它`() {
        server.enqueue(
            MockResponse().setBody(
                """{"choices":[{"finish_reason":"length","message":{"content":"{\"schema_version\":\"1.0\","}}]}""",
            ),
        )
        server.enqueue(
            MockResponse().setBody(
                """{"choices":[{"finish_reason":"stop","message":{"content":"{\"ok\":true}"}}]}""",
            ),
        )

        val answer = runBlocking { client().extractPoints("{}", "p") }

        assertEquals("""{"ok":true}""", answer)
        val first = JSONObject(server.takeRequest().body.readUtf8()).getInt("max_tokens")
        val second = JSONObject(server.takeRequest().body.readUtf8()).getInt("max_tokens")
        // 默认预算已提到 24576，翻倍会撞 32768 上限；断言「翻倍或被上限截住」。
        assertEquals(minOf(first * 2, 32768), second)
    }

    @Test
    fun `一直截断就报 E_SCHEMA_INVALID，不把半个 JSON 交给下游`() {
        repeat(6) {
            server.enqueue(
                MockResponse().setBody(
                    """{"choices":[{"finish_reason":"length","message":{"content":"{\"schema_version\":\"1.0\","}}]}""",
                ),
            )
        }

        val failure = assertThrows(EngineFailure::class.java) {
            runBlocking { client().extractPoints("{}", "p") }
        }

        assertTrue(failure.message.orEmpty().contains("截断"))
        assertTrue(failure.code == com.emptor.engine.store.ErrorCode.SCHEMA_INVALID)
    }

    @Test
    fun `空内容是失败不是空字符串`() {
        server.enqueue(
            MockResponse().setBody("""{"choices":[{"finish_reason":"stop","message":{"content":""}}]}"""),
        )

        val failure = assertThrows(EngineFailure::class.java) {
            runBlocking { client().extractPoints("{}", "p") }
        }

        assertTrue(failure.message.orEmpty().contains("空内容"))
    }

    @Test
    fun `模型先写一句人话也能把 JSON 抠出来`() {
        assertEquals(
            """{"a":1}""",
            ModelOutput.extractJsonObject("好的，结果如下：\n{\"a\":1}\n以上。"),
        )
        assertEquals(
            """{"a":1}""",
            ModelOutput.extractJsonObject("```json\n{\"a\":1}\n```"),
        )
        assertEquals(null, ModelOutput.extractJsonObject("抱歉，我无法完成"))
    }
}