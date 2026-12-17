package com.emptor.app.ui.products

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.emptor.app.ui.DataState
import com.emptor.app.ui.UiStatus
import com.emptor.app.ui.userFacingMessage
import com.emptor.engine.api.Anchor
import com.emptor.engine.api.EngineResult
import com.emptor.engine.api.EngineApi
import com.emptor.engine.api.Precaution
import com.emptor.engine.api.PrecautionSource
import com.emptor.engine.api.PrecautionRequirement
import java.time.Instant
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.URI
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/** Display inputs only: D owns source verification, parameter coverage and verdicts. */
internal data class PurchaseUseCase(val raw: String, val tags: List<String>)
internal data class ParameterSource(
    val kind: String, val tier: String? = null, val url: String? = null,
    val title: String? = null, val quote: String? = null, val fetchedAt: String? = null,
)
internal data class ParameterDimension(
    val id: String, val name: String, val why: String, val ask: String? = null,
    val source: ParameterSource,
)
internal data class ParameterRequirement(
    val metric: String, val requiredValue: String, val actualValue: String?,
    val verdict: String, val note: String? = null,
)
/** 按商品名+型号搜到的外部标称；只展示、不覆盖材料值，也不参与待确认计数。 */
internal data class ParameterExternal(
    val value: String,
    val source: ParameterSource,
    /** EXACT=同型号；SERIES=同系列但未确认具体版本。 */
    val match: String = "UNKNOWN",
    val matchedTitle: String? = null,
    val note: String? = null,
)
internal data class ParameterCheck(
    val dimensionId: String? = null, val name: String? = null, val status: String,
    val actualValue: String? = null, val issue: String? = null, val anchor: Anchor? = null,
    val requirement: ParameterRequirement? = null, val external: ParameterExternal? = null,
    val why: String? = null, val source: ParameterSource? = null,
)
internal data class ProductParameterChecks(
    val groupKey: String, val checks: List<ParameterCheck>, val extras: List<ParameterCheck> = emptyList(),
)
internal data class PrecautionReport(
    val sessionId: String, val useCase: PurchaseUseCase?,
    val dimensions: List<ParameterDimension>, val groups: List<ProductParameterChecks>,
)

/** Narrow A-side projection of the 2.0 EngineApi. Never read D's files or calculate verdicts. */
internal interface PrecautionGateway {
    val available: Boolean
    suspend fun list(sessionId: String, groupKey: String?): EngineResult<PrecautionReport?>
    suspend fun setUseCase(sessionId: String, input: PurchaseUseCase): EngineResult<PurchaseUseCase>
}

internal class EnginePrecautionGateway(private val engine: EngineApi) : PrecautionGateway {
    override val available = true
    override suspend fun list(sessionId: String, groupKey: String?): EngineResult<PrecautionReport?> =
        when (val result = engine.listPrecautions(sessionId, groupKey)) {
            is EngineResult.Err -> result
            is EngineResult.Ok -> EngineResult.Ok(result.data.toPresentation())
        }

    override suspend fun setUseCase(sessionId: String, input: PurchaseUseCase): EngineResult<PurchaseUseCase> =
        when (val result = engine.setUseCase(sessionId, input.raw, input.tags)) {
            is EngineResult.Err -> result
            is EngineResult.Ok -> EngineResult.Ok(PurchaseUseCase(result.data.raw, result.data.tags))
        }
}

internal fun Precaution.toPresentation() = PrecautionReport(
    sessionId, useCase?.let { PurchaseUseCase(it.raw, it.tags) },
    sessionDimensions.map { ParameterDimension(it.dimId, it.name, it.why, it.ask, it.source.toPresentation()) },
    groups.map { group ->
        ProductParameterChecks(group.groupKey, group.checks.map {
            ParameterCheck(dimensionId = it.dimId, status = it.status, actualValue = it.actualValue,
                issue = it.issue, anchor = toMaterialAnchor(it.materialId, it.box, it.quote),
                requirement = it.requirement?.toPresentation(), external = it.external?.toPresentation())
        }, group.extraChecks.map {
            ParameterCheck(name = it.name, status = it.status, actualValue = it.actualValue,
                issue = it.issue, anchor = toMaterialAnchor(it.materialId, it.box, it.quote),
                requirement = it.requirement?.toPresentation(), why = it.why, source = it.source?.toPresentation())
        })
    },
)
private fun PrecautionSource.toPresentation() = ParameterSource(kind, tier, url, title, quote,
    fetchedAt?.let { Instant.ofEpochMilli(it).toString() })
