package com.emptor.app.ui.materials

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.emptor.app.domain.ActiveSession
import com.emptor.app.domain.ImageIntakeException
import com.emptor.app.domain.TransactionDraftStore
import com.emptor.app.domain.MemoryTransactionDraftStore
import com.emptor.app.domain.RecoveryJournal
import com.emptor.app.domain.MemoryRecoveryJournal
import com.emptor.app.domain.PendingJobRef
import com.emptor.app.domain.PendingMaterials
import com.emptor.app.domain.IntakeBatch
import com.emptor.app.domain.confirmedSavedInputs
import com.emptor.app.domain.receiptAddedCount
import com.emptor.app.domain.submissionReceiptText
import com.emptor.engine.api.MaterialLines
import com.emptor.app.domain.PendingMaterialStore
import com.emptor.app.domain.MemoryPendingMaterialStore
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

/** Materials alone owns loading, preview, submission and job polling. */
data class MaterialsUiState(
    val selectedSection: MaterialsSection = MaterialsSection.ADD,
    val materials: DataState<List<MaterialInfo>> = DataState(UiStatus.EMPTY),
    val previewMaterial: MaterialInfo? = null,
    val image: DataState<AnchorImage> = DataState(UiStatus.EMPTY),
    val originalText: DataState<String> = DataState(UiStatus.EMPTY),
    val lines: DataState<MaterialLines> = DataState(UiStatus.EMPTY),
    val submission: DataState<String>? = null,
    val job: DataState<JobStatus>? = null,
    val recoverableJob: PendingJobRef? = null,
    val recoveryNotice: String? = null,
    /** Durable local intake, not yet confirmed as a D material. */
    val pendingShare: List<SubmitItem> = emptyList(),
    val intakeReady: Boolean = false,
    val intakeError: String? = null,
    val pendingOtherSessions: Int = 0,
    val uncertainSubmission: Boolean = false,
    val taskRecoveryVerified: Boolean = false,
    val textDraft: String = "",
    val preparingImages: Int = 0,
    val analysis: DataState<AnalysisStatus> = DataState(UiStatus.EMPTY),
    val recentJobs: List<JobStatus> = emptyList(),
    val receiptJobId: String? = null,
    val receiptText: String? = null,
    val uncertainItems: Set<SubmitItem> = emptySet(),
)

