package com.emptor.engine.analyze

import com.emptor.engine.store.EngineFailure
import com.emptor.engine.store.ErrorCode
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.ServerSocket
import java.util.concurrent.TimeUnit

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

    private fun config(jsonMode: Boolean = true, baseUrl: String = server.url("/v1").toString()): ModelConfig =
        ModelConfig(
            baseUrl = baseUrl,
            apiKey = "sk-test",
            model = "test-model",
            timeoutSeconds = 5,
            jsonMode = jsonMode,
        )

    private fun client(jsonMode: Boolean = true): HttpModelClient = HttpModelClient(config(jsonMode))

    /** 只把超时调短，避免单测真的等 5 秒；连接与整体调用上限仍留足余量。 */
    private fun fastClient(readTimeoutMs: Long = 250): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(1_000, TimeUnit.MILLISECONDS)
        .readTimeout(readTimeoutMs, TimeUnit.MILLISECONDS)
        .writeTimeout(1_000, TimeUnit.MILLISECONDS)
        .callTimeout(5_000, TimeUnit.MILLISECONDS)
        .retryOnConnectionFailure(false)
        .build()

    private fun failureFor(client: HttpModelClient): EngineFailure =
        assertThrows(EngineFailure::class.java) { runBlocking { client.extractPoints("{}", "p") } }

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
    fun `HTTP 500 与 503 映射为 E_MODEL_NETWORK，带状态码与响应摘要，且不自行重试`() {
        for (status in listOf(500, 503)) {
            server.enqueue(MockResponse().setResponseCode(status).setBody("upstream boom $status"))

            val failure = failureFor(client())

            assertEquals("HTTP $status", ErrorCode.MODEL_NETWORK, failure.code)
            assertTrue(failure.message.orEmpty(), failure.message.orEmpty().contains("模型调用失败（HTTP $status"))
            assertTrue(failure.message.orEmpty(), failure.message.orEmpty().contains("upstream boom $status"))
        }
        // P1-05：失败映射归映射，「模型客户端不自行重试」不变——每个 HTTP 只打了一次。
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `其他非 2xx（400、404）也映射为 E_MODEL_NETWORK`() {
        for (status in listOf(400, 404)) {
            server.enqueue(MockResponse().setResponseCode(status).setBody("bad request"))

            val failure = failureFor(client())

            assertEquals("HTTP $status", ErrorCode.MODEL_NETWORK, failure.code)
            assertTrue(failure.message.orEmpty(), failure.message.orEmpty().contains("模型调用失败（HTTP $status"))
        }
    }

    @Test
    fun `HTTP 401 与 403 映射为 E_MODEL_AUTH 并带状态码与摘要`() {
        for (status in listOf(401, 403)) {
            server.enqueue(MockResponse().setResponseCode(status).setBody("""{"error":"bad key"}"""))

            val failure = failureFor(client())

            assertEquals("HTTP $status", ErrorCode.MODEL_AUTH, failure.code)
            assertTrue(failure.message.orEmpty(), failure.message.orEmpty().contains("模型调用失败（HTTP $status"))
            assertTrue(failure.message.orEmpty(), failure.message.orEmpty().contains("bad key"))
        }
    }

    @Test
    fun `HTTP 402 与 429 映射为 E_MODEL_QUOTA 并带状态码与摘要`() {
        for (status in listOf(402, 429)) {
            server.enqueue(MockResponse().setResponseCode(status).setBody("insufficient balance"))

            val failure = failureFor(client())

            assertEquals("HTTP $status", ErrorCode.MODEL_QUOTA, failure.code)
            assertTrue(failure.message.orEmpty(), failure.message.orEmpty().contains("模型调用失败（HTTP $status"))
            assertTrue(failure.message.orEmpty(), failure.message.orEmpty().contains("insufficient balance"))
        }
    }

    @Test
    fun `HTTP 408 与 504 映射为 E_MODEL_TIMEOUT 并带状态码`() {
        for (status in listOf(408, 504)) {
            server.enqueue(MockResponse().setResponseCode(status).setBody("gateway timeout"))

            val failure = failureFor(client())

            assertEquals("HTTP $status", ErrorCode.MODEL_TIMEOUT, failure.code)
            assertTrue(failure.message.orEmpty(), failure.message.orEmpty().contains("模型调用失败（HTTP $status"))
            assertTrue(failure.message.orEmpty(), failure.message.orEmpty().contains("模型调用失败（"))
        }
    }

    @Test
    fun `连接被拒映射为 E_MODEL_NETWORK 并带异常摘要`() {
        // 拿一个刚释放的本机端口：连上去必然被拒，不走真网络。
        val deadPort = ServerSocket(0).use { it.localPort }
        val dead = HttpModelClient(
            ModelConfig(
                baseUrl = "http://127.0.0.1:$deadPort/v1",
                apiKey = "sk-test",
                model = "test-model",
                timeoutSeconds = 2,
            ),
        )

        val failure = failureFor(dead)

        assertEquals(ErrorCode.MODEL_NETWORK, failure.code)
        assertTrue(failure.message.orEmpty(), failure.message.orEmpty().contains("模型调用失败（网络）"))
        assertTrue(failure.message.orEmpty(), failure.message.orEmpty().contains("Exception"))
    }

    @Test
    fun `等响应超时（execute 阶段）映射为 E_MODEL_TIMEOUT 并带异常摘要`() {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))

        val failure = failureFor(HttpModelClient(config(), fastClient()))

        assertEquals(ErrorCode.MODEL_TIMEOUT, failure.code)
        assertTrue(failure.message.orEmpty(), failure.message.orEmpty().contains("模型调用失败（超时）"))
        assertTrue(failure.message.orEmpty(), failure.message.orEmpty().contains("SocketTimeoutException"))
    }

    @Test
    fun `读 body 超时（response body string 抛的 IOException）映射为 E_MODEL_TIMEOUT`() {
        server.enqueue(
            MockResponse()
                .setBody("""{"choices":[{"finish_reason":"stop","message":{"content":"{\"ok\":true}"}}]}""")
                .setBodyDelay(1, TimeUnit.SECONDS),
        )

        val failure = failureFor(HttpModelClient(config(), fastClient(readTimeoutMs = 250)))

        assertEquals(ErrorCode.MODEL_TIMEOUT, failure.code)
        assertTrue(failure.message.orEmpty(), failure.message.orEmpty().contains("模型调用失败（超时"))
        assertTrue(failure.message.orEmpty(), failure.message.orEmpty().contains("HTTP 200"))
        assertTrue(failure.message.orEmpty(), failure.message.orEmpty().contains("SocketTimeoutException"))
    }

    @Test
    fun `读 body 中途断开（response body string 抛的 IOException）映射为 E_MODEL_NETWORK`() {
        server.enqueue(
            MockResponse()
                .setBody("x".repeat(100_000))
                .setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY),
        )

        val failure = failureFor(client())

        assertEquals(ErrorCode.MODEL_NETWORK, failure.code)
        assertTrue(failure.message.orEmpty(), failure.message.orEmpty().startsWith("模型调用失败（网络"))
        assertTrue(failure.message.orEmpty(), failure.message.orEmpty().contains("HTTP 200 响应未读完"))
        assertTrue(failure.message.orEmpty(), failure.message.orEmpty().contains("Exception"))
    }

    @Test
    fun `非 2xx 且读 body 失败时仍按 HTTP 状态映射（401 到 E_MODEL_AUTH）并带异常摘要`() {
        server.enqueue(
            MockResponse()
                .setResponseCode(401)
                .setBody("x".repeat(100_000))
                .setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY),
        )

        val failure = failureFor(client())

        assertEquals(ErrorCode.MODEL_AUTH, failure.code)
        assertTrue(failure.message.orEmpty(), failure.message.orEmpty().contains("模型调用失败（HTTP 401"))
        assertTrue(failure.message.orEmpty(), failure.message.orEmpty().contains("读取响应失败"))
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
        assertTrue(failure.code == ErrorCode.SCHEMA_INVALID)
    }

    @Test
    fun `空内容是失败不是空字符串`() {
        server.enqueue(
            MockResponse().setBody("""{"choices":[{"finish_reason":"stop","message":{"content":""}}]}"""),
        )

        val failure = assertThrows(EngineFailure::class.java) {
            runBlocking { client().extractPoints("{}", "p") }
        }

        assertEquals(ErrorCode.SCHEMA_INVALID, failure.code)
        assertTrue(failure.message.orEmpty().contains("空内容"))
    }

    @Test
    fun `不是 chat completions 形状的 200 响应仍是 E_SCHEMA_INVALID`() {
        server.enqueue(MockResponse().setBody("""{"error":{"message":"gateway misconfigured"}}"""))

        val failure = failureFor(client())

        assertEquals(ErrorCode.SCHEMA_INVALID, failure.code)
        assertTrue(failure.message.orEmpty().contains("不是 chat/completions 形状"))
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
