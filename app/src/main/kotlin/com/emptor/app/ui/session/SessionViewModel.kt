package com.emptor.app.ui.session

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.emptor.app.domain.ActiveSession
import com.emptor.app.domain.RecoveryJournal
import com.emptor.app.domain.MemoryRecoveryJournal
import com.emptor.app.ui.userFacingMessage
import com.emptor.engine.api.EngineApi
import com.emptor.engine.api.EngineResult
import com.emptor.engine.api.SessionInfo
import com.emptor.app.ui.DataState
import com.emptor.app.ui.UiStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Session alone creates sessions and controls screen reading. It never edits other features. */
data class SessionUiState(
    val sessionId: String? = null,
    val sessionNotice: String? = null,
    val screenReadEnabled: Boolean = false,
    val screenReadNotice: String? = null,
    val recoverableSessionId: String? = null,
    val history: DataState<List<SessionInfo>> = DataState(UiStatus.LOADING),
    val changing: Boolean = false,
)

class SessionViewModel(
    private val engine: EngineApi,
    private val activeSession: ActiveSession,
    private val journal: RecoveryJournal = MemoryRecoveryJournal(),
) : ViewModel() {
    private val mutableUi = MutableStateFlow(
        SessionUiState(
            sessionId = activeSession.id.value,
            recoverableSessionId = suggestedPreviousSession(activeSession.id.value),
        ),
    )

    private fun suggestedPreviousSession(current: String?): String? {
        val candidate = journal.pendingJob()?.sessionId ?: journal.lastSessionId()
        return candidate?.takeIf { it != current }
    }
    val ui = mutableUi.asStateFlow()
    private var historyJob: Job? = null

    init {
        viewModelScope.launch {
            activeSession.id.collectLatest { id ->
                if (id != mutableUi.value.sessionId) {
                    mutableUi.value = SessionUiState(
                        sessionId = id,
                        recoverableSessionId = suggestedPreviousSession(id),
                        history = mutableUi.value.history,
                    )
                }
            }
        }
        refreshHistory()
    }

    fun refreshHistory() {
        historyJob?.cancel()
        historyJob = viewModelScope.launch {
            when (val result = withContext(Dispatchers.IO) { engine.listSessions() }) {
                is EngineResult.Ok -> mutableUi.value = mutableUi.value.copy(history = DataState(UiStatus.READY, result.data))
                is EngineResult.Err -> mutableUi.value = mutableUi.value.copy(history = DataState(UiStatus.ERROR, message = result.userFacingMessage()))
            }
        }
    }

    suspend fun refreshForPull() {
        refreshHistory()
        historyJob?.join()
    }

    fun selectSession(id: String) {
        if (mutableUi.value.changing || mutableUi.value.history.value.orEmpty().none { it.sessionId == id }) return
        journal.saveSession(id)
        activeSession.activate(id)
        mutableUi.value = mutableUi.value.copy(sessionId = id, sessionNotice = null)
    }

    fun endCurrentSession() {
        val id = activeSession.id.value ?: return
        if (mutableUi.value.changing) return
        mutableUi.value = mutableUi.value.copy(changing = true)
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { engine.endSession(id) }
            mutableUi.value = mutableUi.value.copy(changing = false,
                sessionNotice = when (result) {
                    is EngineResult.Ok -> "交易已结束，历史记录仍可查看"
                    is EngineResult.Err -> result.userFacingMessage()
                })
            refreshHistory()
        }
    }

    fun createSession(title: String) {
        if (mutableUi.value.changing) return
        if (title.isBlank()) {
            mutableUi.value = mutableUi.value.copy(sessionNotice = "请填写交易名称")
            return
        }
        mutableUi.value = mutableUi.value.copy(changing = true)
        viewModelScope.launch {
            when (val result = withContext(Dispatchers.IO) { engine.createSession(title) }) {
                is EngineResult.Ok -> {
                    if (result.data.isBlank()) {
                        mutableUi.value = mutableUi.value.copy(
                            sessionNotice = "创建会话未返回有效编号，请稍后重试", changing = false,
                        )
                        return@launch
                    }
                    journal.saveSession(result.data)
                    activeSession.activate(result.data)
                    mutableUi.value = SessionUiState(
                        sessionId = result.data,
                        sessionNotice = "会话已创建，可继续添加材料",
                        recoverableSessionId = suggestedPreviousSession(result.data),
                        history = mutableUi.value.history,
                    )
                    refreshHistory()
                }
                is EngineResult.Err -> {
                    mutableUi.value = mutableUi.value.copy(sessionNotice = result.userFacingMessage(), changing = false)
                }
            }
        }
    }

    fun restoreSavedSession() {
        if (mutableUi.value.changing) return
        val sessionId = suggestedPreviousSession(activeSession.id.value)
        if (sessionId == null) {
            mutableUi.value = mutableUi.value.copy(
                sessionNotice = "暂无可恢复的本机会话记录",
                recoverableSessionId = null,
            )
            return
        }
        activeSession.activate(sessionId)
        journal.saveSession(sessionId)
        mutableUi.value = SessionUiState(
            sessionId = sessionId,
            sessionNotice = null,
            recoverableSessionId = suggestedPreviousSession(sessionId),
            history = mutableUi.value.history,
        )
        refreshHistory()
    }

    fun toggleScreenRead() {
        val sessionId = activeSession.id.value
        if (sessionId.isNullOrBlank()) {
            mutableUi.value = mutableUi.value.copy(screenReadNotice = "请先创建会话")
            return
        }
        val target = !mutableUi.value.screenReadEnabled
        viewModelScope.launch {
            when (val result = withContext(Dispatchers.IO) { engine.setScreenRead(sessionId, target) }) {
                is EngineResult.Ok -> if (activeSession.id.value == sessionId) {
                    mutableUi.value = mutableUi.value.copy(
                        screenReadEnabled = target,
                        screenReadNotice = if (target)
                            "已保存开启请求。请在系统无障碍设置确认权限与服务状态；本页面不能证明采集正在运行。"
                        else "已发送关闭请求；如系统服务仍在运行，请到无障碍设置核对。",
                    )
                }
                is EngineResult.Err -> if (activeSession.id.value == sessionId) {
                    mutableUi.value = mutableUi.value.copy(screenReadNotice = result.userFacingMessage())
                }
            }
        }
    }

    companion object {
        fun factory(
            engine: EngineApi,
            activeSession: ActiveSession,
            journal: RecoveryJournal = MemoryRecoveryJournal(),
        ): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(SessionViewModel::class.java))
                    return SessionViewModel(engine, activeSession, journal) as T
                }
            }
    }
}