private fun PrecautionRequirement.toPresentation() = ParameterRequirement(metric, requiredValue, actualValue, verdict, note)
private fun com.emptor.engine.api.PrecautionExternal.toPresentation() =
    ParameterExternal(value, source.toPresentation(), match, matchedTitle, note)
private fun toMaterialAnchor(id: String?, box: List<Double>?, quote: String?): Anchor? =
    if (id.isNullOrBlank() || quote.isNullOrBlank()) null else Anchor(id, box, quote)

internal object UnavailablePrecautionGateway : PrecautionGateway {
    override val available = false
    override suspend fun list(sessionId: String, groupKey: String?) = EngineResult.Err("E_NOT_CONNECTED", "")
    override suspend fun setUseCase(sessionId: String, input: PurchaseUseCase) = EngineResult.Err("E_NOT_CONNECTED", "")
}

internal data class PrecautionScope(val sessionId: String, val groupKey: String?)
internal data class PrecautionState(
    val scope: PrecautionScope? = null,
    val available: Boolean = false,
    val data: DataState<PrecautionReport> = DataState(UiStatus.EMPTY),
    val saving: Boolean = false,
    val savedUseCase: PurchaseUseCase? = null,
    val saveError: String? = null,
) {
    fun scoped(sessionId: String, groupKey: String? = null): PrecautionState =
        if (scope == PrecautionScope(sessionId, groupKey)) this
        else PrecautionState(PrecautionScope(sessionId, groupKey), available)
}

internal class PrecautionViewModel(
    activeSessionId: () -> String?,
    gateway: PrecautionGateway = UnavailablePrecautionGateway,
) : ViewModel() {
    val controller = PrecautionController(viewModelScope, activeSessionId, gateway)
}

/** One request owner at a time; stale responses cannot populate another transaction or product. */
internal class PrecautionController(
    private val scope: CoroutineScope,
    private val activeSessionId: () -> String?,
    private val gateway: PrecautionGateway = UnavailablePrecautionGateway,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val mutableState = MutableStateFlow(PrecautionState(available = gateway.available))
    val state = mutableState.asStateFlow()
    private var request: Job? = null
    private val savedInputs = mutableMapOf<String, PurchaseUseCase>()

    fun refresh(sessionId: String, groupKey: String? = null) {
        if (activeSessionId() != sessionId) return
        val target = PrecautionScope(sessionId, groupKey)
        // A pending explicit save must finish before a read for another page in this transaction.
        val current = mutableState.value
        if (current.saving && current.scope?.sessionId == sessionId) {
            mutableState.value = current.copy(scope = target)
            return
        }
        request?.cancel()
        if (!gateway.available) {
            mutableState.value = PrecautionState(target)
            return
        }
        val previous = current.data.value.takeIf { current.scope == target }
        mutableState.value = PrecautionState(target, true, DataState(UiStatus.LOADING, previous), savedUseCase = savedInputs[sessionId])
        request = scope.launch {
            val result = withContext(dispatcher) { gateway.list(sessionId, groupKey) }
            if (activeSessionId() == sessionId && mutableState.value.scope == target) {
                val data = reportState(result, sessionId, previous)
                if (data.status == UiStatus.READY && data.value?.useCase == savedInputs[sessionId]) savedInputs.remove(sessionId)
                mutableState.value = PrecautionState(target, true, data, savedUseCase = savedInputs[sessionId])
            }
        }
    }

    fun save(sessionId: String, input: PurchaseUseCase) {
        val target = PrecautionScope(sessionId, null)
        val current = mutableState.value
        if (!gateway.available || activeSessionId() != sessionId || current.scope != target || current.saving) return
        if (!validUseCase(input)) return
        request?.cancel()
        mutableState.value = current.copy(saving = true, saveError = null)
        request = scope.launch {
            val result = withContext(dispatcher) { gateway.setUseCase(sessionId, input) }
            val visible = mutableState.value.scope
            if (activeSessionId() == sessionId && visible?.sessionId == sessionId) {
                when (result) {
                    is EngineResult.Ok -> {
                        savedInputs[sessionId] = result.data
                        mutableState.value = current.copy(scope = visible, saving = false, savedUseCase = result.data, saveError = null)
                        refresh(sessionId, visible.groupKey)
                    }
                    is EngineResult.Err -> {
                        mutableState.value = current.copy(scope = visible, saving = false, saveError = result.userFacingMessage())
                        if (visible.groupKey != null) refresh(sessionId, visible.groupKey)
                    }
                }
            }
        }
    }
}

