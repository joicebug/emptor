package com.emptor.app.ui.products

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.emptor.app.ui.DataState
import com.emptor.app.ui.UiStatus
import com.emptor.app.ui.userFacingMessage
import com.emptor.engine.api.Anchor
import com.emptor.engine.api.EngineResult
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
internal data class ParameterCheck(
    val dimensionId: String? = null, val name: String? = null, val status: String,
    val actualValue: String? = null, val issue: String? = null, val anchor: Anchor? = null,
    val requirement: ParameterRequirement? = null, val why: String? = null,
    val source: ParameterSource? = null,
)
internal data class ProductParameterChecks(
    val groupKey: String, val checks: List<ParameterCheck>, val extras: List<ParameterCheck> = emptyList(),
)
internal data class PrecautionReport(
    val sessionId: String, val useCase: PurchaseUseCase?,
    val dimensions: List<ParameterDimension>, val groups: List<ProductParameterChecks>,
)

/** Narrow A-side presentation port. The concrete EngineApi adapter belongs here once D publishes its signatures.
 * Never read D's report files, call a model, or use demo data as a production fallback. */
internal interface PrecautionGateway {
    val available: Boolean
    suspend fun list(sessionId: String, groupKey: String?): EngineResult<PrecautionReport?>
    suspend fun setUseCase(sessionId: String, input: PurchaseUseCase): EngineResult<PrecautionReport>
}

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
        mutableState.value = PrecautionState(target, true, DataState(UiStatus.LOADING, previous))
        request = scope.launch {
            val result = withContext(dispatcher) { gateway.list(sessionId, groupKey) }
            if (activeSessionId() == sessionId && mutableState.value.scope == target) {
                mutableState.value = PrecautionState(target, true, reportState(result, sessionId, previous))
            }
        }
    }

    fun save(sessionId: String, input: PurchaseUseCase) {
        val target = PrecautionScope(sessionId, null)
        val current = mutableState.value
        if (!gateway.available || activeSessionId() != sessionId || current.scope != target || current.saving) return
        if (!validUseCase(input)) return
        request?.cancel()
        mutableState.value = current.copy(data = DataState(UiStatus.LOADING, current.data.value), saving = true)
        request = scope.launch {
            val result = withContext(dispatcher) { gateway.setUseCase(sessionId, input) }
            val visible = mutableState.value.scope
            if (activeSessionId() == sessionId && visible?.sessionId == sessionId) {
                mutableState.value = PrecautionState(visible, true, reportState(result, sessionId, current.data.value))
                if (visible.groupKey != null) refresh(sessionId, visible.groupKey)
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
                else -> DataState(UiStatus.READY, report)
            }
        }
    }

internal fun parseUseCase(raw: String, tags: String): PurchaseUseCase =
    PurchaseUseCase(raw.trim(), tags.split(',', '，', '、', '\n').map { it.trim() }.filter { it.isNotEmpty() }.distinct())
internal fun validUseCase(input: PurchaseUseCase): Boolean =
    input.raw.length <= 500 && input.tags.size <= 5 && input.tags.all { it.isNotBlank() && it.length <= 20 }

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
