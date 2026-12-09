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
    val timeoutSeconds: Long = 90,
    /**
     * 单次抽取的 token 预算。2026-12-08 从 8192 提到 16384；2026-12-09 提到 24576：
     * 会话级一次最多 4 份材料，按每份 20 条点估，16384 仍可能被思考 token 挤到截断。
     * [HttpModelClient] 仍会在截断时翻倍重试，上限 32768。
     */
    val maxTokens: Int = 24576,
    /** 有的厂商不认 `response_format`，兜底关掉也能用（提示词已经要求只输出 JSON）。 */
    val jsonMode: Boolean = true,
    /**
     * 推理型模型（如 deepseek-v4.1、qwen3）默认会先「想」一大段，思考 token 也算进 max_tokens：
     * 一次抽取能烧掉 8192 并触发截断重试，真机上直接撞 60 s 读超时。
     * 我们只要结构化 JSON，不需要思考，所以默认关掉；对方端点不认这个字段时可设为 false。
     */
    val disableThinking: Boolean = true,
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
