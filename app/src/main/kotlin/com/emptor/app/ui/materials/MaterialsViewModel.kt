package com.emptor.app.ui.materials

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.emptor.app.domain.ActiveSession
import com.emptor.app.domain.RecoveryJournal
import com.emptor.app.domain.MemoryRecoveryJournal
import com.emptor.app.domain.PendingJobRef
import com.emptor.app.domain.FeatureEvent
import com.emptor.app.domain.FeatureEvents
import com.emptor.app.ui.DataState
import com.emptor.app.ui.UiStatus
import com.emptor.app.ui.userFacingMessage
import com.emptor.engine.api.AnchorImage
import com.emptor.engine.api.EngineApi
import com.emptor.engine.api.EngineResult
import com.emptor.engine.api.JobState
import com.emptor.engine.api.JobStatus
import com.emptor.engine.api.MaterialInfo
import com.emptor.engine.api.SubmitItem
import com.emptor.engine.api.AnalysisStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Materials alone owns loading, preview, submission and job polling. */
data class MaterialsUiState(
    val selectedSection: MaterialsSection = MaterialsSection.ADD,
    val materials: DataState<List<MaterialInfo>> = DataState(UiStatus.EMPTY),
    val previewMaterial: MaterialInfo? = null,
    val image: DataState<AnchorImage> = DataState(UiStatus.EMPTY),
    val originalText: DataState<String> = DataState(UiStatus.EMPTY),
    val submission: DataState<String>? = null,
    val job: DataState<JobStatus>? = null,
    val recoverableJob: PendingJobRef? = null,
    val recoveryNotice: String? = null,
    /** Ephemeral share payload; never persist another app's text or URIs in preferences. */
    val pendingShare: List<SubmitItem> = emptyList(),
    val preparingImages: Int = 0,
    val analysis: DataState<AnalysisStatus> = DataState(UiStatus.EMPTY),
    val recentJobs: List<JobStatus> = emptyList(),
)