class MaterialsViewModel(
    private val engine: EngineApi,
    private val activeSession: ActiveSession,
    private val events: FeatureEvents,
    private val journal: RecoveryJournal = MemoryRecoveryJournal(),
    private val stageImages: (List<String>) -> List<String> = { it },
    private val releaseImages: (List<String>) -> Unit = {},
    private val pendingStore: PendingMaterialStore = MemoryPendingMaterialStore(),
    private val pruneImages: (List<String>) -> Unit = {},
    private val draftStore: TransactionDraftStore = MemoryTransactionDraftStore(),
    private val sameImage: (String,String)->Boolean = { _,_ -> false },
) : ViewModel() {
    private val mutableUi = MutableStateFlow(MaterialsUiState())
    val ui = mutableUi.asStateFlow()

    private var materialsJob: Job? = null
    private var imageJob: Job? = null
    private var lineSelectionJob: Job? = null
    private var submitJob: Job? = null
    private var pollingJob: Job? = null
    private var restoreJob: Job? = null
    private val intakeMutex = Mutex()
    private var intake: PendingMaterials? = null
    private var draftOwner: String? = null
    private fun ownsActiveState() = draftOwner == activeSession.id.value

    private fun publishIntake(clearError: Boolean = false) {
        val state = intake ?: return
        val sessionId = activeSession.id.value
        mutableUi.value = mutableUi.value.copy(
            intakeReady = true,
            intakeError = if (clearError) null else mutableUi.value.intakeError,
            pendingShare = state.visible(sessionId),
            pendingOtherSessions = state.batches.filter { it.sessionId != sessionId }.sumOf { it.items.size },
            uncertainSubmission = state.retryable(sessionId).any { it.jobId != null || !it.failed },
            uncertainItems = state.retryable(sessionId).filter { it.jobId != null || !it.failed }.flatMap { it.items }.toSet(),
        )
    }

    private suspend fun loadIntake(): PendingMaterials {
        intake?.let { return it }
        val loaded = withContext(Dispatchers.IO) { pendingStore.load() }
        intake = loaded
        publishIntake(clearError = true)
        withContext(Dispatchers.IO) { pruneImages(loaded.allItems().mapNotNull { it.uri }) }
        return loaded
    }

    private suspend fun saveIntake(state: PendingMaterials) {
        // The atomic disk transaction and its in-memory publication are one operation.
        withContext(NonCancellable) {
            withContext(Dispatchers.IO) { pendingStore.save(state) }
            intake = state
            publishIntake(clearError = true)
        }
    }

    private fun intakeError() {
        mutableUi.value = mutableUi.value.copy(
            intakeError = "本机待提交记录暂不可用。请重新读取，不会自动覆盖或提交原记录。")
    }

    fun reloadIntake() {
        viewModelScope.launch {
            try {
                intakeMutex.withLock {
                    intake = null
                    loadIntake()
                }
            }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { intakeError() }
        }
    }

    init {
        reloadIntake()
        viewModelScope.launch {
            activeSession.id.collectLatest { sessionId ->
                materialsJob?.cancel()
                imageJob?.cancel()
                lineSelectionJob?.cancel()
                // An already sent request belongs to its original session. Do not cancel its acknowledgement.
                pollingJob?.cancel()
                restoreJob?.cancel()
                val previous = mutableUi.value
                draftOwner = sessionId
                mutableUi.value = MaterialsUiState(
                    textDraft = draftStore.read(sessionId),
                    selectedSection = if (previous.pendingShare.isNotEmpty()) MaterialsSection.ADD
                        else previous.selectedSection,
                    recoverableJob = journal.pendingJob()
                        ?.takeIf { it.sessionId == sessionId },
                    pendingShare = previous.pendingShare,
                    intakeReady = previous.intakeReady,
                    intakeError = previous.intakeError,
                    preparingImages = previous.preparingImages,
                )
                publishIntake()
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
        if (!ownsActiveState()) return // collector will initialise and refresh the new session
        materialsJob?.cancel()
        mutableUi.value = mutableUi.value.copy(materials = DataState(UiStatus.LOADING, mutableUi.value.materials.value))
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

    /** Read a visible conversation text excerpt through the public API only. */
    suspend fun readDialogueText(sessionId: String, materialId: String): DataState<String> {
        if (!ownsActiveState() || activeSession.id.value != sessionId || mutableUi.value.materials.value.orEmpty().none {
            it.materialId == materialId && it.kind == "TEXT" && it.state != "DELETED"
        }) return DataState(UiStatus.EMPTY)
        val result = withContext(Dispatchers.IO) { engine.getMaterialText(materialId) }
        if (activeSession.id.value != sessionId) return DataState(UiStatus.EMPTY)
        return when (result) {
            is EngineResult.Ok -> DataState(UiStatus.READY, result.data.take(800))
            is EngineResult.Err -> DataState(UiStatus.ERROR, message = result.userFacingMessage())
        }
    }

    suspend fun readDialogueImage(sessionId: String, materialId: String): DataState<AnchorImage> {
        if (activeSession.id.value != sessionId || mutableUi.value.materials.value.orEmpty().none {
            it.materialId == materialId && (it.kind == "IMAGE" || it.hasImage) && it.state != "DELETED"
        }) return DataState(UiStatus.EMPTY)
        val result = withContext(Dispatchers.IO) { engine.getAnchorImage(materialId, null) }
        if (activeSession.id.value != sessionId) return DataState(UiStatus.EMPTY)
        return when (result) {
            is EngineResult.Ok -> DataState(UiStatus.READY, result.data)
            is EngineResult.Err -> DataState(UiStatus.ERROR, message = result.userFacingMessage())
        }
    }

    fun refreshVisible() {
        refreshMaterials()
        activeSession.id.value?.let(::restoreJobs)
    }

    suspend fun refreshForPull(materialId: String? = null) {
        refreshVisible()
        materialsJob?.join()
        restoreJob?.join()
        if (materialId != null) {
            mutableUi.value.materials.value.orEmpty().firstOrNull { it.materialId == materialId }?.let {
                loadMaterialImage(it)
                imageJob?.join()
            }
        }
    }

    private fun restoreJobs(sessionId: String) {
        restoreJob?.cancel()
        mutableUi.value = mutableUi.value.copy(taskRecoveryVerified = false)
        restoreJob = viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { engine.listJobs(sessionId) }
            if (activeSession.id.value != sessionId) return@launch
            if (result !is EngineResult.Ok) {
                mutableUi.value = mutableUi.value.copy(taskRecoveryVerified = false,
                    recoveryNotice = "任务记录暂不可用，请刷新处理进度后再尝试恢复材料。")
                return@launch
            }
            val rows = result.data
            mutableUi.value = mutableUi.value.copy(recentJobs = rows)
            rows.filter { it.state == JobState.DONE || it.state == JobState.FAILED }
                .forEach { finishInputs(sessionId, it) }
            if (submitJob?.isActive == true || pollingJob?.isActive == true) {
                mutableUi.value = mutableUi.value.copy(taskRecoveryVerified = true)
                return@launch
            }
            // A disappeared job is not success; retain its original inputs as uncertain.
            try {
                intakeMutex.withLock {
                    val state = loadIntake()
                    val knownIds = rows.map { it.jobId }.toSet()
                    val next = state.copy(batches = state.batches.map {
                        if (it.sessionId == sessionId && !it.failed && it.jobId != null && it.jobId !in knownIds)
                            it.copy(jobId = null)
                        else it
                    })
                    if (next != state) saveIntake(next)
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { intakeError() }
            if (activeSession.id.value != sessionId) return@launch
            mutableUi.value = mutableUi.value.copy(taskRecoveryVerified = true, recoveryNotice = null)
            val running = rows.firstOrNull { it.state in listOf(JobState.QUEUED, JobState.RUNNING) }
            if (running != null) {
                val pending = PendingJobRef(sessionId, running.jobId)
                journal.savePendingJob(pending)
                mutableUi.value = mutableUi.value.copy(recoverableJob = pending)
                pollJob(sessionId, running.jobId)
            } else if (rows.isNotEmpty()) {
                val latest = rows.first()
                mutableUi.value = mutableUi.value.copy(job = DataState(UiStatus.READY, latest,
                    latest.error?.let(::jobErrorMessage)))
                journal.clearPendingJob(latest.jobId)
                mutableUi.value = mutableUi.value.copy(recoverableJob = null)
            }
        }
    }

    private fun submitting(): Boolean = submitJob?.isActive == true || pollingJob?.isActive == true ||
        mutableUi.value.job?.value?.state in listOf(JobState.QUEUED, JobState.RUNNING)

    private fun jobErrorMessage(code: String): String = when (code) {
        "E_SCHEMA_INVALID" ->
            "本轮未生成可核验的结果。可能与服务地址、网络、鉴权、超时或模型响应格式有关。" +
                "请检查模型设置并测试连接，再重新核对已保存材料；无需重新提交已保存原文。"
        "E_INVALID_ACTION" ->
            "这次没有可送的材料。先在「材料 → 添加」补一份原文或截图，再重新核对。"
        "E_NO_TEXT" ->
            "这张图里没认出可用的文字。换一张更清楚的截图，或把那段文字直接粘贴进来。"
        "E_TOO_LARGE" ->
            "材料或这次请求太大。把长页面拆成两张截图，或只截需要核对的那一段。"
        else -> EngineResult.Err(code, "").userFacingMessage()
    }

    private suspend fun finishInputs(sessionId: String, status: JobStatus) {
        try {
            intakeMutex.withLock {
                val state = loadIntake()
                val matches = state.batches.filter { it.sessionId == sessionId && it.jobId == status.jobId }
                if (matches.isEmpty()) return@withLock
                if (status.state == JobState.DONE) {
                    val next = state.copy(batches = state.batches - matches.toSet())
                    saveIntake(next)
                    if(activeSession.id.value==sessionId) mutableUi.value=mutableUi.value.copy(receiptJobId=status.jobId,
                        receiptText=submissionReceiptText(status,receiptAddedCount(status,matches.sumOf { it.items.size })))
                    val retained = next.allItems().mapNotNull { it.uri }.toSet()
                    withContext(Dispatchers.IO) { releaseImages(matches.flatMap { it.items }.mapNotNull { it.uri }.filterNot { it in retained }) }
                } else if (status.state == JobState.FAILED) {
                    // Ingest and analysis are separate. A failed analysis can have saved all or only some inputs.
                    val confirmed = withContext(Dispatchers.IO) {
                        confirmedSavedInputs(engine,sessionId,matches.flatMap { it.items },sameImage)
                    }
                    val next = state.copy(batches = state.batches.mapNotNull {
                        if (it !in matches) it
                        else it.copy(items=it.items.filterNot { item -> item in confirmed },failed=true)
                            .takeIf { batch -> batch.items.isNotEmpty() }
                    })
                    if(next!=state) saveIntake(next)
                    val retained=next.allItems().mapNotNull { it.uri }.toSet()
                    withContext(Dispatchers.IO) { releaseImages(confirmed.mapNotNull { it.uri }.filterNot { it in retained }) }
                }
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { intakeError() }
    }

    fun loadMaterialImage(material: MaterialInfo, citationBox: List<Double>? = null) {
        imageJob?.cancel()
        lineSelectionJob?.cancel()
        mutableUi.value = mutableUi.value.copy(
            previewMaterial = material, image = DataState(), originalText = DataState(), lines=DataState(),
        )
        imageJob = viewModelScope.launch {
            if (material.kind != "TEXT") {
                val result=withContext(Dispatchers.IO) { engine.getMaterialLines(material.materialId) }
                if(mutableUi.value.previewMaterial?.materialId!=material.materialId) return@launch
                mutableUi.value=mutableUi.value.copy(lines=when(result) {
                    is EngineResult.Ok -> if(result.data.materialId==material.materialId) DataState(UiStatus.READY,result.data) else DataState(UiStatus.ERROR,message="识别结果与材料不一致")
                    is EngineResult.Err -> DataState(UiStatus.ERROR,message=if(result.code=="E_NOT_FOUND") "尚无已保存的识别结果，请先核对材料。" else result.userFacingMessage())
                })
            } else mutableUi.value=mutableUi.value.copy(lines=DataState(UiStatus.EMPTY))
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
                engine.getAnchorImage(material.materialId, citationBox)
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

    fun selectMaterialLine(box: List<Double>?) {
        val material=mutableUi.value.previewMaterial ?: return
        if(material.kind=="TEXT" || box==null || box.size!=4 || box.any{!it.isFinite() || it !in 0.0..100.0} || box[2]<=box[0] || box[3]<=box[1]) return
        if (mutableUi.value.lines.value?.lines.orEmpty().none { it.box==box }) return
        lineSelectionJob?.cancel()
        mutableUi.value=mutableUi.value.copy(image=DataState(UiStatus.LOADING))
        lineSelectionJob=viewModelScope.launch {
            val result=withContext(Dispatchers.IO){engine.getAnchorImage(material.materialId,box)}
            if(mutableUi.value.previewMaterial?.materialId!=material.materialId) return@launch
            mutableUi.value=mutableUi.value.copy(image=when(result){
                is EngineResult.Ok -> DataState(UiStatus.READY,result.data)
                is EngineResult.Err -> DataState(UiStatus.ERROR,message=result.userFacingMessage())
            })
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
                intakeMutex.withLock {
                    val state = loadIntake()
                    val staged = withContext(Dispatchers.IO) { stageImages(uris) }
                    try {
                        saveIntake(state.copy(drafts = (state.drafts + staged.map {
                            SubmitItem(kind = "IMAGE", uri = it, trigger = trigger,
                                provenance = if (trigger == "USER_CAPTURE") "OBSERVED" else "SHARED")
                        }).distinct()))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        withContext(NonCancellable + Dispatchers.IO) { releaseImages(staged) }
                        throw e
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                mutableUi.value = mutableUi.value.copy(selectedSection = MaterialsSection.ADD)
                showInputError(when (e) {
                    is ImageIntakeException -> e.userMessage
                    is SecurityException -> "没有读取所选图片的权限，请重新授权或选择。"
                    else -> "图片无法暂存：请检查文件大小（每张不超过 20 MB）或剩余空间，再重新选择。"
                })
            } finally {
                mutableUi.value = mutableUi.value.copy(preparingImages = (mutableUi.value.preparingImages - 1).coerceAtLeast(0))
            }
        }
    }

    fun analyzeCaptured(sessionId: String) {
        if (activeSession.id.value != sessionId) return
        mutableUi.value = mutableUi.value.copy(selectedSection = MaterialsSection.ADD)
        submitItems(emptyList(), captured = true)
    }

    fun analyzePending() {
        mutableUi.value = mutableUi.value.copy(selectedSection = MaterialsSection.ADD)
        submitItems(emptyList(), captured = true, retryAll = true)
    }

    fun submitText(text: String, trigger: String = "USER_PASTE") {
        if (text.isBlank()) {
            mutableUi.value = mutableUi.value.copy(
                submission = DataState(UiStatus.ERROR, message = "请先粘贴文字"),
            )
            return
        }
        if (text.toByteArray(Charsets.UTF_8).size > 20 * 1024 * 1024) {
            showInputError("单份文字不能超过 20 MB，请分段提交。")
            return
        }
        submitItems(listOf(SubmitItem(kind = "TEXT", text = text, trigger = trigger, provenance = "USER_NOTE")))
    }

    fun updateTextDraft(text: String) {
        if (draftOwner != activeSession.id.value) return
        draftStore.write(draftOwner, text)
        mutableUi.value = mutableUi.value.copy(textDraft = text)
    }

    /** 商品页「补充材料」：用户说明直接落到该商品组，不再让分组器猜。 */
    fun submitGroupText(sessionId: String, groupKey: String, text: String) {
        if (activeSession.id.value != sessionId) {
            showInputError("交易已切换，请返回商品页重试。")
            return
        }
        val trimmed = text.trim()
        if (trimmed.isEmpty()) {
            showInputError("请先写要补充的内容")
            return
        }
        submitItems(listOf(SubmitItem(kind = "TEXT", text = trimmed, trigger = "USER_PASTE",
            provenance = "USER_NOTE", groupKey = groupKey)))
    }

    /** 商品页「补充材料」选图：先落到应用私有目录，再带上商品组提交。 */
    fun submitGroupImages(sessionId: String, groupKey: String, uris: List<String>) {
        if (uris.isEmpty()) return
        if (activeSession.id.value != sessionId) {
            showInputError("交易已切换，请返回商品页重试。")
            return
        }
        mutableUi.value = mutableUi.value.copy(preparingImages = mutableUi.value.preparingImages + 1)
        viewModelScope.launch {
            // 图片暂存期间 preparingImages > 0，submitItems 会拒绝提交；先归零再交。
            var preparing = true
            try {
                val staged = withContext(Dispatchers.IO) { stageImages(uris) }
                if (activeSession.id.value != sessionId) {
                    withContext(Dispatchers.IO) { releaseImages(staged) }
                    return@launch
                }
                mutableUi.value = mutableUi.value.copy(
                    preparingImages = (mutableUi.value.preparingImages - 1).coerceAtLeast(0),
                )
                preparing = false
                submitItems(staged.map {
                    SubmitItem(kind = "IMAGE", uri = it, trigger = "USER_CAPTURE",
                        provenance = "OBSERVED", groupKey = groupKey)
                })
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                showInputError("图片无法暂存：请检查文件大小（每张不超过 20 MB）或剩余空间，再重新选择。")
            } finally {
                if (preparing) {
                    mutableUi.value = mutableUi.value.copy(
                        preparingImages = (mutableUi.value.preparingImages - 1).coerceAtLeast(0),
                    )
                }
            }
        }
    }

    /** A share arriving before session creation must remain visible, not be discarded. */
    fun receiveSharedItems(items: List<SubmitItem>) {
        if (items.isEmpty()) return
        // An incoming share is not approval to attach it to whichever transaction
        // happened to be open (or send it to a configured model).
        mutableUi.value = mutableUi.value.copy(selectedSection = MaterialsSection.ADD,
            preparingImages = mutableUi.value.preparingImages + 1)
        viewModelScope.launch {
            try {
                intakeMutex.withLock {
                    val state = loadIntake()
                    saveIntake(state.copy(drafts = (state.drafts + items).distinct()))
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { intakeError(); showInputError("未能保存待提交内容，请重新分享。") }
            finally {
                mutableUi.value = mutableUi.value.copy(preparingImages = (mutableUi.value.preparingImages - 1).coerceAtLeast(0))
            }
        }
    }

    fun submitPendingShare() {
        if (mutableUi.value.preparingImages > 0 || !mutableUi.value.intakeReady || mutableUi.value.intakeError != null) return
        val sessionId = activeSession.id.value ?: return
        val state = intake ?: return
        if (state.retryable(sessionId).any { it.jobId != null || !it.failed } &&
            !mutableUi.value.taskRecoveryVerified) {
            mutableUi.value = mutableUi.value.copy(recoveryNotice = "请先刷新任务状态，再重试上次未确认的提交。")
            return
        }
        val items = state.visible(sessionId)
        if (items.isEmpty()) return
        mutableUi.value = mutableUi.value.copy(selectedSection = MaterialsSection.ADD)
        submitItems(items)
    }

    fun discardPendingItem(item: SubmitItem) {
        if (submitting() || mutableUi.value.preparingImages > 0 || !mutableUi.value.intakeReady ||
            mutableUi.value.intakeError != null || (mutableUi.value.uncertainSubmission && !mutableUi.value.taskRecoveryVerified)) return
        val sessionId = activeSession.id.value
        viewModelScope.launch {
            try {
                intakeMutex.withLock {
                    if (activeSession.id.value != sessionId || submitting()) return@withLock
                    val state = loadIntake()
                    if (item !in state.visible(sessionId)) return@withLock
                    val next = state.withoutVisibleItem(sessionId,item)
                    saveIntake(next)
                    val retained = next.allItems().mapNotNull { it.uri }.toSet()
                    withContext(Dispatchers.IO) { releaseImages(listOfNotNull(item.uri).filterNot { it in retained }) }
                }
            } catch(e: CancellationException) { throw e }
            catch(_: Exception) { intakeError() }
        }
    }

    fun discardPendingShare() {
        if (submitting() || mutableUi.value.preparingImages > 0) return
        val sessionId = activeSession.id.value
        if (mutableUi.value.uncertainSubmission && !mutableUi.value.taskRecoveryVerified) return
        viewModelScope.launch {
            try {
                intakeMutex.withLock {
                    val state = loadIntake()
                    val next = state.copy(drafts = emptyList(), batches = state.batches - state.retryable(sessionId).toSet())
                    val retained = next.allItems().mapNotNull { it.uri }.toSet()
                    saveIntake(next)
                    withContext(Dispatchers.IO) { releaseImages(state.visible(sessionId).mapNotNull { it.uri }.filterNot { it in retained }) }
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { intakeError() }
        }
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
        if (!ownsActiveState()) {
            showInputError("交易正在切换，请确认当前交易后再操作。")
            return
        }
        if (mutableUi.value.analysis.value?.ended == true) {
            showInputError("历史交易只读，不能新增或重新核对材料。")
            return
        }
        if (!mutableUi.value.taskRecoveryVerified || mutableUi.value.analysis.status != UiStatus.READY ||
            mutableUi.value.analysis.value?.phase == com.emptor.engine.api.AnalysisPhase.PROCESSING ||
            mutableUi.value.job?.status == UiStatus.ERROR) {
            showInputError("请先刷新处理进度，确认当前交易和任务状态，再提交或重新核对。")
            refreshVisible()
            return
        }
        if (!captured && (!mutableUi.value.intakeReady || mutableUi.value.intakeError != null ||
                    mutableUi.value.preparingImages > 0)) {
            showInputError("本机待提交记录尚未准备好，请重新读取后再提交。")
            return
        }
        if (submitting() || mutableUi.value.recoverableJob != null) {
            mutableUi.value = mutableUi.value.copy(recoveryNotice = "已有材料正在处理或等待恢复，请先确认任务状态。")
            if (captured) refreshMaterials()
            return
        }
        mutableUi.value = mutableUi.value.copy(submission = DataState(), job = null, receiptJobId=null, receiptText=null)
        submitJob = viewModelScope.launch {
            val batchId = UUID.randomUUID().toString()
            if (!captured) {
                try {
                    intakeMutex.withLock {
                        val state = loadIntake()
                        val retry = state.retryable(sessionId).filter { batch -> batch.items.all { it in items } }
                        saveIntake(state.copy(
                            drafts = state.drafts.filterNot { it in items },
                            batches = state.batches - retry.toSet() + IntakeBatch(batchId, sessionId, items),
                        ))
                    }
                    // Only clear the original transaction's exact submitted draft after durable staging.
                    items.filter { it.kind == "TEXT" }.mapNotNull { it.text }.forEach {
                        draftStore.clearIfEqual(sessionId, it)
                    }
                    if (activeSession.id.value == sessionId && draftOwner == sessionId)
                        mutableUi.value = mutableUi.value.copy(textDraft = draftStore.read(sessionId))
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) {
                    intakeError()
                    if (activeSession.id.value == sessionId) showInputError("待提交内容未能保存，尚未发送。")
                    return@launch
                }
            }
            when (val result = withContext(Dispatchers.IO) {
                if (retryAll) engine.retryAnalysis(sessionId)
                else if (captured) engine.analyzeCapturedMaterials(sessionId)
                else engine.submitMaterials(sessionId, items.map { it.copy(stageOnly = it.groupKey == null) })
            }) {
                is EngineResult.Ok -> {
                    if (result.data.isBlank()) {
                        if (activeSession.id.value == sessionId) mutableUi.value = mutableUi.value.copy(
                            submission = DataState(
                                UiStatus.ERROR,
                                message = "提交未返回任务编号，请核对材料是否被受理。",
                            ),
                        )
                        return@launch
                    }
                    if (!captured) {
                        try {
                            intakeMutex.withLock {
                                val state = loadIntake()
                                saveIntake(state.copy(batches = state.batches.map {
                                    if (it.localId == batchId) it.copy(jobId = result.data) else it
                                }))
                            }
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { intakeError() }
                    }
                    val pending = PendingJobRef(sessionId, result.data)
                    journal.savePendingJob(pending)
                    if (activeSession.id.value != sessionId) return@launch
                    mutableUi.value = mutableUi.value.copy(
                        submission = DataState(UiStatus.READY, result.data),
                        recoverableJob = pending,
                        recoveryNotice = null,
                    )
                    pollJob(sessionId, result.data)
                    refreshMaterials()
                    events.publish(FeatureEvent.MaterialsProcessed(sessionId))
                }
                is EngineResult.Err -> {
                    if (!captured) {
                        try {
                            intakeMutex.withLock {
                                val state = loadIntake()
                                saveIntake(state.copy(batches = state.batches.map {
                                    if (it.localId == batchId) it.copy(failed = true) else it
                                }))
                            }
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { intakeError() }
                    }
                    if (activeSession.id.value == sessionId) mutableUi.value = mutableUi.value.copy(
                        submission = DataState(UiStatus.ERROR, message = result.userFacingMessage()),
                    )
                }
            }
        }
    }

    fun retryPendingJob() {
        val job = mutableUi.value.recoverableJob ?: journal.pendingJob()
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
            // 任务可能跑十几分钟（多批模型调用 + 提示层外部搜索），
            // 不能在 3 分钟后自行放弃、把仍在跑的任务显示成失败。
            while (true) {
                if (activeSession.id.value != sessionId) return@launch
                when (val result = withContext(Dispatchers.IO) { engine.getJobStatus(jobId) }) {
                    is EngineResult.Err -> {
                        if (activeSession.id.value != sessionId) return@launch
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
                        val errorMessage = result.data.error?.let(::jobErrorMessage)
                        mutableUi.value = mutableUi.value.copy(
                            job = DataState(UiStatus.READY, result.data, errorMessage),
                        )
                        when (result.data.state) {
                            JobState.DONE -> {
                                finishInputs(sessionId, result.data)
                                journal.clearPendingJob(jobId)
                                mutableUi.value = mutableUi.value.copy(recoverableJob = null)
                                refreshMaterials()
                                mutableUi.value = mutableUi.value.copy(recentJobs =
                                    listOf(result.data) + mutableUi.value.recentJobs.filterNot { it.jobId == jobId })
                                events.publish(FeatureEvent.MaterialsProcessed(sessionId))
                                return@launch
                            }
                            JobState.FAILED -> {
                                finishInputs(sessionId, result.data)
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
            pendingStore: PendingMaterialStore = MemoryPendingMaterialStore(),
            pruneImages: (List<String>) -> Unit = {},
            draftStore: TransactionDraftStore = MemoryTransactionDraftStore(),
            sameImage: (String,String)->Boolean = { _,_ -> false },
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                require(modelClass.isAssignableFrom(MaterialsViewModel::class.java))
                return MaterialsViewModel(engine, activeSession, events, journal, stageImages, releaseImages, pendingStore, pruneImages, draftStore, sameImage) as T
            }
        }
    }
}
