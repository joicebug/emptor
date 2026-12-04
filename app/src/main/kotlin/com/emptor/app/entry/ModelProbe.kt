package com.emptor.app.entry

import com.emptor.engine.analyze.ModelConfig
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * 模型连通性自检（P58）。
 *
 * 引擎把所有调用失败都归到 `E_SCHEMA_INVALID`（P51 裁决不改错误码），用户看到这个码
 * 分不清是「超时 / 密钥不对 / 网络访问不到」。这里只发一条 4 个 token 的请求，
 * 返回安全的 HTTP 分类，不显示服务响应原文或可能带敏感值的异常。
 *
 * 只做诊断：不落盘、不改配置、不碰材料。
 */
object ModelProbe {

    private val JSON = "application/json; charset=utf-8".toMediaType()

    private val http = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .build()

    fun probe(config: ModelConfig): String {
        val payload = JSONObject().apply {
            put("model", config.model)
            put(
                "messages",
                JSONArray().put(JSONObject().put("role", "user").put("content", "ping")),
            )
            put("max_tokens", 4)
            put("temperature", 0)
        }
        val request = Request.Builder()
            .url(config.endpoint)
            .header("Authorization", "Bearer ${config.apiKey}")
            .header("Content-Type", "application/json")
            .post(payload.toString().toRequestBody(JSON))
            .build()
        return try {
            http.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    "连通正常：HTTP ${response.code}，模型可以调用"
                } else {
                    when(response.code) {
                        401,403 -> "鉴权未通过（HTTP ${response.code}），请检查密钥及权限。"
                        404 -> "服务路径或模型不存在（HTTP 404），请检查地址和模型名。"
                        429 -> "服务达到额度或频率限制（HTTP 429）。"
                        in 500..599 -> "模型服务暂不可用（HTTP ${response.code}）。"
                        else -> "服务拒绝请求（HTTP ${response.code}），请核对模型名称与接口格式。"
                    }
                }
            }
        } catch (broken: Exception) {
            when(broken) {
                is java.net.SocketTimeoutException -> "连接或响应超时，请检查网络和服务状态。"
                is java.net.UnknownHostException -> "无法解析服务地址，请检查 HTTPS 地址。"
                is javax.net.ssl.SSLException -> "HTTPS 验证失败，请检查服务证书。"
                else -> "无法连接模型服务，请检查网络和地址。"
            }
        }
    }
}