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
import java.util.Base64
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

    override suspend fun extractPointsWithImage(viewJson: String, prompt: String, image: ByteArray?): String =
        complete(system = prompt, user = viewJson, image = image)

    override suspend fun extractPointsWithImages(
        viewJson: String,
        prompt: String,
        images: List<ByteArray>,
    ): String = complete(system = prompt, user = viewJson, images = images)

    override suspend fun verify(pointsJson: String, sourcesJson: String, prompt: String): String =
        complete(system = prompt, user = "【points】\n$pointsJson\n\n【检索正文】\n$sourcesJson")

    /**
     * 带服务端联网工具（DeepSeek 官方 `tools`）的提示层调用。
     *
     * 与普通 [complete] 的区别只有两处：请求体带 `tools`，且**不写 `response_format`**——
     * 官方文档写明声明联网工具后 `response_format` 只能为 text，带 json_object 会 400。
     * 模型仍然被提示词要求输出 JSON，[ModelOutput.extractJsonObject] 负责从自然语言里抠出来。
     */
    override suspend fun insightWithTools(inputJson: String, prompt: String, toolsJson: String): String =
        complete(system = prompt, user = inputJson, tools = toolsJson)

    private suspend fun complete(
        system: String,
        user: String,
        image: ByteArray? = null,
        images: List<ByteArray> = emptyList(),
        tools: String? = null,
    ): String = withContext(Dispatchers.IO) {
        // 截断不是「模型不会写」：推理型模型的思考也吃 max_tokens，预算一满就切半句。
        // 先按配置跑，真被截断就翻倍重来一次，最多到 MAX_TOKENS_CAP。
        var budget = config.maxTokens
        var content: String? = null
        while (content == null) {
            content = try {
                callOnce(system, user, budget, image, images, tools)
            } catch (truncated: Truncated) {
                if (budget >= MAX_TOKENS_CAP) {
                    throw EngineFailure(
                        ErrorCode.SCHEMA_INVALID,
                        "模型输出被 max_tokens（$budget）截断，未拿到完整 JSON",
                    )
                }
                budget = minOf(budget * 2, MAX_TOKENS_CAP)
                null
            }
        }
        content
    }

    private fun callOnce(
        system: String,
        user: String,
        maxTokens: Int,
        image: ByteArray?,
        images: List<ByteArray> = emptyList(),
        tools: String? = null,
    ): String {
        val payload = JSONObject().apply {
            put("model", config.model)
            put(
                "messages",
                JSONArray().apply {
                    put(JSONObject().put("role", "system").put("content", system))
                    put(
                        JSONObject().put("role", "user").put(
                            "content",
                            when {
                                image != null -> multimodalUser(user, listOf(image))
                                images.isNotEmpty() -> multimodalUser(user, images)
                                else -> user
                            },
                        ),
                    )
                },
            )
            put("temperature", 0)
            put("max_tokens", maxTokens)
            if (tools.isNullOrBlank()) {
                if (config.jsonMode) {
                    put("response_format", JSONObject().put("type", "json_object"))
                }
            } else {
                // 官方文档：声明联网工具后 response_format 只能为 text，否则 400。
                put("tools", JSONArray(tools))
            }
            if (config.disableThinking) {
                // 思考 token 算进 max_tokens：开着它 8192 都不够，关掉后同一次抽取 2 s 内返回、三百来个 token。
                // 旧 MaaS 认 enable_thinking；DeepSeek 官方（含带 tools 的调用）认 thinking.type=disabled。
                // 两套都带上：2026-12-18 实测两个端点同时接受，且都能真的关掉思考。
                put("enable_thinking", false)
                put("thinking", JSONObject().put("type", "disabled"))
            }
        }
        val encoded = payload.toString()
        val request = Request.Builder()
            .url(config.endpoint)
            .header("Authorization", "Bearer ${config.apiKey}")
            .header("Content-Type", "application/json")
            .post(encoded.toRequestBody(JSON))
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

        return response.use { result ->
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

    /**
     * 多模态 user 消息：文字在前、图在后（OpenAI 兼容格式，各厂商解析顺序一致）。
     * 图按 JPEG 传——[ImagePrep] 已经压过，这里不再判断格式。
     *
     * 多图顺序就是 [images] 的顺序；payload 里 `materials[].image_index` 必须与之一致。
     */
    private fun multimodalUser(text: String, images: List<ByteArray>): JSONArray {
        val content = JSONArray().put(JSONObject().put("type", "text").put("text", text))
        for (image in images) {
            content.put(
                JSONObject().put("type", "image_url").put(
                    "image_url",
                    JSONObject().put(
                        "url",
                        "data:image/jpeg;base64," + Base64.getEncoder().encodeToString(image),
                    ),
                ),
            )
        }
        return content
    }

    private fun readContent(body: String): String {
        val choice = try {
            JSONObject(body).getJSONArray("choices").getJSONObject(0)
        } catch (broken: Exception) {
            throw EngineFailure(ErrorCode.SCHEMA_INVALID, "模型响应不是 chat/completions 形状：${broken.message}", broken)
        }
        if (choice.optString("finish_reason") == "length") throw Truncated()
        val content = choice.optJSONObject("message")?.optString("content").orEmpty()
        if (content.isBlank()) {
            throw EngineFailure(ErrorCode.SCHEMA_INVALID, "模型返回空内容")
        }
        return content
    }

    /** finish_reason=length 的内部信号，由 [complete] 决定是否翻倍重试。 */
    private class Truncated : Exception()

    private companion object {
        const val MAX_TOKENS_CAP = 32768
        val JSON = "application/json; charset=utf-8".toMediaType()

        fun defaultClient(config: ModelConfig): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(config.timeoutSeconds, TimeUnit.SECONDS)
            .readTimeout(config.timeoutSeconds, TimeUnit.SECONDS)
            .callTimeout(config.timeoutSeconds + 15, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }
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
