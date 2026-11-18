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
import kotlinx.coroutines.Dispatchers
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

    init {
        viewModelScope.launch {
            activeSession.id.collectLatest { id ->
                if (id != mutableUi.value.sessionId) {
                    mutableUi.value = SessionUiState(
                        sessionId = id,
                        recoverableSessionId = suggestedPreviousSession(id),
                    )
                }
            }
        }
    }

    fun createSession(title: String) {
        if (title.isBlank()) {
            mutableUi.value = mutableUi.value.copy(sessionNotice = "请填写交易名称")
            return
        }
        viewModelScope.launch {
            when (val result = withContext(Dispatchers.IO) { engine.createSession(title) }) {
                is EngineResult.Ok -> {
                    if (result.data.isBlank()) {
                        mutableUi.value = mutableUi.value.copy(
                            sessionNotice = "创建会话未返回有效编号，请稍后重试",
                        )
                        return@launch
                    }
                    journal.saveSession(result.data)
                    activeSession.activate(result.data)
                    mutableUi.value = SessionUiState(
                        sessionId = result.data,
                        sessionNotice = "会话已创建，可继续添加材料",
                        recoverableSessionId = suggestedPreviousSession(result.data),
                    )
                }
                is EngineResult.Err -> {
                    mutableUi.value = mutableUi.value.copy(sessionNotice = result.userFacingMessage())
                }
            }
        }
    }

    fun restoreSavedSession() {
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
            sessionNotice = "已载入本机保存的会话编号，请到材料或决策页核对是否仍可访问。",
            recoverableSessionId = suggestedPreviousSession(sessionId),
        )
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
