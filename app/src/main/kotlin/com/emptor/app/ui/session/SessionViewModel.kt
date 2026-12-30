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
import com.emptor.engine.api.ProductGroup
import com.emptor.engine.api.GroupTable
import com.emptor.engine.api.AnalysisPhase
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
    private var groupJob: Job? = null
    private var tableJob: Job? = null
    private var groupOwner: String? = null
    private fun resetGroupScope(id: String?) {
        if (groupOwner == id) return
        groupJob?.cancel(); tableJob?.cancel()
        groupOwner = id
        mutableGroups.value = DataState(UiStatus.EMPTY)
        mutableTable.value = DataState(UiStatus.EMPTY)
        mutableGroupError.value = null
    }
    private val mutableGroups = MutableStateFlow<DataState<List<ProductGroup>>>(DataState(UiStatus.EMPTY))
    val groups = mutableGroups.asStateFlow()
    private val mutableTable = MutableStateFlow<DataState<GroupTable>>(DataState(UiStatus.EMPTY))
    val groupTable = mutableTable.asStateFlow()
    private val mutableGroupSaving = MutableStateFlow(false)
    val groupSaving = mutableGroupSaving.asStateFlow()
    private val mutableGroupError = MutableStateFlow<String?>(null)
    val groupError = mutableGroupError.asStateFlow()

    fun refreshGroups() {
        val id = activeSession.id.value ?: return
        groupJob?.cancel()
        resetGroupScope(id)
        mutableGroups.value = DataState(UiStatus.LOADING, mutableGroups.value.value)
        groupJob = viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { engine.listGroups(id) }
            if (activeSession.id.value != id || groupOwner != id) return@launch
            mutableGroups.value = when (result) {
                is EngineResult.Ok -> DataState(UiStatus.READY, result.data)
                is EngineResult.Err -> DataState(UiStatus.ERROR, mutableGroups.value.value, result.userFacingMessage())
            }
        }
    }

    fun refreshGroupTable() {
        val id = activeSession.id.value ?: return
        resetGroupScope(id)
        tableJob?.cancel()
        mutableTable.value = DataState(UiStatus.LOADING)
        tableJob = viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { engine.getGroupTable(id) }
            if (activeSession.id.value != id) return@launch
            mutableTable.value = when (result) {
                is EngineResult.Ok -> DataState(UiStatus.READY, result.data)
                is EngineResult.Err -> DataState(UiStatus.ERROR, message = result.userFacingMessage())
            }
        }
    }

    suspend fun refreshGroupData(includeTable: Boolean = false) {
        refreshGroups()
        groupJob?.join()
        if (includeTable) { refreshGroupTable(); tableJob?.join() }
    }

    fun clearGroupError() { mutableGroupError.value = null }

    fun changeMaterialGroup(id: String, materialIds: List<String>, key: String?, onSaved: () -> Unit) {
        if (activeSession.id.value != id || groupOwner != id || mutableGroupSaving.value || materialIds.isEmpty()) return
        val session = mutableUi.value.history.value.orEmpty().firstOrNull { it.sessionId == id }
        if (session == null || session.endedAt != null || mutableGroups.value.status != UiStatus.READY) return
        val target = key?.takeUnless { it.isBlank() || it == "UNGROUPED" }
        if (target != null && mutableGroups.value.value.orEmpty().none { it.groupKey == target }) return
        mutableGroupSaving.value = true
        mutableGroupError.value = null
        viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    when (val status = engine.getAnalysisStatus(id)) {
                        is EngineResult.Err -> status
                        is EngineResult.Ok -> if (status.data.ended || status.data.phase == AnalysisPhase.PROCESSING)
                            EngineResult.Err("E_INVALID_ACTION", "交易已结束或正在核对，请稍后再试")
                        else engine.setMaterialGroup(id, materialIds.distinct(), target)
                    }
                }
                if (activeSession.id.value != id) return@launch
                when (result) {
                    is EngineResult.Ok -> {
                        groupJob?.cancel()
                        tableJob?.cancel()
                        mutableGroups.value = DataState(UiStatus.READY, result.data)
                        mutableTable.value = DataState(UiStatus.EMPTY)
                        refreshHistory()
                        onSaved()
                    }
                    is EngineResult.Err -> mutableGroupError.value = result.userFacingMessage()
                }
            } finally {
                mutableGroupSaving.value = false
            }
        }
    }

    /**
     * 误合并后人工拆组：新建一个 MANUAL 组，把选中的材料从原组拆进去。
     * 和改归属一样，历史交易、核对中或状态未就绪时不允许写。
     */
    fun createGroup(id: String, materialIds: List<String>, title: String?, onSaved: () -> Unit) {
        if (activeSession.id.value != id || groupOwner != id || mutableGroupSaving.value) return
        val session = mutableUi.value.history.value.orEmpty().firstOrNull { it.sessionId == id }
        if (session == null || session.endedAt != null || mutableGroups.value.status != UiStatus.READY) return
        val ids = materialIds.distinct()
        val name = title?.trim()?.replace(Regex("\\s+"), " ")?.take(24)?.takeIf { it.isNotEmpty() }
        if (ids.isEmpty()) return
        mutableGroupSaving.value = true
        mutableGroupError.value = null
        viewModelScope.launch {
            try {
                val result: EngineResult<List<ProductGroup>> = withContext(Dispatchers.IO) {
                    when (val status = engine.getAnalysisStatus(id)) {
                        is EngineResult.Err -> status
                        is EngineResult.Ok -> if (status.data.ended || status.data.phase == AnalysisPhase.PROCESSING)
                            EngineResult.Err("E_INVALID_ACTION", "交易已结束或正在核对，请稍后再试")
                        else when (val created = engine.createGroup(id, ids, name)) {
                            is EngineResult.Err -> created
                            is EngineResult.Ok -> engine.listGroups(id)
                        }
                    }
                }
                if (activeSession.id.value != id) return@launch
                when (result) {
                    is EngineResult.Ok -> {
                        groupJob?.cancel()
                        tableJob?.cancel()
                        mutableGroups.value = DataState(UiStatus.READY, result.data)
                        mutableTable.value = DataState(UiStatus.EMPTY)
                        refreshHistory()
                        onSaved()
                    }
                    is EngineResult.Err -> mutableGroupError.value = result.userFacingMessage()
                }
            } finally {
                mutableGroupSaving.value = false
            }
        }
    }

    /**
     * 撤销最近一次人工改归属/拆组。失败原因留在 groupError，调用方可原样重试。
     * 成功后重新读取组列表；材料与当前报价由调用方在 onSaved 里刷新。
     */
    fun undoLastGroupChange(id: String, onSaved: () -> Unit) {
        if (activeSession.id.value != id || groupOwner != id || mutableGroupSaving.value) return
        val session = mutableUi.value.history.value.orEmpty().firstOrNull { it.sessionId == id }
        if (session == null || session.endedAt != null || mutableGroups.value.status != UiStatus.READY) return
        mutableGroupSaving.value = true
        mutableGroupError.value = null
        viewModelScope.launch {
            try {
                val result: EngineResult<List<ProductGroup>> = withContext(Dispatchers.IO) {
                    when (val status = engine.getAnalysisStatus(id)) {
                        is EngineResult.Err -> status
                        is EngineResult.Ok -> if (status.data.ended || status.data.phase == AnalysisPhase.PROCESSING)
                            EngineResult.Err("E_INVALID_ACTION", "交易已结束或正在核对，请稍后再试")
                        else engine.undoLastGroupChange(id)
                    }
                }
                if (activeSession.id.value != id) return@launch
                when (result) {
                    is EngineResult.Ok -> {
                        groupJob?.cancel()
                        tableJob?.cancel()
                        mutableGroups.value = DataState(UiStatus.READY, result.data)
                        mutableTable.value = DataState(UiStatus.EMPTY)
                        refreshHistory()
                        onSaved()
                    }
                    is EngineResult.Err -> mutableGroupError.value = result.userFacingMessage()
                }
            } finally {
                mutableGroupSaving.value = false
            }
        }
    }

    /**
     * 改组名。和改归属一样先看交易是否已结束 / 正在核对；改过的组名由引擎标成 MANUAL，
     * 重新分组不会覆盖（见引擎 `renameGroup`）。
     */
    fun renameGroup(id: String, groupKey: String, title: String, onSaved: () -> Unit) {
        if (activeSession.id.value != id || groupOwner != id || mutableGroupSaving.value) return
        val session = mutableUi.value.history.value.orEmpty().firstOrNull { it.sessionId == id }
        if (session == null || session.endedAt != null || mutableGroups.value.status != UiStatus.READY) return
        val name = title.trim().take(24)
        if (name.isEmpty() || groupKey == "UNGROUPED") return
        mutableGroupSaving.value = true
        mutableGroupError.value = null
        viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    when (val status = engine.getAnalysisStatus(id)) {
                        is EngineResult.Err -> status
                        is EngineResult.Ok -> if (status.data.ended || status.data.phase == AnalysisPhase.PROCESSING)
                            EngineResult.Err("E_INVALID_ACTION", "交易已结束或正在核对，请稍后再试")
                        else engine.renameGroup(id, groupKey, name)
                    }
                }
                if (activeSession.id.value != id) return@launch
                when (result) {
                    is EngineResult.Ok -> {
                        groupJob?.cancel()
                        tableJob?.cancel()
                        mutableGroups.value = DataState(UiStatus.READY, result.data)
                        mutableTable.value = DataState(UiStatus.EMPTY)
                        onSaved()
                    }
                    is EngineResult.Err -> mutableGroupError.value = result.userFacingMessage()
                }
            } finally {
                mutableGroupSaving.value = false
            }
        }
    }

    private val mutableArchive = MutableStateFlow<DataState<List<ArchivedMaterial>>>(DataState(UiStatus.EMPTY))
    val archive = mutableArchive.asStateFlow()
    private var archiveJob: Job? = null

    fun refreshArchive() {
        archiveJob?.cancel()
        if (mutableArchive.value.value == null) mutableArchive.value = DataState(UiStatus.LOADING)
        archiveJob = viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                when (val history = engine.listSessions()) {
                    is EngineResult.Err -> history
                    is EngineResult.Ok -> {
                        val rows = mutableListOf<ArchivedMaterial>()
                        var failure: EngineResult.Err? = null
                        for (session in history.data) {
                            when (val list = engine.getMaterials(session.sessionId)) {
                                is EngineResult.Ok -> rows.addAll(list.data.filter { it.state != "DELETED" }.map { ArchivedMaterial(session, it) })
                                is EngineResult.Err -> { failure = list; break }
                            }
                        }
                        failure ?: EngineResult.Ok(rows.sortedByDescending { it.material.capturedAt })
                    }
                }
            }
            mutableArchive.value = when (result) {
                is EngineResult.Ok -> DataState(UiStatus.READY, result.data)
                is EngineResult.Err -> DataState(UiStatus.ERROR, message = result.userFacingMessage())
            }
        }
    }

    suspend fun refreshArchiveForPull(): UiStatus {
        val preview = archivePreviewRow
        if (preview != null) {
            loadArchiveMaterial(preview)
            previewJob?.join()
            return if (preview.material.kind == "IMAGE") mutableArchiveImage.value.status
                else mutableArchiveText.value.status
        }
        refreshArchive()
        archiveJob?.join()
        return mutableArchive.value.status
    }

    private val mutableArchiveText = MutableStateFlow<DataState<String>>(DataState(UiStatus.EMPTY))
    val archiveText = mutableArchiveText.asStateFlow()
    private val mutableArchiveImage = MutableStateFlow<DataState<com.emptor.engine.api.AnchorImage>>(DataState(UiStatus.EMPTY))
    val archiveImage = mutableArchiveImage.asStateFlow()
    private var previewJob: Job? = null
    private var archivePreviewRow: ArchivedMaterial? = null

    fun clearArchivePreview() {
        previewJob?.cancel()
        archivePreviewRow = null
    }

    fun loadArchiveMaterial(row: ArchivedMaterial) {
        previewJob?.cancel()
        archivePreviewRow = row
        mutableArchiveText.value = DataState(UiStatus.EMPTY)
        mutableArchiveImage.value = DataState(UiStatus.EMPTY)
        previewJob = viewModelScope.launch {
            if (row.material.kind != "IMAGE") {
                mutableArchiveText.value = DataState(UiStatus.LOADING)
                mutableArchiveText.value = when (val result = withContext(Dispatchers.IO) { engine.getMaterialText(row.material.materialId) }) {
                    is EngineResult.Ok -> DataState(UiStatus.READY, result.data)
                    is EngineResult.Err -> DataState(UiStatus.ERROR, message = result.userFacingMessage())
                }
            }
            if (row.material.kind != "TEXT") {
                mutableArchiveImage.value = DataState(UiStatus.LOADING)
                mutableArchiveImage.value = when (val result = withContext(Dispatchers.IO) { engine.getAnchorImage(row.material.materialId, null) }) {
                    is EngineResult.Ok -> DataState(UiStatus.READY, result.data)
                    is EngineResult.Err -> DataState(UiStatus.ERROR, message = result.userFacingMessage())
                }
            }
        }
    }

    init {
        viewModelScope.launch {
            activeSession.id.collectLatest { id ->
                resetGroupScope(id)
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

    fun refreshHistory() = loadHistory(null)

    fun refreshHistoryThen(onLoaded: (List<SessionInfo>) -> Unit) = loadHistory(onLoaded)

    private fun loadHistory(onLoaded: ((List<SessionInfo>) -> Unit)?) {
        historyJob?.cancel()
        historyJob = viewModelScope.launch {
            when (val result = withContext(Dispatchers.IO) { engine.listSessions() }) {
                is EngineResult.Ok -> {
                    mutableUi.value = mutableUi.value.copy(history = DataState(UiStatus.READY, result.data))
                    onLoaded?.invoke(result.data)
                }
                is EngineResult.Err -> mutableUi.value = mutableUi.value.copy(history = DataState(UiStatus.ERROR, message = result.userFacingMessage()))
            }
        }
    }

    suspend fun refreshForPull() {
        refreshHistory()
        historyJob?.join()
    }

    fun selectSession(id: String): Boolean {
        val state = mutableUi.value
        if (state.changing || state.history.value.orEmpty().none { it.sessionId == id }) return false
        resetGroupScope(id)
        journal.saveSession(id)
        activeSession.activate(id)
        mutableUi.value = if (state.sessionId == id) mutableUi.value.copy(sessionNotice = null)
        else SessionUiState(sessionId = id, history = state.history, recoverableSessionId = suggestedPreviousSession(id))
        return true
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

    /**
     * 删除一笔交易（硬删）：目录里不再出现，材料原文、核对记录与报告一起从本机清理，不可恢复。
     * 删的是当前打开的那笔时，顺手把会话上下文清掉，免得后续页面还挂着一个已删的编号。
     */
    fun deleteSession(id: String, onDeleted: () -> Unit = {}) {
        if (mutableUi.value.changing) return
        mutableUi.value = mutableUi.value.copy(changing = true)
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { engine.deleteSession(id) }
            if (result is EngineResult.Ok) onDeleted()
            val notice = when (result) {
                is EngineResult.Ok -> "交易已删除，材料原文、核对记录与报告已从本机清除"
                is EngineResult.Err -> result.userFacingMessage()
            }
            val removingCurrent = activeSession.id.value == id
            if (removingCurrent) {
                // 先把状态里的编号置空，再清 ActiveSession：collector 看到 null == null 就不会
                // 再覆盖一次状态，刚写好的提示语不会被吞掉
                mutableUi.value = SessionUiState(
                    sessionNotice = notice,
                    history = mutableUi.value.history,
                    recoverableSessionId = suggestedPreviousSession(null)?.takeUnless { it == id },
                )
                resetGroupScope(null)
                activeSession.clear()
            } else {
                mutableUi.value = mutableUi.value.copy(changing = false, sessionNotice = notice)
            }
            refreshHistory()
        }
    }

    fun createSession(title: String) {
        if (mutableUi.value.changing) return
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

    /** 从全局聊天功能块一键建计划并写入本次需求摘要，完成后回调跳转至该会话。 */
    fun createSessionWithIntent(
        title: String,
        intent: com.emptor.engine.api.IntentDraft,
        onCreated: (String) -> Unit,
        onError: (String) -> Unit = {},
    ) {
        if (mutableUi.value.changing) return
        mutableUi.value = mutableUi.value.copy(changing = true)
        viewModelScope.launch {
            val created = withContext(Dispatchers.IO) {
                val res = engine.createSession(title.trim().ifBlank { "新购物计划" })
                if (res is EngineResult.Ok && res.data.isNotBlank()) {
                    engine.saveIntent(res.data, intent)
                    val refreshed = (engine.listSessions() as? EngineResult.Ok)?.data
                    Triple(res.data, refreshed, null)
                } else {
                    val msg = (res as? EngineResult.Err)?.userFacingMessage() ?: "创建会话失败，请稍后重试"
                    Triple(null, null, msg)
                }
            }
            val sid = created.first
            val latestHistory = created.second
            val err = created.third
            if (sid == null) {
                mutableUi.value = mutableUi.value.copy(sessionNotice = err, changing = false)
                onError(err ?: "创建会话失败")
                return@launch
            }
            resetGroupScope(sid)
            journal.saveSession(sid)
            activeSession.activate(sid)
            mutableUi.value = SessionUiState(
                sessionId = sid,
                sessionNotice = "已为你建立「$title」购物计划",
                recoverableSessionId = suggestedPreviousSession(sid),
                history = if (latestHistory != null) DataState(UiStatus.READY, latestHistory) else mutableUi.value.history,
            )
            if (latestHistory == null) refreshHistory()
            onCreated(sid)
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
        resetGroupScope(sessionId)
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
