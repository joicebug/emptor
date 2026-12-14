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

internal fun sourceLabel(source: ParameterSource): String = when (source.kind) {
    "SEARCHED" -> when (source.tier) {
        "OFFICIAL" -> "有据 · 官方资料"
        "THIRD_PARTY" -> "有据 · 第三方资料"
        else -> "有据"
    }
    "UNVERIFIED" -> "未核验"
    "COMMON" -> "模型常识"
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
