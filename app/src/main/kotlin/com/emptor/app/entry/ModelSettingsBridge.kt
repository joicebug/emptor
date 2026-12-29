package com.emptor.app.entry

import android.content.Context
import com.emptor.engine.analyze.ModelConfig
import com.emptor.engine.config.ModelConfigStore

internal class ModelSettingsBridge(context: Context) {
    data class Summary(val baseUrl: String, val model: String)
    private val store = ModelConfigStore(context)
    private val bundled = ModelConfig.fromBuildConfig()?.takeIf { it.runtimeValid() }
    val embedded = bundled?.let { Summary(it.baseUrl, it.model) }
    fun current() = (store.load() ?: bundled)?.let { Summary(it.baseUrl, it.model) }
    fun hasSaved() = store.load() != null
    fun clear() = store.clear()

    private fun checked(url: String, key: String, model: String): ModelConfig {
        val old = store.load() ?: bundled
        // Never forward a stored key to a different endpoint.
        require(key.isNotBlank() || old?.baseUrl == url.trim())
        return ModelConfig(url.trim(), key.trim().ifBlank { old?.apiKey.orEmpty() }, model.trim())
            .also { require(it.runtimeValid()) }
    }

    fun probe(url: String, key: String, model: String) = ModelProbe.probe(checked(url, key, model))
    fun save(url: String, key: String, model: String) = store.save(checked(url, key, model))
}
