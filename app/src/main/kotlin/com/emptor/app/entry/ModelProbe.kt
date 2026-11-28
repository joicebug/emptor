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
 * 把 HTTP 状态码或异常原文直接带回来，设置页里一按就知道卡在哪。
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
                val body = response.body?.string().orEmpty().replace('\n', ' ').take(160)
                if (response.isSuccessful) {
                    "连通正常：HTTP ${response.code}，模型可以调用"
                } else {
                    "服务有响应但拒绝：HTTP ${response.code}。$body"
                }
            }
        } catch (broken: Exception) {
            "连不上：${broken.javaClass.simpleName}：${broken.message ?: "没有详细信息"}"
        }
    }
}