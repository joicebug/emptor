package com.emptor.app.ui.decision

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.emptor.app.data.PointAction
import com.emptor.app.domain.ActiveSession
import com.emptor.app.domain.FeatureEvent
import com.emptor.app.domain.FeatureEvents
import com.emptor.app.ui.DataState
import com.emptor.app.ui.UiStatus
import com.emptor.app.ui.userFacingMessage
import com.emptor.engine.api.Anchor
import com.emptor.engine.api.AnchorImage
import com.emptor.engine.api.ConfirmPoint
import com.emptor.engine.api.EngineApi
import com.emptor.engine.api.EngineResult
import com.emptor.engine.api.SessionSummary
import com.emptor.engine.api.SummaryState
import com.emptor.engine.api.AnalysisStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The decision feature alone owns summary, confirmation points, actions and evidence. */
data class DecisionUiState(
    val selectedSection: DecisionSection = DecisionSection.OVERVIEW,
    val summary: DataState<SessionSummary> = DataState(UiStatus.EMPTY),
    val analysis: DataState<AnalysisStatus> = DataState(UiStatus.EMPTY),
    val points: DataState<List<ConfirmPoint>> = DataState(UiStatus.EMPTY),
    val pointId: String? = null,
    val detail: DataState<ConfirmPoint> = DataState(UiStatus.EMPTY),
    val anchor: Anchor? = null,
    val anchorVerified: Boolean = true,
    val leads: DataState<List<com.emptor.engine.api.UnverifiedLead>> = DataState(UiStatus.EMPTY),
    val leadSessionId: String? = null,
    val image: DataState<AnchorImage> = DataState(UiStatus.EMPTY),
    val anchorText: DataState<String> = DataState(UiStatus.EMPTY),
    val actionNotice: String? = null,
    val actionSubmitting: Boolean = false,
    val actionError: Boolean = false,
)