internal fun reportState(
    result: EngineResult<PrecautionReport?>, sessionId: String, previous: PrecautionReport? = null,
): DataState<PrecautionReport> =
    when (result) {
        is EngineResult.Err -> DataState(UiStatus.ERROR, previous, result.userFacingMessage())
        is EngineResult.Ok -> {
            val report = result.data
            when {
                report == null -> DataState(UiStatus.EMPTY)
                report.sessionId != sessionId -> DataState(UiStatus.ERROR, message = "返回的交易不匹配，请重新读取。")
                report.dimensions.isEmpty() && report.groups.isEmpty() -> DataState(UiStatus.EMPTY)
                else -> DataState(UiStatus.READY, report)
            }
        }
    }

internal fun parseUseCase(raw: String, tags: String): PurchaseUseCase =
    PurchaseUseCase(raw.trim(), tags.split(',', '，', '、', '\n').map { it.trim() }.filter { it.isNotEmpty() }.distinct())
internal fun validUseCase(input: PurchaseUseCase): Boolean =
    input.raw.isNotBlank() && input.raw.length <= 100 && input.tags.size <= 5 && input.tags.all { it.isNotBlank() && it.length <= 20 }

internal fun sourceBadge(source: ParameterSource): String = when (source.kind) {
    "SEARCHED" -> if (verificationOf(source) == SOURCE_INVALID) "出处网址打不开" else when (source.tier) {
        "OFFICIAL" -> "已核验 · 官方资料"
        "THIRD_PARTY" -> "已核验 · 第三方资料"
        else -> "已核验"
    }
    "UNVERIFIED" -> if (verificationOf(source) == SOURCE_INVALID) "出处网址打不开" else "未核验"
    "COMMON" -> "模型常识 · 无外部出处"
    else -> "来源不明"
}
internal fun sourceLink(source: ParameterSource): String? = source.url?.takeIf { value ->
    source.kind in setOf("SEARCHED", "UNVERIFIED") && runCatching {
        val uri = URI(value)
        uri.scheme?.lowercase() in setOf("https", "http") && !uri.host.isNullOrBlank()
    }.getOrDefault(false)
}
internal fun parameterStatus(status: String): String = when (status) {
    "PRESENT" -> "材料已写"
    "ABSENT" -> "材料没写"
    "UNVERIFIABLE" -> "材料未见可核实的说明"
    else -> "暂无法读取"
}
internal fun requirementLabel(verdict: String): String = when (verdict) {
    "MEETS" -> "达到参考要求"
    "BELOW" -> "低于参考要求，可能不足以满足该用途"
    "UNKNOWN" -> "材料没写，去问卖家"
    else -> "用途门槛暂无法读取"
}
internal fun parameterAnchor(check: ParameterCheck, materialIds: Set<String>): Anchor? =
    check.anchor?.takeIf {
        check.status == "PRESENT" && it.materialId in materialIds && it.quote.isNotBlank()
    }

// —— 联网补充信息的出处归并：同一网址只出现一次，核验口径在此收口。——

/** D 只给 kind；A 端按「有没有可用网址」落成展示用三态，不联网复核内容。 */
internal const val SOURCE_VERIFIED = "VERIFIED"
internal const val SOURCE_UNVERIFIED = "UNVERIFIED"
internal const val SOURCE_INVALID = "INVALID"
internal const val SOURCE_NONE = "NONE"

internal fun verificationOf(source: ParameterSource): String = when (source.kind) {
    "SEARCHED" -> if (sourceLink(source) != null) SOURCE_VERIFIED else SOURCE_INVALID
    "UNVERIFIED" -> if (sourceLink(source) != null) SOURCE_UNVERIFIED else SOURCE_INVALID
    else -> SOURCE_NONE
}