class MaterialsViewModel(
    private val engine: EngineApi,
    private val activeSession: ActiveSession,
    private val events: FeatureEvents,
    private val journal: RecoveryJournal = MemoryRecoveryJournal(),
    private val stageImages: (List<String>) -> List<String> = { it },
    private val releaseImages: (List<String>) -> Unit = {},
) : ViewModel() {
    private val mutableUi = MutableStateFlow(MaterialsUiState())
    val ui = mutableUi.asStateFlow()

    private var materialsJob: Job? = null
    private var imageJob: Job? = null
    private var submitJob: Job? = null
    private var pollingJob: Job? = null
    private var restoreJob: Job? = null
    private val acceptedInputs = mutableMapOf<String, List<SubmitItem>>()

    init {
        viewModelScope.launch {
            activeSession.id.collectLatest { sessionId ->
                materialsJob?.cancel()
                imageJob?.cancel()
                submitJob?.cancel()
                pollingJob?.cancel()
                restoreJob?.cancel()
                val previous = mutableUi.value
                mutableUi.value = MaterialsUiState(
                    selectedSection = if (previous.pendingShare.isNotEmpty()) MaterialsSection.ADD
                        else previous.selectedSection,
                    recoverableJob = journal.pendingJob()
                        ?.takeIf { it.sessionId == sessionId },
                    pendingShare = previous.pendingShare,
                    preparingImages = previous.preparingImages,
                )
                if (!sessionId.isNullOrBlank()) {
                    refreshMaterials()
                    restoreJobs(sessionId)
                }
            }
        }
    }

    fun selectSection(section: MaterialsSection) {
        mutableUi.value = mutableUi.value.copy(selectedSection = section)
    }

    fun refreshMaterials() {
        val sessionId = activeSession.id.value ?: return
        materialsJob?.cancel()
        mutableUi.value = mutableUi.value.copy(materials = DataState())
        materialsJob = viewModelScope.launch {
            when (val result = withContext(Dispatchers.IO) { engine.getMaterials(sessionId) }) {
                is EngineResult.Ok -> if (activeSession.id.value == sessionId) {
                    mutableUi.value = mutableUi.value.copy(materials = DataState(
                        if (result.data.isEmpty()) UiStatus.EMPTY else UiStatus.READY,
                        result.data,
                    ))
                }
                is EngineResult.Err -> if (activeSession.id.value == sessionId) {
                    mutableUi.value = mutableUi.value.copy(
                        materials = DataState(UiStatus.ERROR, message = result.userFacingMessage()),
                    )
                }
            }
            val status = withContext(Dispatchers.IO) { engine.getAnalysisStatus(sessionId) }
            if (activeSession.id.value == sessionId) mutableUi.value = mutableUi.value.copy(analysis = when (status) {
                is EngineResult.Ok -> DataState(UiStatus.READY, status.data)
                is EngineResult.Err -> DataState(UiStatus.ERROR, message = status.userFacingMessage())
            })
        }
    }

    fun refreshVisible() {
        refreshMaterials()
        activeSession.id.value?.let(::restoreJobs)
    }

    private fun restoreJobs(sessionId: String) {
        restoreJob?.cancel()
        restoreJob = viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { engine.listJobs(sessionId) }
            if (activeSession.id.value != sessionId || result !is EngineResult.Ok) return@launch
            val rows = result.data
            mutableUi.value = mutableUi.value.copy(recentJobs = rows)
            rows.filter { it.state == JobState.DONE || it.state == JobState.FAILED }
                .forEach { finishInputs(it) }
            if (submitJob?.isActive == true || pollingJob?.isActive == true) return@launch
            val running = rows.firstOrNull { it.state in listOf(JobState.QUEUED, JobState.RUNNING) }
            if (running != null) {
                val pending = PendingJobRef(sessionId, running.jobId)
                journal.savePendingJob(pending)
                mutableUi.value = mutableUi.value.copy(recoverableJob = pending)
                pollJob(sessionId, running.jobId)
            } else if (rows.isNotEmpty()) {
                val latest = rows.first()
                mutableUi.value = mutableUi.value.copy(job = DataState(UiStatus.READY, latest,
                    latest.error?.let { EngineResult.Err(it, "").userFacingMessage() }))
                journal.clearPendingJob(latest.jobId)
                mutableUi.value = mutableUi.value.copy(recoverableJob = null)
            }
        }
    }

    private fun submitting(): Boolean = submitJob?.isActive == true || pollingJob?.isActive == true ||
        mutableUi.value.job?.value?.state in listOf(JobState.QUEUED, JobState.RUNNING)

    private fun finishInputs(status: JobStatus) {
        val inputs = acceptedInputs.remove(status.jobId).orEmpty()
        if (inputs.isEmpty()) return
        if (status.state == JobState.DONE) {
            viewModelScope.launch(Dispatchers.IO) { releaseImages(inputs.mapNotNull { it.uri }) }
        } else if (status.state == JobState.FAILED) {
            mutableUi.value = mutableUi.value.copy(pendingShare = (inputs + mutableUi.value.pendingShare).distinct())
        }
    }

    fun loadMaterialImage(material: MaterialInfo) {
        imageJob?.cancel()
        mutableUi.value = mutableUi.value.copy(
            previewMaterial = material, image = DataState(), originalText = DataState(),
        )
        imageJob = viewModelScope.launch {
            if (material.kind != "IMAGE") {
                val result = withContext(Dispatchers.IO) { engine.getMaterialText(material.materialId) }
                if (mutableUi.value.previewMaterial?.materialId != material.materialId) return@launch
                val textState = when (result) {
                    is EngineResult.Ok -> DataState(UiStatus.READY, result.data)
                    is EngineResult.Err -> DataState(UiStatus.ERROR, message = result.userFacingMessage())
                }
                mutableUi.value = mutableUi.value.copy(originalText = textState)
            }
            if (material.kind == "TEXT") {
                mutableUi.value = mutableUi.value.copy(image = DataState(UiStatus.EMPTY))
                return@launch
            }
            when (val result = withContext(Dispatchers.IO) {
                engine.getAnchorImage(material.materialId, null)
            }) {
                is EngineResult.Ok -> if (mutableUi.value.previewMaterial?.materialId == material.materialId) {
                    mutableUi.value = mutableUi.value.copy(image = DataState(UiStatus.READY, result.data))
                }
                is EngineResult.Err -> if (mutableUi.value.previewMaterial?.materialId == material.materialId) {
                    mutableUi.value = mutableUi.value.copy(
                        image = if (result.code == "E_NO_IMAGE") DataState(UiStatus.EMPTY)
                        else DataState(UiStatus.ERROR, message = result.userFacingMessage()),
                    )
                }
            }
        }
    }

    fun submitImages(uris: List<String>, trigger: String = "USER_SHARE") {
        prepareImages(uris, trigger)
    }

    fun prepareImages(uris: List<String>, trigger: String) {
        if (uris.isEmpty()) return
        mutableUi.value = mutableUi.value.copy(preparingImages = mutableUi.value.preparingImages + 1,
            selectedSection = MaterialsSection.ADD)
        viewModelScope.launch {
            try {
                val staged = withContext(Dispatchers.IO) { stageImages(uris) }
                receiveSharedItems(staged.map { SubmitItem(kind = "IMAGE", uri = it, trigger = trigger) })
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                mutableUi.value = mutableUi.value.copy(selectedSection = MaterialsSection.ADD)
                showInputError("图片无法暂存：请检查访问权限、文件大小（每张不超过 20 MB）或剩余空间，再重新选择。")
            } finally {
                mutableUi.value = mutableUi.value.copy(preparingImages = (mutableUi.value.preparingImages - 1).coerceAtLeast(0))
            }
        }
    }

    fun analyzeCaptured(sessionId: String) {
        if (activeSession.id.value != sessionId) return
        mutableUi.value = mutableUi.value.copy(selectedSection = MaterialsSection.TASKS)
        submitItems(emptyList(), captured = true)
    }

    fun analyzePending() {
        mutableUi.value = mutableUi.value.copy(selectedSection = MaterialsSection.TASKS)
        submitItems(emptyList(), captured = true, retryAll = true)
    }

    fun submitText(text: String, trigger: String = "USER_PASTE") {
        if (text.isBlank()) {
            mutableUi.value = mutableUi.value.copy(
                submission = DataState(UiStatus.ERROR, message = "请先粘贴文字"),
            )
            return
        }
        submitItems(listOf(SubmitItem(kind = "TEXT", text = text, trigger = trigger)))
    }

    /** A share arriving before session creation must remain visible, not be discarded. */
    fun receiveSharedItems(items: List<SubmitItem>) {
        if (items.isEmpty()) return
        // An incoming share is not approval to attach it to whichever transaction
        // happened to be open (or send it to a configured model).
        mutableUi.value = mutableUi.value.copy(
            pendingShare = (mutableUi.value.pendingShare + items).distinct(),
            selectedSection = MaterialsSection.ADD,
        )
    }

    fun submitPendingShare() {
        if (mutableUi.value.preparingImages > 0) return
        val items = mutableUi.value.pendingShare
        if (items.isEmpty()) return
        mutableUi.value = mutableUi.value.copy(selectedSection = MaterialsSection.TASKS)
        submitItems(items)
    }

    fun discardPendingShare() {
        if (submitting() || mutableUi.value.preparingImages > 0) return
        val uris = mutableUi.value.pendingShare.mapNotNull { it.uri }
        mutableUi.value = mutableUi.value.copy(pendingShare = emptyList())
        viewModelScope.launch(Dispatchers.IO) { releaseImages(uris) }
    }

    private fun submitItems(items: List<SubmitItem>, captured: Boolean = false, retryAll: Boolean = false) {
        val sessionId = activeSession.id.value
        if (sessionId.isNullOrBlank()) {
            mutableUi.value = mutableUi.value.copy(
                submission = DataState(UiStatus.ERROR, message = "请先创建交易会话"),
            )
            return
        }
        if (items.isEmpty() && !captured) return
        if (submitting()) {
            mutableUi.value = mutableUi.value.copy(recoveryNotice = "已有材料正在处理，请等待任务结束再提交。")
            if (captured) refreshMaterials()
            return
        }
        mutableUi.value = mutableUi.value.copy(submission = DataState(), job = null)
        submitJob = viewModelScope.launch {
            when (val result = withContext(Dispatchers.IO) {
                if (retryAll) engine.retryAnalysis(sessionId)
                else if (captured) engine.analyzeCapturedMaterials(sessionId)
                else engine.submitMaterials(sessionId, items)
            }) {
                is EngineResult.Ok -> if (activeSession.id.value == sessionId) {
                    if (result.data.isBlank()) {
                        mutableUi.value = mutableUi.value.copy(
                            submission = DataState(
                                UiStatus.ERROR,
                                message = "提交未返回任务编号，请核对材料是否被受理。",
                            ),
                        )
                        return@launch
                    }
                    val pending = PendingJobRef(sessionId, result.data)
                    val staged = items.filter { it in mutableUi.value.pendingShare }
                    if (staged.isNotEmpty()) acceptedInputs[result.data] = staged
                    journal.savePendingJob(pending)
                    mutableUi.value = mutableUi.value.copy(
                        submission = DataState(UiStatus.READY, result.data),
                        recoverableJob = pending,
                        recoveryNotice = null,
                        pendingShare = mutableUi.value.pendingShare.filterNot { it in items },
                    )
                    pollJob(sessionId, result.data)
                    refreshMaterials()
                    events.publish(FeatureEvent.MaterialsProcessed(sessionId))
                }
                is EngineResult.Err -> if (activeSession.id.value == sessionId) {
                    mutableUi.value = mutableUi.value.copy(
                        submission = DataState(UiStatus.ERROR, message = result.userFacingMessage()),
                    )
                }
            }
        }
    }

    fun retryPendingJob() {
        val job = journal.pendingJob()
        if (job == null || job.sessionId != activeSession.id.value) {
            mutableUi.value = mutableUi.value.copy(
                recoveryNotice = "请先恢复对应的交易会话，才能继续查询任务。",
            )
            return
        }
        pollJob(job.sessionId, job.jobId)
    }

    fun dismissPendingJob() {
        val pending = mutableUi.value.recoverableJob ?: return
        journal.clearPendingJob(pending.jobId)
        mutableUi.value = mutableUi.value.copy(
            recoverableJob = null,
            recoveryNotice = "已清除本机任务记录，不会取消后台任务。",
        )
    }

    private fun pollJob(sessionId: String, jobId: String) {
        pollingJob?.cancel()
        mutableUi.value = mutableUi.value.copy(
            job = DataState(),
            recoveryNotice = null,
        )
        pollingJob = viewModelScope.launch {
            repeat(90) {
                if (activeSession.id.value != sessionId) return@launch
                when (val result = withContext(Dispatchers.IO) { engine.getJobStatus(jobId) }) {
                    is EngineResult.Err -> {
                        mutableUi.value = mutableUi.value.copy(
                            job = DataState(UiStatus.ERROR, message = result.userFacingMessage()),
                        )
                        return@launch
                    }
                    is EngineResult.Ok -> {
                        if (activeSession.id.value != sessionId) return@launch
                        if (result.data.jobId != jobId) {
                            mutableUi.value = mutableUi.value.copy(
                                job = DataState(
                                    UiStatus.ERROR,
                                    message = "任务编号不一致，请稍后重新查询。",
                                ),
                            )
                            return@launch
                        }
                        val errorMessage = result.data.error?.let {
                            EngineResult.Err(it, "").userFacingMessage()
                        }
                        mutableUi.value = mutableUi.value.copy(
                            job = DataState(UiStatus.READY, result.data, errorMessage),
                        )
                        when (result.data.state) {
                            JobState.DONE -> {
                                finishInputs(result.data)
                                journal.clearPendingJob(jobId)
                                mutableUi.value = mutableUi.value.copy(recoverableJob = null)
                                refreshMaterials()
                                mutableUi.value = mutableUi.value.copy(recentJobs =
                                    listOf(result.data) + mutableUi.value.recentJobs.filterNot { it.jobId == jobId })
                                events.publish(FeatureEvent.MaterialsProcessed(sessionId))
                                return@launch
                            }
                            JobState.FAILED -> {
                                finishInputs(result.data)
                                journal.clearPendingJob(jobId)
                                mutableUi.value = mutableUi.value.copy(recoverableJob = null)
                                refreshMaterials()
                                mutableUi.value = mutableUi.value.copy(recentJobs =
                                    listOf(result.data) + mutableUi.value.recentJobs.filterNot { it.jobId == jobId })
                                events.publish(FeatureEvent.MaterialsProcessed(sessionId))
                                return@launch
                            }
                            else -> Unit
                        }
                    }
                }
                delay(2_000)
            }
            mutableUi.value = mutableUi.value.copy(
                job = DataState(UiStatus.ERROR, message = "任务查询超时，请稍后刷新"),
            )
        }
    }

    fun showInputError(message: String) {
        mutableUi.value = mutableUi.value.copy(
            submission = DataState(UiStatus.ERROR, message = message),
        )
    }

    companion object {
        fun factory(
            engine: EngineApi,
            activeSession: ActiveSession,
            events: FeatureEvents,
            journal: RecoveryJournal = MemoryRecoveryJournal(),
            stageImages: (List<String>) -> List<String> = { it },
            releaseImages: (List<String>) -> Unit = {},
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                require(modelClass.isAssignableFrom(MaterialsViewModel::class.java))
                return MaterialsViewModel(engine, activeSession, events, journal, stageImages, releaseImages) as T
            }
        }
    }
}
