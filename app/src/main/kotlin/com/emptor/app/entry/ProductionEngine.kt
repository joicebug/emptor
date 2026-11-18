package com.emptor.app.entry

import android.content.Context
import android.net.Uri
import com.emptor.engine.analyze.AnalysisService
import com.emptor.engine.analyze.Analyzer
import com.emptor.engine.analyze.AssetTextSource
import com.emptor.engine.analyze.HttpModelClient
import com.emptor.engine.analyze.ModelConfig
import com.emptor.engine.analyze.PromptRepository
import com.emptor.engine.analyze.SchemaRepository
import com.emptor.engine.api.EngineApi
import com.emptor.engine.api.EngineApiImpl
import com.emptor.engine.api.UriReader
import com.emptor.engine.compare.CompareService
import com.emptor.engine.compare.ConfirmRules
import com.emptor.engine.outbound.HttpPageFetcher
import com.emptor.engine.pipeline.Pipeline
import com.emptor.engine.store.MaterialStore
import com.emptor.engine.store.SessionStore
import com.emptor.engine.verify.Allowlist
import com.emptor.engine.verify.Verifier
import com.emptor.engine.verify.VerifyService
import com.emptor.engine.view.MlKitOcrEngine
import com.emptor.engine.view.ViewBuilder
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * A owns composition only; all ingestion, extraction, validation and conclusions
 * stay in D's modules. With no configured model, ② OCR/text parsing still works,
 * but an empty summary MUST NOT be described as a successful verification.
 */
internal fun createProductionEngine(context: Context): EngineApi {
    val app = context.applicationContext
    val root = File(app.filesDir, "engine")
    val sessions = SessionStore(root)
    val materials = MaterialStore(root, sessions::exists)
    val viewBuilder = ViewBuilder(root, MlKitOcrEngine())
    val prompts = PromptRepository(AssetTextSource(app.assets))
    val schemas = SchemaRepository(AssetTextSource(app.assets))
    val banned = readAsset(app, "rules/banned_words.txt")
        ?.lineSequence()?.map { it.substringBefore('#').trim() }?.filter { it.isNotEmpty() }?.toList()
        .orEmpty()

    // Never use Allowlist.ALLOW_ALL in production. The D-owned file is bundled
    // unchanged by :app's Gradle sourceSets configuration.
    val allowlist = readAsset(app, "allowlist.txt")?.let { Allowlist.parse(it) }
        ?.takeUnless { it.isEmpty }
    val config = ModelConfig.fromBuildConfig()?.takeIf { it.apiKey.isNotBlank() }
    val client = if (allowlist != null && config != null) HttpModelClient(config) else null
    val analysis = client?.let { AnalysisService(root, viewBuilder, Analyzer(it, prompts, schemas)) }
    val comparison = client?.let { CompareService(root, it, prompts, ConfirmRules(banned)) }
    val verify = if (client != null && analysis != null && allowlist != null) {
        VerifyService(
            root, viewBuilder, analysis, client, prompts,
            Verifier(allowlist = allowlist, bannedWords = banned),
            fetcher = HttpPageFetcher(allowlist),
        )
    } else null
    val pipeline = Pipeline(viewBuilder, materials::bySession, root, analysis, verify, comparison)

    val uriReader = UriReader { uri ->
        try {
            app.contentResolver.openInputStream(Uri.parse(uri))?.use { input ->
                // Bound allocations even if a shared content provider streams endless data.
                // Return one byte over D's 20 MB limit so D emits E_TOO_LARGE, not E_NOT_FOUND.
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                var remaining = 20 * 1024 * 1024 + 1
                while (remaining > 0) {
                    val n = input.read(buffer, 0, minOf(buffer.size, remaining))
                    if (n < 0) break
                    output.write(buffer, 0, n)
                    remaining -= n
                }
                output.toByteArray()
            }
        } catch (_: Exception) {
            null // D returns E_NOT_FOUND; never leak system paths in a UI exception.
        }
    }
    return EngineApiImpl(rootDir = root, uriReader = uriReader, compare = comparison, pipeline = pipeline)
}

private fun readAsset(context: Context, path: String): String? =
    try {
        context.assets.open(path).bufferedReader(Charsets.UTF_8).use { it.readText() }
    } catch (_: Exception) {
        null
    }
