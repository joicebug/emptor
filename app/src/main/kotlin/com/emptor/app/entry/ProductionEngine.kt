package com.emptor.app.entry

import android.content.Context
import android.content.res.AssetManager
import android.net.Uri
import com.emptor.engine.BuildConfig
import com.emptor.engine.analyze.AnalysisService
import com.emptor.engine.analyze.Analyzer
import com.emptor.engine.analyze.HttpModelClient
import com.emptor.engine.analyze.ModelConfig
import com.emptor.engine.analyze.PromptRepository
import com.emptor.engine.analyze.SchemaRepository
import com.emptor.engine.analyze.TextSource
import com.emptor.engine.api.EngineApi
import com.emptor.engine.api.EngineApiImpl
import com.emptor.engine.api.UriReader
import com.emptor.engine.compare.CompareService
import com.emptor.engine.compare.ConfirmRules
import com.emptor.engine.config.ModelConfigStore
import com.emptor.engine.outbound.HttpPageFetcher
import com.emptor.engine.pipeline.Pipeline
import com.emptor.engine.privacy.OutboundMasker
import com.emptor.engine.store.MaterialStore
import com.emptor.engine.view.MlKitOcrEngine
import com.emptor.engine.view.ViewBuilder
import com.emptor.engine.verify.Allowlist
import com.emptor.engine.verify.Verifier
import com.emptor.engine.verify.VerifyService
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Production injection of the real engine: sessions, materials, jobs **and the six-step chain**.
 *
 * 2026-11-19：A 等的出站门禁已经落在 `engine/privacy/OutboundMasker`——L2 遮盖会把 View 的
 * 副本写盘并给材料记 `masked=1` + `masked_path`，L3 `assertClean` 在真正发请求前把整段
 * payload 再扫一遍，漏网的敏感串直接拒发。门禁在，所以这里接上 `Pipeline`：
 * `DONE` 的含义从「材料已入库」变成「② 建 View → ③ 出点 → ④ 查证 → ⑤ 减法」都跑过。
 *
 * 没配模型（`local.properties` 没有 `emptor.model.*`，BuildConfig 三字段为空串）时**不接**
 * ③④⑤：Pipeline 只跑 ②，job 照样 `DONE`，`getSessionSummary` 退回「还没生成」的显式报错。
 * 装包的人看到的是「材料已收下，尚未分析」，而不是静默的空清单。
 */
internal fun createProductionEngine(context: Context): EngineApi {
    val app = context.applicationContext
    val root = File(app.filesDir, "engine")
    val assets = app.assets

    val uriReader = UriReader { uri ->
        try {
            app.contentResolver.openInputStream(Uri.parse(uri))?.use { input ->
                // Bound allocations even if a shared content provider streams endless data.
                // One byte above the 20 MB limit lets D return E_TOO_LARGE.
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
            null // D maps unreadable or revoked content URIs to E_NOT_FOUND.
        }
    }

    // 与 EngineApiImpl 内部那份指向同一个目录；这里只用于遮盖落盘与页型回写。
    // 两者都只做「单条材料的小改写」，且都在同一个会话锁里串行，不会互相踩索引。
    val materials = MaterialStore(root)
    val viewBuilder = ViewBuilder(
        materialsDir = root,
        ocr = MlKitOcrEngine(),
        onPageKind = { materialId, pageKind ->
            runCatching { materials.setPageKind(materialId, pageKind) }
        },
    )

    // P31：设置页填的运行期配置优先，没有再退回打包时的 BuildConfig。
    // 两者都没有就是离线包（只跑 ① 落盘 + ② 建 View）。
    val config = ModelConfigStore(app).load() ?: ModelConfig.fromBuildConfig()
    if (config == null) {
        // 离线包：只有 ① 落盘 + ② 建 View。不假装分析过。
        val viewOnly = Pipeline(
            viewBuilder = viewBuilder,
            materialsOf = { sessionId -> materials.bySession(sessionId) },
            reportDir = root,
        )
        return EngineApiImpl(rootDir = root, uriReader = uriReader, pipeline = viewOnly)
    }

    val client = HttpModelClient(config)
    val prompts = PromptRepository(AssetBundleTextSource(assets, BuildConfig.PROMPT_DIR))
    val schemas = SchemaRepository(AssetBundleTextSource(assets, ""))
    val banned = readLines(assets, "rules/banned_words.txt")
    // 白名单没打包进来时退到「一律拒」而不是「一律放行」（P38）：宁可 ④ 说站点不在白名单
    val allowlist = Allowlist.parseOrDeny(readText(assets, "allowlist.txt").orEmpty())
    val masker = OutboundMasker(root, materials)

    val analysis = AnalysisService(root, viewBuilder, Analyzer(client, prompts, schemas), masker)
    val verify = VerifyService(
        materialsDir = root,
        viewBuilder = viewBuilder,
        analysis = analysis,
        client = client,
        prompts = prompts,
        verifier = Verifier(allowlist = allowlist, bannedWords = banned),
        fetcher = HttpPageFetcher(allowlist),
        masker = masker,
    )
    val compare = CompareService(
        materialsDir = root,
        client = client,
        prompts = prompts,
        rules = ConfirmRules(banned),
    )
    val pipeline = Pipeline(
        viewBuilder = viewBuilder,
        materialsOf = { sessionId -> materials.bySession(sessionId) },
        reportDir = root,
        analysis = analysis,
        verify = verify,
        compare = compare,
    )

    return EngineApiImpl(
        rootDir = root,
        uriReader = uriReader,
        compare = compare,
        pipeline = pipeline,
    )
}

/**
 * 从 APK assets 读文本。先按 [dir] 找，找不到再退到 assets 根：
 * `prompts/` 是用 `assets.srcDir(rootProject.file("prompts"))` 挂进来的，里面的文件落在
 * assets **根**（`assets/extract.md`），而 `BuildConfig.PROMPT_DIR` 仍是 `"prompts"`——
 * 这个兜底让两种挂法都能读，B 改目录名时也不会突然全空。
 */
private class AssetBundleTextSource(
    private val assets: AssetManager,
    private val dir: String,
) : TextSource {

    override fun read(name: String): String? {
        if (dir.isNotBlank()) readText(assets, "$dir/$name")?.let { return it }
        return readText(assets, name)
    }
}

private fun readText(assets: AssetManager, path: String): String? = try {
    assets.open(path).bufferedReader(Charsets.UTF_8).use { it.readText() }
} catch (_: Exception) {
    null
}

private fun readLines(assets: AssetManager, path: String): List<String> =
    readText(assets, path)
        ?.lineSequence()
        ?.map { it.trim() }
        ?.filter { it.isNotEmpty() }
        ?.toList()
        ?: emptyList()