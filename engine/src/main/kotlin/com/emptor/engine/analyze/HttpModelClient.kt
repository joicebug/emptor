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
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.util.Base64
import java.util.concurrent.TimeUnit

/**
 * OpenAI 兼容的 `/chat/completions` 客户端（DeepSeek / Moonshot / 自建 vLLM 都是这个形状）。
 *
 * 失败口径（P1-05，2026-12-24 起把「调用失败」和「输出格式不对」分开）：
 * - 连不上 / DNS / TLS / 读写异常：`E_MODEL_NETWORK`，message 带异常摘要（HTTP 已知时带状态码）
 * - 超时（OkHttp timeout / SocketTimeoutException / InterruptedIOException / HTTP 408、504）：
 *   `E_MODEL_TIMEOUT`
 * - HTTP 401、403：`E_MODEL_AUTH`；HTTP 402、429：`E_MODEL_QUOTA`
 * - 其它非 2xx（400 / 404 / 5xx…）：`E_MODEL_NETWORK`，message 带 HTTP 状态码
 * - 2xx 但不是 chat/completions 形状、空内容、翻倍到上限仍 `finish_reason=length`：`E_SCHEMA_INVALID`
 * - 输出不是 JSON / 不合 schema：交给 [Analyzer] 的 schema 校验兜底（`E_SCHEMA_INVALID`）
 *
 * 调用失败的消息统一以「模型调用失败（…）」开头，带 HTTP 状态码或异常摘要：用户据此判断是
 * 稍后重试（网络 / 超时）、去改凭据（鉴权）还是等额度（余额 / 限流）。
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

    override suspend fun transcribeAudio(wavBytes: ByteArray): String = withContext(Dispatchers.IO) {
        if (wavBytes.isEmpty()) {
            throw EngineFailure(ErrorCode.INVALID_ACTION, "录音内容为空")
        }
        val audioModel = resolveAudioModel(config)
        val encodedAudio = Base64.getEncoder().encodeToString(wavBytes)
        val userContent = JSONArray()
            .put(
                JSONObject()
                    .put("type", "input_audio")
                    .put(
                        "input_audio",
                        JSONObject()
                            .put("data", "data:audio/wav;base64,$encodedAudio")
                            .put("format", "wav"),
                    ),
            )
            .put(
                JSONObject()
                    .put("type", "text")
                    .put("text", "请准确转写这段中文语音内容，只输出转写后的纯文字，不要解释或加引号；若无清晰语音则输出空字符串。"),
            )
        val payload = JSONObject()
            .put("model", audioModel)
            .put(
                "messages",
                JSONArray().put(JSONObject().put("role", "user").put("content", userContent)),
            )
            .put("temperature", 0)
            .put("max_tokens", 256)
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
                ErrorCode.MODEL_NETWORK,
                "语音转写失败（网络）：${broken.message ?: broken.javaClass.simpleName}",
                broken,
            )
        }
        response.use { result ->
            val body = result.body?.string().orEmpty()
            if (!result.isSuccessful) {
                throw EngineFailure(
                    ErrorCode.SCHEMA_INVALID,
                    "语音转写失败（HTTP ${result.code}）：${body.take(160)}",
                )
            }
            readContent(body).trim()
        }
    }

    private fun resolveAudioModel(cfg: ModelConfig): String {
        val m = cfg.model.lowercase()
        return when {
            "omni" in m || "audio" in m -> cfg.model
            "qianwen" in cfg.baseUrl.lowercase() -> "qwen3.8-omni-flash"
            else -> cfg.model
        }
    }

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
            // 还没拿到响应（连接被拒 / DNS / TLS / 连接超时 / 整体调用超时）都走这里。
            throw transportFailure(broken)
        }

        return response.use { result ->
            // body.string() 自己会抛 IOException（读 body 超时、连接中途断开、响应被截短…）。
            // 不接住它会变成未映射的原始 IOException，直接穿透 Pipeline 的 EngineFailure 分支。
            val body = try {
                result.body?.string().orEmpty()
            } catch (broken: Exception) {
                // 状态行已经拿到时，HTTP 状态比「读 body 时断了」更能说明该怎么处置（401 去改 key、
                // 429 等额度）；异常摘要仍然写进 message，方便排查。2xx 的 body 读失败按 I/O 性质分。
                if (!result.isSuccessful) throw httpFailure(result.code, broken = broken)
                throw transportFailure(broken, httpCode = result.code)
            }
            if (!result.isSuccessful) throw httpFailure(result.code, body = body)
            readContent(body)
        }
    }

    /**
     * 连接 / 读取响应时的异常 → 错误码。
     *
     * `SocketTimeoutException` 与 `InterruptedIOException` 都是 OkHttp 的「超时」出口
     * （前者是读写 / 连接超时，后者还兜住 CallTimeoutException 一类）；其余 IOException 与
     * 其它调用异常一律按网络失败处置。
     */
    private fun transportFailure(broken: Exception, httpCode: Int? = null): EngineFailure {
        val timedOut = broken is SocketTimeoutException || broken is InterruptedIOException
        val code = if (timedOut) ErrorCode.MODEL_TIMEOUT else ErrorCode.MODEL_NETWORK
        val what = if (timedOut) "超时" else "网络"
        val status = httpCode?.let { "，HTTP $it 响应未读完" }.orEmpty()
        val summary = "${broken.javaClass.simpleName}: ${broken.message ?: "无详细信息"}"
        return EngineFailure(code, "模型调用失败（$what$status）：$summary", broken)
    }

    /**
     * HTTP 非 2xx → 错误码。
     *
     * 401/403 → 鉴权；402/429 → 额度；408/504 → 超时；其余（含 400/404/5xx）→ 网络。
     * 消息里一定带 HTTP 状态码与响应体摘要（若 body 没读成功则带异常摘要）。
     */
    private fun httpFailure(status: Int, body: String? = null, broken: Exception? = null): EngineFailure {
        val (code, what) = when (status) {
            401, 403 -> ErrorCode.MODEL_AUTH to "鉴权失败"
            402 -> ErrorCode.MODEL_QUOTA to "余额或额度不足"
            429 -> ErrorCode.MODEL_QUOTA to "请求过于频繁或额度不足"
            408, 504 -> ErrorCode.MODEL_TIMEOUT to "请求超时"
            else -> ErrorCode.MODEL_NETWORK to "服务不可用或响应异常"
        }
        val detail = if (broken != null) {
            "读取响应失败（${broken.javaClass.simpleName}: ${broken.message ?: "无详细信息"}）"
        } else {
            body.orEmpty().trim().replace(WHITESPACE, " ").take(200).ifEmpty { "响应体为空" }
        }
        return EngineFailure(code, "模型调用失败（HTTP $status，$what）：$detail", broken)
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
        val WHITESPACE = Regex("\\s+")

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
