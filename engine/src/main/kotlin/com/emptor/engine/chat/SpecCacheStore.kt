package com.emptor.engine.chat

import com.emptor.engine.api.FactOrigin
import com.emptor.engine.api.SpecPatchEvent
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.text.Normalizer

/**
 * A 类公开客观参数的独立只读缓存（`<rootDir>/rag/spec_cache.json`，默认 7 天有效）。
 *
 * 与个人经验 RAG 库（[RagKnowledgeStore]）物理隔离：外部公开参数绝不写入个人记忆，
 * 也不参与个人偏好召回或覆盖当前商家承诺。
 */
internal class SpecCacheStore(
    private val rootDir: File,
    private val clock: () -> Long = System::currentTimeMillis,
    private val ttlMs: Long = 7L * 24 * 3600 * 1000,
) {
    private val ragDir = File(rootDir, "rag")
    private val file = File(ragDir, "spec_cache.json")
    private val lock = Any()

    data class CachedSpec(
        val key: String,
        val modelName: String,
        val specName: String,
        val value: String,
        val origin: FactOrigin,
        val sourceUrl: String?,
        val expiresAt: Long,
    ) {
        fun toPatch(offerKey: String): SpecPatchEvent = SpecPatchEvent(
            offerKey = offerKey,
            modelName = modelName,
            specName = specName,
            value = value,
            origin = origin,
            sourceUrl = sourceUrl,
        )
    }

    fun get(modelName: String, specName: String): CachedSpec? = synchronized(lock) {
        val now = clock()
        val key = cacheKey(modelName, specName)
        loadUnlocked().firstOrNull { it.key == key && it.expiresAt > now }
    }

    fun put(
        modelName: String,
        specName: String,
        value: String,
        origin: FactOrigin,
        sourceUrl: String?,
    ) = synchronized(lock) {
        val now = clock()
        val key = cacheKey(modelName, specName)
        val entries = loadUnlocked()
            .filter { it.expiresAt > now && it.key != key }
            .toMutableList()
        entries.add(
            CachedSpec(
                key = key,
                modelName = modelName.trim(),
                specName = specName.trim(),
                value = value.trim(),
                origin = origin,
                sourceUrl = sourceUrl?.takeIf { it.isNotBlank() },
                expiresAt = now + ttlMs,
            ),
        )
        saveUnlocked(entries)
    }

    private fun loadUnlocked(): List<CachedSpec> {
        if (!file.isFile) return emptyList()
        val raw = runCatching { file.readText(Charsets.UTF_8) }.getOrNull().orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONObject(raw).optJSONArray("entries") ?: return@runCatching emptyList()
            List(arr.length()) { i ->
                val obj = arr.getJSONObject(i)
                CachedSpec(
                    key = obj.getString("key"),
                    modelName = obj.getString("model_name"),
                    specName = obj.getString("spec_name"),
                    value = obj.getString("value"),
                    origin = runCatching { FactOrigin.valueOf(obj.getString("origin")) }
                        .getOrDefault(FactOrigin.EXTERNAL_UNVERIFIED),
                    sourceUrl = obj.optString("source_url").ifBlank { null },
                    expiresAt = obj.optLong("expires_at", 0L),
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun saveUnlocked(entries: List<CachedSpec>) {
        ragDir.mkdirs()
        val arr = JSONArray()
        for (e in entries) {
            arr.put(
                JSONObject()
                    .put("key", e.key)
                    .put("model_name", e.modelName)
                    .put("spec_name", e.specName)
                    .put("value", e.value)
                    .put("origin", e.origin.name)
                    .put("source_url", e.sourceUrl ?: "")
                    .put("expires_at", e.expiresAt),
            )
        }
        val tmp = File(ragDir, "${file.name}.tmp")
        FileOutputStream(tmp).use { out ->
            out.write(JSONObject().put("schema_version", 1).put("entries", arr).toString().toByteArray(Charsets.UTF_8))
            out.flush()
            out.fd.sync()
        }
        try {
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: Exception) {
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    companion object {
        internal fun cacheKey(modelName: String, specName: String): String {
            fun norm(s: String) = Normalizer.normalize(s, Normalizer.Form.NFKC)
                .lowercase()
                .replace(Regex("\\s+"), "")
            return "${norm(modelName)}::${norm(specName)}"
        }
    }
}
