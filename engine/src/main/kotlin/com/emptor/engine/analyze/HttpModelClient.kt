package com.emptor.engine.analyze

import com.emptor.engine.store.EngineFailure
import com.emptor.engine.store.ErrorCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * OpenAI 兼容的 `/chat/completions` 客户端（DeepSeek / Moonshot / 自建 vLLM 都是这个形状）。
 *
 * 失败口径（契约错误码里没有「调用失败」这一项，这里全部归到 `E_SCHEMA_INVALID`）：
 * - 网络不通 / 超时 / 非 2xx：`E_SCHEMA_INVALID`，message 以「模型调用失败」开头，带 HTTP 状态或异常摘要
 * - 输出被截断（`finish_reason=length`）：同样报 `E_SCHEMA_INVALID`
 * - 输出不是 JSON：交给 [Analyzer] 的 schema 校验兜底
 *
 * 这层**不重试**：重试一次的策略在 [Analyzer]，否则一次调用会放大成四次。
 */
class HttpModelClient(
    private val config: ModelConfig,
    private val http: OkHttpClient = defaultClient(config),
) : ModelClient {

    override suspend fun extractPoints(viewJson: String, prompt: String): String =
        complete(system = prompt, user = viewJson)

    override suspend fun verify(pointsJson: String, sourcesJson: String, prompt: String): String =
        complete(system = prompt, user = "【points】\n$pointsJson\n\n【检索正文】\n$sourcesJson")

    private suspend fun complete(system: String, user: String): String = withContext(Dispatchers.IO) {
        val payload = JSONObject().apply {
            put("model", config.model)
            put(
                "messages",
                JSONArray().apply {
                    put(JSONObject().put("role", "system").put("content", system))
                    put(JSONObject().put("role", "user").put("content", user))
                },
            )
            put("temperature", 0)
            put("max_tokens", config.maxTokens)
            if (config.jsonMode) {
                put("response_format", JSONObject().put("type", "json_object"))
            }
        }
        val request = Request.Builder()
            .url(config.endpoint)
            .header("Authorization", "Bearer ${config.apiKey}")
            .header("Content-Type", "application/json")
            .post(payload.toString().toRequestBody(JSON))
            .build()

        val response = try {
            http.newCall(request).execute()
        } catch (broken: Exception) {
            throw EngineFailure(
                ErrorCode.SCHEMA_INVALID,
                "模型调用失败（网络）：${broken.javaClass.simpleName}: ${broken.message}",
                broken,
            )
        }

        response.use { result ->
            val body = result.body?.string().orEmpty()
            if (!result.isSuccessful) {
                throw EngineFailure(
                    ErrorCode.SCHEMA_INVALID,
                    "模型调用失败（HTTP ${result.code}）：${body.take(200)}",
                )
            }
            readContent(body)
        }
    }

    private fun readContent(body: String): String {
        val choice = try {
            JSONObject(body).getJSONArray("choices").getJSONObject(0)
        } catch (broken: Exception) {
            throw EngineFailure(ErrorCode.SCHEMA_INVALID, "模型响应不是 chat/completions 形状：${broken.message}", broken)
        }
        if (choice.optString("finish_reason") == "length") {
            throw EngineFailure(ErrorCode.SCHEMA_INVALID, "模型输出被 max_tokens 截断，未拿到完整 JSON")
        }
        val content = choice.optJSONObject("message")?.optString("content").orEmpty()
        if (content.isBlank()) {
            throw EngineFailure(ErrorCode.SCHEMA_INVALID, "模型返回空内容")
        }
        return content
    }

    private companion object {
        val JSON = "application/json; charset=utf-8".toMediaType()

        fun defaultClient(config: ModelConfig): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(config.timeoutSeconds, TimeUnit.SECONDS)
            .readTimeout(config.timeoutSeconds, TimeUnit.SECONDS)
            .callTimeout(config.timeoutSeconds + 15, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }
}

/**
 * 离线用：不联网，按给定逻辑直接产出字符串。
 *
 * 两个用途——单测里喂 golden / 坏 JSON；演示机器上没配 key 时让整条链路照常走通。
 */
class FakeModelClient(
    private val respond: (viewJson: String, prompt: String) -> String,
) : ModelClient {

    override suspend fun extractPoints(viewJson: String, prompt: String): String = respond(viewJson, prompt)

    override suspend fun verify(pointsJson: String, sourcesJson: String, prompt: String): String =
        """{"schema_version":"1.0","findings":[]}"""
}

/** 模型偶尔会用 ```json 包一层，或者先写一句「好的」，这里把 JSON 对象抠出来。 */
object ModelOutput {

    fun extractJsonObject(raw: String): String? {
        val trimmed = raw.trim()
        val withoutFence = if (trimmed.startsWith("```")) {
            trimmed.removePrefix("```").let { body ->
                body.substringAfter('\n', body).substringBeforeLast("```").trim()
            }
        } else {
            trimmed
        }
        val start = withoutFence.indexOf('{')
        val end = withoutFence.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return withoutFence.substring(start, end + 1)
    }
}