internal fun hasExternalSource(source: ParameterSource?): Boolean =
    source != null && verificationOf(source) != SOURCE_NONE

/** 归一化只服务去重归并（scheme＋host 小写、去 fragment 与末尾斜杠）；展示一律用原样网址。 */
internal fun normalizeSourceUrl(url: String?): String? {
    val trimmed = url?.trim()?.takeIf { it.isNotBlank() } ?: return null
    val uri = runCatching { URI(trimmed.substringBefore('#')) }.getOrNull() ?: return null
    val scheme = uri.scheme?.lowercase()?.takeIf { it == "https" || it == "http" } ?: return null
    val host = uri.host?.lowercase()?.takeIf { it.isNotBlank() } ?: return null
    val path = uri.rawPath.orEmpty().removeSuffix("/")
    return "$scheme://$host$path${uri.rawQuery?.let { "?$it" }.orEmpty()}"
}

internal fun sourceHost(url: String?): String? =
    normalizeSourceUrl(url)?.substringAfter("://")?.substringBefore("/")

/** 来源支撑的单个参数：核验状态按参数自己算，不被来源卡的整体状态洗掉。 */
internal data class ParamRef(val name: String, val verification: String)

/** 归并后的单个外部出处：覆盖的参数合并成一条，网址保留 D 给的原样字符串。 */
internal data class ExternalSource(
    val key: String,
    val verification: String,
    val tier: String,
    val url: String?,
    val title: String?,
    val quotes: List<String>,
    val fetchedAt: String?,
    val params: List<ParamRef>,
)

private fun verificationRank(verification: String): Int = when (verification) {
    SOURCE_VERIFIED -> 0
    SOURCE_UNVERIFIED -> 1
    else -> 2
}

/** 同一参数在同一条来源下既可能是会话级参考又可能是外部标称，取更弱的那个，绝不向上取整。 */
private fun weakerVerification(first: String, second: String): String =
    if (verificationRank(first) >= verificationRank(second)) first else second

private fun mergeParamRefs(first: List<ParamRef>, second: List<ParamRef>): List<ParamRef> {
    val merged = LinkedHashMap<String, ParamRef>()
    (first + second).filter { it.name.isNotBlank() }.forEach { ref ->
        val previous = merged[ref.name]
        merged[ref.name] = if (previous == null) ref
        else ref.copy(verification = weakerVerification(previous.verification, ref.verification))
    }
    return merged.values.toList()
}

/** 来源卡里的参数徽章：只要该条引用没核过，就写出来，不靠来源卡的整体状态兜底。 */
internal fun paramRefLabel(ref: ParamRef): String = when (ref.verification) {
    SOURCE_UNVERIFIED -> "${ref.name} · 该条未核验"
    SOURCE_INVALID -> "${ref.name} · 该条网址打不开"
    else -> ref.name
}

/** 入参是（参数名，来源）；模型常识与来源不明不进外部列表，由调用方单独计数。 */
internal fun externalSources(items: List<Pair<String, ParameterSource?>>): List<ExternalSource> {
    val merged = LinkedHashMap<String, ExternalSource>()
    var unusableIndex = 0
    items.forEach { (param, source) ->
        if (!hasExternalSource(source)) return@forEach
        val checked = requireNotNull(source)
        val verification = verificationOf(checked)
        val entry = ExternalSource(
            key = normalizeSourceUrl(checked.url) ?: "unusable:${unusableIndex++}",
            verification = verification,
            tier = checked.tier.orEmpty(),
            url = checked.url?.trim()?.takeIf { it.isNotBlank() },
            title = checked.title?.trim()?.takeIf { it.isNotBlank() },
            quotes = listOfNotNull(checked.quote?.trim()?.takeIf { it.isNotBlank() }),
            fetchedAt = checked.fetchedAt?.trim()?.takeIf { it.isNotBlank() },
            params = listOf(ParamRef(param, verification)).filter { it.name.isNotBlank() },
        )
        val previous = merged[entry.key]
        merged[entry.key] = if (previous == null) entry else mergeSources(previous, entry)
    }
    return merged.values.sortedBy { verificationRank(it.verification) }
}

