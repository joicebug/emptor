package com.emptor.engine.analyze

import com.emptor.engine.BuildConfig

/**
 * 模型接入参数。刻意做成数据类而不是读全局配置：
 * 单测要能指向 `MockWebServer`，:app 也要能在设置页里改。
 *
 * 默认值来自 `local.properties`（不进仓库）：
 * ```
 * emptor.model.baseUrl=https://api.deepseek.com/v1
 * emptor.model.apiKey=sk-...
 * emptor.model.name=deepseek-chat
 * ```
 * 生产环境只读取运行期 Keystore 配置；APK 的 BuildConfig 字段保持为空。
 */
data class ModelConfig(
    val baseUrl: String,
    val apiKey: String,
    val model: String,
    val timeoutSeconds: Long = 60,
    val maxTokens: Int = 8192,
    /** 有的厂商不认 `response_format`，兜底关掉也能用（提示词已经要求只输出 JSON）。 */
    val jsonMode: Boolean = true,
) {

    /** 兼容 `https://host/v1` 与 `https://host/v1/chat/completions` 两种写法。 */
    val endpoint: String
        get() = baseUrl.trimEnd('/').let {
            if (it.endsWith("/chat/completions")) it else "$it/chat/completions"
        }

    val configured: Boolean
        get() = baseUrl.isNotBlank() && model.isNotBlank()

    fun runtimeValid(): Boolean = runCatching {
        val uri = java.net.URI(baseUrl)
        uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank() &&
            uri.userInfo == null && uri.query == null && uri.fragment == null &&
            apiKey.isNotBlank() && model.isNotBlank() &&
            listOf(baseUrl, apiKey, model).none { it.any(Char::isISOControl) }
    }.getOrDefault(false)

    companion object {

        fun fromBuildConfig(): ModelConfig? {
            val config = ModelConfig(
                baseUrl = BuildConfig.MODEL_BASE_URL,
                apiKey = BuildConfig.MODEL_API_KEY,
                model = BuildConfig.MODEL_NAME,
            )
            return config.takeIf { it.configured }
        }
    }
}
