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
import com.emptor.engine.analyze.SessionExtractionService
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
import com.emptor.engine.store.SessionStore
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
 * 无模型配置时保留原始材料待处理；运行期配置保存后下一任务生效。
 */
/**
 * 测试期出站遮盖开关（2026-12-08 决定）：true 时不遮盖、不拦截，先把功能跑通。
 *
 * 这是「关掉过滤器」而不是「删掉过滤器」：`OutboundMasker`、规则、单测和落盘格式都还在，
 * 产品后期要恢复隐私处理时改回 false 即可。A 侧 P0 的验收仍按「开关打开时有效」跑。
 */
private const val TEST_PERIOD_UNMASKED = true

internal fun createProductionEngine(context: Context): EngineApi {
    val app = context.applicationContext
    val root = File(app.filesDir, "engine")
    val assets = app.assets

    val uriReader = UriReader { uri ->
        try {
            val parsed = Uri.parse(uri)
            if (parsed.scheme != "content") return@UriReader null
            app.contentResolver.openInputStream(parsed)?.use { input ->
                // Bound allocations even if a shared content provider streams endless data.
                // One byte above the 20 MB limit lets D return E_TOO_LARGE.
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                var remaining = 20 * 1024 * 1024 + 1
                while (remaining > 0) {
                    val n = input.read(buffer, 0, minOf(buffer.size, remaining))
                    if (n < 0) break
                    if (n == 0) break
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
    val sessions = SessionStore(root)
    val materials = MaterialStore(root, sessions::exists)
    // 落盘后把材料归到商品：⑥ 的最终归属由模型判（AiGrouper），没配模型或模型挂了退回这里。
    val grouper = com.emptor.engine.group.ProductGrouper(
        materials = materials,
        groups = com.emptor.engine.group.GroupStore(root),
    )
    val viewBuilder = ViewBuilder(
        materialsDir = root,
        ocr = MlKitOcrEngine(),
        onPageKind = { materialId, pageKind ->
            runCatching { materials.setPageKind(materialId, pageKind) }
        },
    )

    // Keep one EngineApi for the process. Each queued job snapshots the runtime config
    // once when it starts, so editing credentials cannot interrupt a running job.
    val configStore = ModelConfigStore(app)
    // 演示构建可以把模型参数编进包里（P31 修订，2026-11-28）：
    // 用户自己在设置页存过一份就用用户的，没存或存得不完整就退回内置那份。
    fun currentModelConfig(): ModelConfig? =
        configStore.load()?.takeIf { it.runtimeValid() }
            ?: ModelConfig.fromBuildConfig()?.takeIf { it.runtimeValid() }
    val prompts = PromptRepository(AssetBundleTextSource(assets, BuildConfig.PROMPT_DIR))
    val schemas = SchemaRepository(AssetBundleTextSource(assets, ""))
    val banned = readLines(assets, "rules/banned_words.txt")
    val allowlist = Allowlist.parseOrDeny(readText(assets, "allowlist.txt").orEmpty())
    val reader = CompareService(root, null, prompts, ConfirmRules(banned))
    // 提示层实例随运行时模型配置创建；EngineApi 通过 provider 读同一个实例，
    // 否则生成写盘了、读取还是 null（A 永远拿不到）。与 runtimePipeline 同一个模式。
    // The read/write-only service is available before the first model run; runtime pipeline replaces it with the configured generator.
    var precautionRef: com.emptor.engine.precaution.PrecautionService? = com.emptor.engine.precaution.PrecautionService(
        rootDir = root, client = null, prompts = prompts, materials = materials,
        groups = com.emptor.engine.group.GroupStore(root),
    )
    return EngineApiImpl(
        rootDir = root,
        uriReader = uriReader,
        compare = reader,
        precautionProvider = { precautionRef },
        materialStore = materials,
        pipeline = Pipeline(viewBuilder, materials::bySession, root, grouper = grouper),
        modelConfigured = { currentModelConfig() != null },
        chatClientProvider = { currentModelConfig()?.let { HttpModelClient(it) } },
        chatPrompts = prompts,
        chatFetcher = HttpPageFetcher(allowlist),
        modelNameProvider = { currentModelConfig()?.model },
        chatAllowRawImages = TEST_PERIOD_UNMASKED,
        chatMaskingEnabled = !TEST_PERIOD_UNMASKED,
        runtimePipeline = {
            currentModelConfig()?.let { config ->
                val client = HttpModelClient(config)
                // 测试期口径（2026-12-08）：先不做出站遮盖，保证功能跑通；规则与单测都保留，
                // 产品后期要收紧时把这一行改回 true 即可（或接 BuildConfig 开关）。
                val masker = OutboundMasker(root, materials, enabled = !TEST_PERIOD_UNMASKED)
                val analyzer = Analyzer(client, prompts, schemas)
                val analysis = AnalysisService(root, viewBuilder, analyzer, masker)
                // P84：同一会话的材料一次送模型；落盘仍是一份材料一份 points。
                // 测试期不开遮盖，原图可发；正式期 masker 打开后 allowRawImages=false，A11Y/图片只送文本。
                val sessionExtraction = SessionExtractionService(
                    root, analyzer, masker,
                    allowRawImages = TEST_PERIOD_UNMASKED,
                )
                val groupStore = com.emptor.engine.group.GroupStore(root)
                val verify = VerifyService(
                    materialsDir = root, viewBuilder = viewBuilder, analysis = analysis,
                    client = client, prompts = prompts,
                    verifier = Verifier(allowlist = allowlist, bannedWords = banned),
                    fetcher = HttpPageFetcher(allowlist), masker = masker,
                    // ④ 也要知道「这单在比几个商品」：不给的话模型只看见几份材料，
                    // 跨商品的两处报价会被当成同一个商品的矛盾（「手机」会话的真实误报）。
                    tableOf = { id ->
                        runCatching {
                            com.emptor.engine.group.CrossGroupTable(
                                materials, groupStore, analysis::loadPoints,
                            ).build(id, valueOnly = true)
                        }.getOrNull()
                    },
                    titleOf = { id -> sessions.get(id)?.title },
                    // L 类：给线索判组边界——同一组内的引文对不上才算「可疑」，
                    // 跨组的对不上多半是模型把两个商品混着说了，只作背景。
                    groupOf = { id -> materials.material(id)?.productKey },
                )
                val compare = CompareService(
                    root, client, prompts, ConfirmRules(banned),
                    // 确认点带上组号：A 的商品详情页按它分组展示；跨组锚点的点在 D 侧就被拒。
                    groupOf = { id -> materials.material(id)?.productKey },
                    // E-03：整组都没写的维度由规则补一条确认点，需要会话的分组表。
                    tableOf = { id ->
                        runCatching {
                            com.emptor.engine.group.CrossGroupTable(
                                materials, groupStore, analysis::loadPoints,
                            ).build(id)
                        }.getOrNull()
                    },
                )
                // ⑤.5 提示层：会话级关注维度 + 商品级逐项展开；调模型/抓正文失败只在 Pipeline 里记 failures。
                val precaution = com.emptor.engine.precaution.PrecautionService(
                    rootDir = root,
                    client = client,
                    prompts = prompts,
                    materials = materials,
                    groups = groupStore,
                    fetcher = HttpPageFetcher(allowlist),
                    banned = banned,
                )
                precautionRef = precaution
                // ⑥ 归组：模型看过 ②③ 的每一页之后，按商品名/型号把页归到一组。
                // 它挂了（超时、吐坏 JSON）由 Pipeline 退回 grouper 的纯规则。
                val grouping = com.emptor.engine.group.AiGrouper(
                    materials = materials,
                    groups = groupStore,
                    client = client,
                    prompts = prompts,
                    linesOf = { material ->
                        runCatching {
                            masker.prepare(viewBuilder.build(material), material).items.map { it.text }
                        }.getOrDefault(emptyList())
                    },
                    outboundCheck = masker::assertClean,
                    // 判组要看「这页确认到了什么」：只有标题时，「包装清单」这类页认不出属于哪台机器。
                    loadPoints = analysis::loadPoints,
                    sessionTitle = { id -> sessions.get(id)?.title },
                )
                Pipeline(
                    viewBuilder, materials::bySession, root, analysis, verify, compare,
                    precaution = precaution,
                    grouper = grouping, fallbackGrouper = grouper, grouperIsModel = true,
                    sessionExtraction = sessionExtraction,
                )
            }
        },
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