private fun mergeSources(first: ExternalSource, second: ExternalSource): ExternalSource = ExternalSource(
    key = first.key,
    verification = if (verificationRank(second.verification) < verificationRank(first.verification))
        second.verification else first.verification,
    tier = if (second.tier == "OFFICIAL" && first.tier != "OFFICIAL") second.tier else first.tier.ifBlank { second.tier },
    url = first.url ?: second.url,
    title = first.title ?: second.title,
    quotes = (first.quotes + second.quotes).filter { it.isNotBlank() }.distinct(),
    fetchedAt = first.fetchedAt ?: second.fetchedAt,
    params = mergeParamRefs(first.params, second.params),
)

/** 商品级来源清单：维度来源、外部标称来源与特有项来源一起按网址归并去重。 */
internal fun productSources(report: PrecautionReport, group: ProductParameterChecks): List<ExternalSource> {
    val dimensions = report.dimensions.associateBy { it.id }
    return externalSources(
        group.checks.flatMap { check ->
            val name = dimensions[check.dimensionId]?.name ?: "参数名称暂不可用"
            listOf(name to dimensions[check.dimensionId]?.source, name to check.external?.source)
        } + group.extras.map { (it.name ?: "参数名称暂不可用") to it.source }
    )
}

internal fun externalSourceBadge(source: ExternalSource): String = when {
    source.verification == SOURCE_INVALID -> "出处网址打不开"
    source.verification == SOURCE_UNVERIFIED -> "未核验"
    source.tier == "OFFICIAL" -> "已核验 · 官方资料"
    source.tier == "THIRD_PARTY" -> "已核验 · 第三方资料"
    else -> "已核验"
}

internal fun sourceSummary(sources: List<ExternalSource>, commonCount: Int): String {
    val verified = sources.count { it.verification == SOURCE_VERIFIED }
    val parts = mutableListOf("来源 ${sources.size} 个", "已核验 $verified", "未核验 ${sources.size - verified}")
    if (commonCount > 0) parts += "无外部出处 $commonCount 项"
    return parts.joinToString(" · ")
}

/** 商品级摘要：只说已知的偏差，不为整笔交易下结论。 */
internal fun productVerdictSummary(checks: List<ParameterCheck>): String {
    val parts = mutableListOf<String>()
    val below = checks.count { it.requirement?.verdict == "BELOW" }
    val unknown = checks.count { it.requirement?.verdict == "UNKNOWN" }
    val unverifiable = checks.count { it.status == "UNVERIFIABLE" }
    if (below > 0) parts += "$below 项低于参考要求"
    if (unknown > 0) parts += "$unknown 项材料没写、需问卖家"
    if (unverifiable > 0) parts += "$unverifiable 项材料未见可核实的说明"
    val externals = checks.mapNotNull { it.external }
    if (externals.isNotEmpty()) {
        val unverified = externals.count { verificationOf(it.source) != SOURCE_VERIFIED }
        parts += if (unverified > 0) "外部标称 ${externals.size} 条 · 其中 $unverified 条未核验"
        else "外部标称 ${externals.size} 条"
    }
    return if (parts.isEmpty()) "没有低于参考要求的项，也不代表材料完整。" else parts.joinToString(" · ")
}

/** 商品身份匹配口径：D 判 EXACT/SERIES，A 只把它翻译成人话。 */
internal fun externalMatchLabel(match: String): String? = when (match) {
    "EXACT" -> "同型号"
    "SERIES" -> "同系列，未确认具体版本"
    else -> null
}

internal fun externalMatchShort(match: String): String? = when (match) {
    "EXACT" -> "同型号"
    "SERIES" -> "同系列待确认"
    else -> null
}

/** 抓取时间显示成本地时刻；解析不了就原样给回，不猜时间。 */
internal fun formatFetchedAt(value: String?): String? {
    val text = value?.trim()?.takeIf { it.isNotBlank() } ?: return null
    val pattern = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
    return runCatching { ZonedDateTime.parse(text).withZoneSameInstant(ZoneId.systemDefault()).format(pattern) }
        .recoverCatching { Instant.parse(text).atZone(ZoneId.systemDefault()).format(pattern) }
        .getOrNull() ?: text
}
