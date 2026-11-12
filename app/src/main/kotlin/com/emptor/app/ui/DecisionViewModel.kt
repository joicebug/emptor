package com.emptor.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.emptor.app.data.PointAction
import com.emptor.app.data.PointFeedbackStore
import com.emptor.app.ui.navigation.MainTab
import com.emptor.engine.api.Anchor
import com.emptor.engine.api.AnchorImage
import com.emptor.engine.api.ConfirmPoint
import com.emptor.engine.api.EngineApi
import com.emptor.engine.api.SessionSummary
import com.emptor.engine.api.SummaryState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** UI 只使用项目约定定义的四态，不创造第五个结果状态。 */
enum class UiStatus { LOADING, EMPTY, ERROR, READY }

data class DataState<out T>(
    val status: UiStatus = UiStatus.LOADING,
    val value: T? = null,
    val message: String? = null,
)

data class DecisionUiState(
    val tab: MainTab = MainTab.DECISIONS,
    val sessionId: String? = null,
    val summary: DataState<SessionSummary> = DataState(status = UiStatus.EMPTY),
    val pointId: String? = null,
    val detail: DataState<ConfirmPoint> = DataState(),
    val anchor: Anchor? = null,
    val image: DataState<AnchorImage> = DataState(),
    val submission: DataState<String>? = null,
    /** S13：本会话内用户对确认点的处置（CONFIRMED / SKIPPED / REJECTED），仅界面回显用。 */
    val feedback: Map<String, PointAction> = emptyMap(),
)

class DecisionViewModel(
    private val engine: EngineApi,
    initialSessionId: String? = null,
    private val feedback: PointFeedbackStore? = null,
) : ViewModel() {
    private val state = MutableStateFlow(DecisionUiState(sessionId = initialSessionId))
    val ui = state.asStateFlow()
    private var summaryJob: Job? = null
    private var detailJob: Job? = null
    private var anchorJob: Job? = null
    private var submitJob: Job? = null

    init { initialSessionId?.takeIf(String::isNotBlank)?.let(::loadSession) }

    fun loadSession(sessionId: String) {
        require(sessionId.isNotBlank()) { "E_SESSION_MISSING" }
        summaryJob?.cancel()
        detailJob?.cancel()
        anchorJob?.cancel()
        submitJob?.cancel()
        state.value = state.value.copy(
            sessionId = sessionId,
            summary = DataState(),
            pointId = null,
            detail = DataState(),
            anchor = null,
            image = DataState(),
            submission = null,
        )
        summaryJob = viewModelScope.launch {
            try {
                val summary = withContext(Dispatchers.IO) { engine.getSessionSummary(sessionId) }
                if (state.value.sessionId == sessionId) {
                    state.value = state.value.copy(
                        summary = DataState(
                            status = when (summary.state) {
                                SummaryState.EMPTY -> UiStatus.EMPTY
                                SummaryState.READY -> UiStatus.READY
                            },
                            value = summary,
                        )
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (state.value.sessionId == sessionId) {
                    state.value = state.value.copy(
                        summary = DataState(UiStatus.ERROR, message = failure.message),
                    )
                }
            }
        }
    }

    fun selectTab(tab: MainTab) {
        val current = state.value
        // Re-tapping an already selected root tab should not cancel jobs or recompose a screen.
        // Re-tapping Decisions from a detail/anchor still returns to the root list.
        if (current.tab == tab && current.pointId == null && current.anchor == null) return
        detailJob?.cancel()
        anchorJob?.cancel()
        state.value = current.copy(
            tab = tab,
            pointId = null,
            anchor = null,
            detail = DataState(),
            image = DataState(),
        )
    }

    fun openPoint(pointId: String) {
        detailJob?.cancel()
        anchorJob?.cancel()
        state.value = state.value.copy(
            tab = MainTab.DECISIONS,
            pointId = pointId,
            anchor = null,
            detail = DataState(),
            image = DataState(),
        )
        detailJob = viewModelScope.launch {
            try {
                val point = withContext(Dispatchers.IO) { engine.getPointDetail(pointId) }
                if (state.value.pointId == pointId) {
                    state.value = state.value.copy(detail = DataState(UiStatus.READY, point))
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (state.value.pointId == pointId) {
                    state.value = state.value.copy(
                        detail = DataState(UiStatus.ERROR, message = failure.message),
                    )
                }
            }
        }
    }

    fun openAnchor(anchor: Anchor) {
        anchorJob?.cancel()
        state.value = state.value.copy(anchor = anchor, image = DataState())
        if (anchor.box == null) {
            state.value = state.value.copy(image = DataState(UiStatus.EMPTY))
            return
        }
        anchorJob = viewModelScope.launch {
            try {
                val image = withContext(Dispatchers.IO) {
                    engine.getAnchorImage(anchor.materialId, anchor.box)
                }
                if (state.value.anchor == anchor) {
                    state.value = state.value.copy(image = DataState(UiStatus.READY, image))
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (state.value.anchor == anchor) {
                    state.value = state.value.copy(
                        image = DataState(UiStatus.ERROR, message = failure.message),
                    )
                }
            }
        }
    }

    fun goBack() {
        if (state.value.anchor != null) {
            anchorJob?.cancel()
            state.value = state.value.copy(anchor = null, image = DataState())
        } else {
            detailJob?.cancel()
            state.value = state.value.copy(pointId = null, detail = DataState())
        }
    }

    /** 唯一材料写入口：严格走 EngineApi.submitMaterials，绝不本地推断。 */
    fun submitMaterials(uris: List<String>) {
        if (uris.isEmpty()) {
            state.value = state.value.copy(
                submission = DataState(UiStatus.ERROR, message = "没有选择材料"),
            )
            return
        }
        val sessionId = state.value.sessionId
        if (sessionId.isNullOrBlank()) {
            state.value = state.value.copy(
                submission = DataState(UiStatus.ERROR, message = "E_SESSION_MISSING：请先新建会话"),
            )
            return
        }
        submitJob?.cancel()
        state.value = state.value.copy(submission = DataState())
        submitJob = viewModelScope.launch {
            try {
                // Submit may perform disk/network work; never hold the Compose main thread.
                val jobId = withContext(Dispatchers.IO) {
                    engine.submitMaterials(sessionId, uris)
                }
                if (state.value.sessionId == sessionId) {
                    state.value = state.value.copy(submission = DataState(UiStatus.READY, jobId))
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (state.value.sessionId == sessionId) {
                    state.value = state.value.copy(
                        submission = DataState(UiStatus.ERROR, message = failure.message),
                    )
                }
            }
        }
    }

    /**
     * S13：用户对一条确认点做出处置。A 只追加行为记录（喂画像的代理信号），
     * 不改 ConfirmPoint、不写证据链；存储失败不能让界面崩，静默吞掉。
     */
    fun recordFeedback(pointId: String, dim: String, action: PointAction) {
        val sessionId = state.value.sessionId ?: return
        if (state.value.feedback[pointId] == action) return
        runCatching { feedback?.append(sessionId, pointId, dim, action) }
        state.value = state.value.copy(feedback = state.value.feedback + (pointId to action))
    }

    fun showInputError(message: String) {
        state.value = state.value.copy(
            submission = DataState(UiStatus.ERROR, message = message),
        )
    }

    companion object {
        fun factory(
            engine: EngineApi,
            initialSessionId: String? = null,
            feedback: PointFeedbackStore? = null,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                require(modelClass.isAssignableFrom(DecisionViewModel::class.java))
                return DecisionViewModel(engine, initialSessionId, feedback) as T
            }
        }
    }
}