class DecisionViewModel(
    private val engine: EngineApi,
    private val activeSession: ActiveSession,
    events: FeatureEvents,
) : ViewModel() {
    private val mutableUi = MutableStateFlow(DecisionUiState())
    val ui = mutableUi.asStateFlow()

    private var summaryJob: Job? = null
    private var detailJob: Job? = null
    private var anchorJob: Job? = null

    init {
        viewModelScope.launch {
            activeSession.id.collectLatest { sessionId ->
                summaryJob?.cancel()
                detailJob?.cancel()
                anchorJob?.cancel()
                mutableUi.value = DecisionUiState(selectedSection = mutableUi.value.selectedSection)
                if (!sessionId.isNullOrBlank()) refreshSummary()
            }
        }
        viewModelScope.launch {
            events.events.collect { event ->
                if (event is FeatureEvent.MaterialsProcessed &&
                    event.sessionId == activeSession.id.value) {
                    refreshSummary()
                }
            }
        }
    }

    fun selectSection(section: DecisionSection) {
        mutableUi.value = mutableUi.value.copy(selectedSection = section)
    }

    fun refreshSummary() {
        val sessionId = activeSession.id.value ?: return
        summaryJob?.cancel()
        mutableUi.value = mutableUi.value.copy(summary = DataState(UiStatus.LOADING, mutableUi.value.summary.value), points = DataState(UiStatus.LOADING, mutableUi.value.points.value), analysis = DataState(UiStatus.LOADING, mutableUi.value.analysis.value), leads = DataState(UiStatus.LOADING), leadSessionId = sessionId)
        summaryJob = viewModelScope.launch {
            when (val result = withContext(Dispatchers.IO) { engine.getAnalysisStatus(sessionId) }) {
                is EngineResult.Ok -> if (activeSession.id.value == sessionId)
                    mutableUi.value = mutableUi.value.copy(analysis = DataState(UiStatus.READY, result.data))
                is EngineResult.Err -> if (activeSession.id.value == sessionId)
                    mutableUi.value = mutableUi.value.copy(analysis = DataState(UiStatus.ERROR, message = result.userFacingMessage()))
            }
            when (val result = withContext(Dispatchers.IO) { engine.getSessionSummary(sessionId) }) {
                is EngineResult.Ok -> if (activeSession.id.value == sessionId) {
                    val summary = result.data
                    mutableUi.value = mutableUi.value.copy(summary = DataState(
                        if (summary.state == SummaryState.EMPTY) UiStatus.EMPTY else UiStatus.READY,
                        summary,
                    ))
                }
                is EngineResult.Err -> if (activeSession.id.value == sessionId) {
                    mutableUi.value = mutableUi.value.copy(
                        summary = DataState(UiStatus.ERROR, message = result.userFacingMessage()),
                    )
                }
            }
            when (val result = withContext(Dispatchers.IO) { engine.listUnverifiedLeads(sessionId) }) {
                is EngineResult.Ok -> if (activeSession.id.value == sessionId) {
                    mutableUi.value = mutableUi.value.copy(leads = DataState(
                        if (result.data.isEmpty()) UiStatus.EMPTY else UiStatus.READY, result.data))
                }
                is EngineResult.Err -> if (activeSession.id.value == sessionId) {
                    mutableUi.value = mutableUi.value.copy(leads = DataState(UiStatus.ERROR, message = result.userFacingMessage()))
                }
            }
            when (val result = withContext(Dispatchers.IO) { engine.listPoints(sessionId) }) {
                is EngineResult.Ok -> if (activeSession.id.value == sessionId) {
                    mutableUi.value = mutableUi.value.copy(points = DataState(
                        if (result.data.isEmpty()) UiStatus.EMPTY else UiStatus.READY, result.data,
                    ))
                }
                is EngineResult.Err -> if (activeSession.id.value == sessionId) {
                    mutableUi.value = mutableUi.value.copy(points = DataState(UiStatus.ERROR, message = result.userFacingMessage()))
                }
            }
        }
    }

    suspend fun refreshForPull(pointId: String? = null, evidence: Boolean = false) {
        when {
            evidence -> {
                mutableUi.value.anchor?.let { loadAnchor(it, mutableUi.value.anchorVerified); anchorJob?.join() }
            }
            pointId != null -> {
                if (!mutableUi.value.actionSubmitting) { loadPoint(pointId); detailJob?.join() }
            }
            else -> { refreshSummary(); summaryJob?.join() }
        }
    }

    fun loadPoint(pointId: String) {
        if (pointId.isBlank()) return
        val sessionId = activeSession.id.value ?: return
        detailJob?.cancel()
        anchorJob?.cancel()
        mutableUi.value = mutableUi.value.copy(
            pointId = pointId, detail = DataState(),
            anchor = null, image = DataState(UiStatus.EMPTY), anchorText = DataState(UiStatus.EMPTY), actionNotice = null,
            actionSubmitting = false, actionError = false,
        )
        detailJob = viewModelScope.launch {
            when (val result = withContext(Dispatchers.IO) { engine.getPointDetail(sessionId, pointId) }) {
                is EngineResult.Ok -> if (activeSession.id.value == sessionId && mutableUi.value.pointId == pointId) {
                    mutableUi.value = mutableUi.value.copy(detail = DataState(UiStatus.READY, result.data))
                }
                is EngineResult.Err -> if (activeSession.id.value == sessionId && mutableUi.value.pointId == pointId) {
                    mutableUi.value = mutableUi.value.copy(
                        detail = DataState(UiStatus.ERROR, message = result.userFacingMessage()),
                    )
                }
            }
        }
    }

    fun loadAnchor(anchor: Anchor, verified: Boolean = true) {
        anchorJob?.cancel()
        val safeAnchor = if (verified) anchor else anchor.copy(box = null)
        mutableUi.value = mutableUi.value.copy(anchor = safeAnchor, anchorVerified = verified, image = DataState(), anchorText = DataState())
        loadAnchorData(safeAnchor)
    }

    private fun loadAnchorData(anchor: Anchor) {
        anchorJob = viewModelScope.launch {
            when (val result = withContext(Dispatchers.IO) {
                engine.getAnchorImage(anchor.materialId, anchor.box)
            }) {
                is EngineResult.Ok -> if (mutableUi.value.anchor == anchor) {
                    mutableUi.value = mutableUi.value.copy(image = DataState(UiStatus.READY, result.data))
                }
                is EngineResult.Err -> if (mutableUi.value.anchor == anchor) {
                    mutableUi.value = mutableUi.value.copy(
                        // TEXT has no image; A11Y_TREE may have a screenshot even with box=null.
                        image = if (result.code == "E_NO_IMAGE") DataState(UiStatus.EMPTY)
                        else DataState(UiStatus.ERROR, message = result.userFacingMessage()),
                    )
                }
            }
            val text = withContext(Dispatchers.IO) { engine.getMaterialText(anchor.materialId) }
            if (mutableUi.value.anchor == anchor) {
                mutableUi.value = mutableUi.value.copy(anchorText = when (text) {
                    is EngineResult.Ok -> DataState(UiStatus.READY, text.data)
                    is EngineResult.Err -> if (text.code == "E_NO_TEXT") DataState(UiStatus.EMPTY)
                    else DataState(UiStatus.ERROR, message = text.userFacingMessage())
                })
            }
        }
    }

    fun recordAction(pointId: String, action: PointAction) {
        val current = mutableUi.value
        if (current.pointId != pointId ||
            current.detail.value?.status != "PENDING" || current.actionSubmitting
        ) return
        val sessionId = activeSession.id.value ?: return
        if (current.detail.value.sessionId != sessionId || current.detail.value.groupKey == "UNGROUPED" || current.analysis.value?.ended == true) return
        mutableUi.value = current.copy(
            actionSubmitting = true, actionNotice = null, actionError = false,
        )
        viewModelScope.launch {
            when (val result = withContext(Dispatchers.IO) { engine.recordAction(sessionId, pointId, action.name) }) {
                is EngineResult.Ok -> {
                    if (activeSession.id.value != sessionId) return@launch
                    if (mutableUi.value.pointId == pointId) {
                        mutableUi.value = mutableUi.value.copy(
                            detail = DataState(UiStatus.READY, result.data),
                            actionNotice = if (result.data.status == action.name)
                                "已记录处理方式" else "请求已返回，请核对最新状态",
                            actionSubmitting = false,
                            actionError = false,
                        )
                    }
                    refreshSummary()
                }
                is EngineResult.Err -> if (activeSession.id.value == sessionId && mutableUi.value.pointId == pointId) {
                    mutableUi.value = mutableUi.value.copy(
                        actionNotice = result.userFacingMessage(),
                        actionSubmitting = false,
                        actionError = true,
                    )
                }
            }
        }
    }

    companion object {
        fun factory(
            engine: EngineApi, activeSession: ActiveSession, events: FeatureEvents,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                require(modelClass.isAssignableFrom(DecisionViewModel::class.java))
                return DecisionViewModel(engine, activeSession, events) as T
            }
        }
    }
}
