package com.emptor.app.ui.dialogue

import androidx.compose.animation.AnimatedVisibility
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import android.widget.Toast
import android.content.ActivityNotFoundException
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import com.emptor.engine.api.AnchorImage
import com.emptor.app.ui.modelRoundLines
import com.emptor.app.ui.roundJobFor
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.launch
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.emptor.app.ui.DataState
import com.emptor.app.ui.userFacingMessage
import com.emptor.app.ui.analysisHeadline
import com.emptor.app.ui.savedMaterialLabel
import com.emptor.app.ui.UiStatus
import com.emptor.app.ui.components.*
import com.emptor.engine.api.AnalysisStatus
import com.emptor.engine.api.ConfirmPoint
import com.emptor.engine.api.JobStatus
import com.emptor.engine.api.AnalysisPhase
import com.emptor.engine.api.JobState
import com.emptor.engine.api.MaterialInfo
import com.emptor.app.ui.theme.severityLabel
import com.emptor.app.EmptorApplication
import com.emptor.engine.api.EngineResult
import com.emptor.engine.api.Intent
import com.emptor.engine.api.SessionChatMessage
import com.emptor.engine.api.SessionChatRole
import com.emptor.engine.api.BuyerTarget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext

/** Read-only presentation data assembled by the app shell, not cross-feature ViewModels. */
internal data class DialogueIntake(
    val materials: DataState<List<MaterialInfo>> = DataState(UiStatus.EMPTY),
    val analysis: DataState<AnalysisStatus> = DataState(UiStatus.EMPTY),
    val submission: DataState<String>? = null,
    val job: DataState<JobStatus>? = null,
    val pendingShareCount: Int = 0,
    val textDraft: String = "",
    val intakeReady: Boolean = false,
    val intakeError: String? = null,
    val preparingImages: Int = 0,
    val uncertainSubmission: Boolean = false,
    val recoveryNotice: String? = null,
    val taskRecoveryVerified: Boolean = false,
    val recoverableJob: Boolean = false,
    val receiptText: String? = null,
)
internal data class DialogueReview(
    val analysis: DataState<AnalysisStatus>,
    val points: DataState<List<ConfirmPoint>>,
    val leads: DataState<List<com.emptor.engine.api.UnverifiedLead>> = DataState(UiStatus.EMPTY),
)

/** Display chronology, not inferred speaker attribution or generated conversation turns. */
internal fun orderedDialogueMaterials(rows: List<MaterialInfo>) =
    rows.filter { it.state != "DELETED" }.sortedWith(compareBy<MaterialInfo> { it.seq }.thenBy { it.capturedAt })

internal fun canSubmitDialogue(ended: Boolean, sessionId: String?, state: DialogueIntake): Boolean =
    !ended && !sessionId.isNullOrBlank() && state.textDraft.isNotBlank() && state.intakeReady &&
        state.intakeError == null && state.preparingImages == 0 && !state.uncertainSubmission &&
        state.taskRecoveryVerified && !state.recoverableJob && state.job?.status !in listOf(UiStatus.LOADING, UiStatus.ERROR) &&
        state.analysis.status == UiStatus.READY &&
        state.submission?.status != UiStatus.LOADING &&
        state.job?.value?.state !in listOf(JobState.QUEUED, JobState.RUNNING) &&
        state.analysis.value?.ended != true && state.analysis.value?.phase != AnalysisPhase.PROCESSING

/** The display status is a projection of the actual backend state, never a chat reply. */
internal fun dialogueStatus(intake: DialogueIntake, review: DialogueReview): String? {
    if (intake.submission?.status == UiStatus.ERROR) return "提交未成功"
    if (intake.submission?.status == UiStatus.LOADING) return "正在提交材料"
    val analysis = if (intake.analysis.status == UiStatus.EMPTY) review.analysis else intake.analysis
    return analysisHeadline(analysis,intake.job)

}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TradeDialogueScreen(
    sessionId: String?,
    title: String,
    ended: Boolean,
    intake: DialogueIntake,
    review: DialogueReview,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onDraft: (String) -> Unit,
    onSubmit: (String) -> Unit,
    onAttach: () -> Unit,
    onPrepareImages: (List<String>) -> Unit,
    onCapture: () -> Unit,
    onResumeTask: () -> Unit,
    onReloadIntake: () -> Unit,
    onOpenMaterial: (MaterialInfo) -> Unit,
    onPoint: (String) -> Unit,
    onProgress: () -> Unit,
    onRetryAnalysis: () -> Unit,
    onCopySuggestion: (String) -> Unit,
    onModelSettings: () -> Unit,
    readText: suspend (String, String) -> DataState<String>,
    readImage: suspend (String, String) -> DataState<AnchorImage>,
    summary: String = "设置预算和必要条件",
    initialIntent: Intent? = null,
    buyerTarget: String = com.emptor.engine.api.BuyerTarget.SELF,
    onCard: (com.emptor.app.entry.CardKind) -> Unit = {},
    onOpenLeadAnchor: (com.emptor.engine.api.Anchor) -> Unit = {},
    onIntentUpdated: (Intent) -> Unit = {},
) {
    val context = LocalContext.current
    val app = remember(context) { context.applicationContext as? EmptorApplication }
    val rows = orderedDialogueMaterials(intake.materials.value.orEmpty())
    val listState = rememberLazyListState()
    val chatMessages = remember(sessionId) { mutableStateListOf<SessionChatMessage>() }
    var chatLoading by remember(sessionId) { mutableStateOf(false) }
    var chatSending by remember(sessionId) { mutableStateOf(false) }
    var chatError by remember(sessionId) { mutableStateOf<String?>(null) }
    var chatIntent by remember(sessionId) { mutableStateOf<Intent?>(null) }
    var readyForCapture by remember(sessionId) { mutableStateOf(false) }
    var pasteMaterial by remember(sessionId) { mutableStateOf(false) }
    val chatScope = rememberCoroutineScope()
    val pending = review.points.value.orEmpty().filter { it.status == "PENDING" && it.sessionId == sessionId }
    val phase = intake.analysis.value?.phase ?: review.analysis.value?.phase
    val job = intake.job?.value ?: intake.analysis.value?.latestJob ?: review.analysis.value?.latestJob
    val roundAnalysis = if (intake.analysis.status == UiStatus.EMPTY) review.analysis else intake.analysis
    val roundJob = roundJobFor(roundAnalysis, intake.job?.value)
    val status = dialogueStatus(intake,review)
    val focus = LocalFocusManager.current
    val scrollScope = rememberCoroutineScope()
    var previousCount by rememberSaveable(sessionId) { mutableIntStateOf(-1) }
    var followingLatest by rememberSaveable(sessionId) { mutableStateOf(true) }
    var attachmentOpen by remember(sessionId) { mutableStateOf(false) }
    val attachmentSheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var attachmentDispatching by remember(sessionId) { mutableStateOf(false) }
    fun dispatchAttachment(action:()->Unit) {
        if(attachmentDispatching || !attachmentOpen) return
        attachmentDispatching=true
        scrollScope.launch {
            try { attachmentSheet.hide() } finally { attachmentOpen=false; attachmentDispatching=false }
            action()
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) onPrepareImages(uris.map { it.toString() })
    }
    LaunchedEffect(app, sessionId) {
        chatMessages.clear()
        chatError = null
        chatIntent = null
        readyForCapture = false
        if (app == null || sessionId.isNullOrBlank()) return@LaunchedEffect
        chatLoading = true
        try {
            when (val result = withContext(Dispatchers.IO) { app.engine.listSessionChatHistory(sessionId) }) {
                is EngineResult.Ok -> chatMessages.addAll(result.data)
                is EngineResult.Err -> chatError = result.userFacingMessage()
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            chatError = error.message ?: "暂时无法恢复本会话对话。"
        } finally {
            chatLoading = false
        }
    }

    fun sendSessionMessage(text: String) {
        val id = sessionId ?: return
        val engineApp = app ?: return
        val message = text.trim()
        if (message.isEmpty() || chatSending || ended) return
        chatSending = true
        chatError = null
        chatMessages.add(
            SessionChatMessage(
                msgId = "pending-${System.nanoTime()}",
                sessionId = id,
                role = SessionChatRole.USER,
                text = message,
                createdAt = System.currentTimeMillis(),
            ),
        )
        onDraft("")
        chatScope.launch {
            try {
                when (val result = withContext(Dispatchers.IO) {
                    engineApp.engine.sendSessionChat(id, message, buyerTarget)
                }) {
                    is EngineResult.Ok -> {
                        result.data.updatedIntent?.let {
                            chatIntent = it
                            onIntentUpdated(it)
                        }
                        readyForCapture = result.data.readyForCapture
                        val history = withContext(Dispatchers.IO) {
                            engineApp.engine.listSessionChatHistory(id)
                        }
                        chatMessages.clear()
                        if (history is EngineResult.Ok) chatMessages.addAll(history.data)
                    }
                    is EngineResult.Err -> {
                        chatError = result.userFacingMessage()
                        val history = withContext(Dispatchers.IO) {
                            engineApp.engine.listSessionChatHistory(id)
                        }
                        chatMessages.clear()
                        if (history is EngineResult.Ok) chatMessages.addAll(history.data)
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                chatError = error.message ?: "消息发送失败，请稍后重试。"
            } finally {
                chatSending = false
            }
        }
    }
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress to listState.canScrollForward }.collect { (scrolling, canForward) ->
            if (scrolling) followingLatest = !canForward
        }
    }
    val latestKey = rows.lastOrNull()?.materialId
    LaunchedEffect(latestKey, rows.size, pending.size, chatMessages.size) {
        val count = rows.size + pending.size + chatMessages.size
        if (previousCount >= 0 && count > previousCount && followingLatest) {
            withFrameNanos { }
            val last = listState.layoutInfo.totalItemsCount - 1
            if (last >= 0) listState.animateScrollToItem(last)
            followingLatest = true
        }
        previousCount = count
    }
    if (attachmentOpen && !ended) ModalBottomSheet(sheetState=attachmentSheet,onDismissRequest = { if(!attachmentDispatching) attachmentOpen = false }) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal=20.dp, vertical=12.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Box(Modifier.weight(1f)){CalmSection("添加材料")}
                TextButton(onClick={if(!attachmentDispatching) attachmentOpen=false}){Text("关闭")}
            }
            ArtActionCard("从相册选择", "选择截图或图片，先暂存后确认提交", EvidenceMotif.ARCHIVE) {
                dispatchAttachment { try { picker.launch(arrayOf("image/*")) } catch(_:ActivityNotFoundException) {
                    Toast.makeText(context,"没有可用的图片选择器，请从其他应用分享图片。",Toast.LENGTH_LONG).show()
                } catch(_:SecurityException) { Toast.makeText(context,"图片选择器权限受限，请尝试从其他应用分享。",Toast.LENGTH_LONG).show() } }
            }
            CalmRow("读取应用页面", "进入页面采集", { dispatchAttachment(onCapture) }, leading="◎")
            CalmRow("待提交记录", "逐项查看、移除或确认提交", { dispatchAttachment(onAttach) }, leading="▤")
            CalmRow("粘贴原文材料", "把商家说明作为材料提交并保留出处", {
                dispatchAttachment { pasteMaterial = true }
            }, leading="¶")
            if(attachmentDispatching) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically) {
            TextButton(onClick=onBack,modifier=Modifier.glass()) { Text("返回") }
            Text(title,Modifier.weight(1f).padding(horizontal=12.dp),maxLines=1,overflow=TextOverflow.Ellipsis,fontWeight=FontWeight.Bold)
            RefreshIcon(onRefresh)
        }
        val liveIntent = chatIntent ?: initialIntent
        val liveSummary = liveIntent?.let { intent ->
            listOfNotNull(
                intent.budgetMinor?.let { "预算 ≤ ${intent.currency} ${java.math.BigDecimal.valueOf(it, 2).stripTrailingZeros().toPlainString()}" },
                intent.purpose.takeIf { it.isNotBlank() },
                intent.requiredConditions.joinToString(" · ").takeIf { it.isNotBlank() },
            ).joinToString(" · ")
        }.orEmpty().ifBlank { summary }
        if(!ended) TextButton(onClick={onCard(com.emptor.app.entry.CardKind.requirement_bar)},
            modifier=Modifier.padding(horizontal=16.dp).fillMaxWidth().glass()) { Text("$liveSummary    编辑 ›",maxLines=2,overflow=TextOverflow.Ellipsis) }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(),state=listState,
            contentPadding=PaddingValues(horizontal=20.dp,vertical=14.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            if (chatMessages.isEmpty() && chatLoading) item(key = "chat-loading") {
                CalmMeta("正在恢复本会话对话…")
            }
            items(chatMessages, key = { "chat-${it.msgId}" }) { message ->
                val fromUser = message.role == SessionChatRole.USER
                Box(
                    Modifier.fillMaxWidth(),
                    contentAlignment = if (fromUser) Alignment.CenterEnd else Alignment.CenterStart,
                ) {
                    Text(
                        message.text,
                        Modifier
                            .fillMaxWidth(if (fromUser) 0.88f else 1f)
                            .background(
                                if (fromUser) Color(0xFFF3F3F4) else Color.Transparent,
                                RoundedCornerShape(18.dp),
                            )
                            .padding(horizontal = if (fromUser) 14.dp else 2.dp, vertical = 11.dp),
                        color = Color(0xFF202020),
                        style = MaterialTheme.typography.bodyLarge,
                        lineHeight = 25.sp,
                    )
                }
            }
            if (chatSending) item(key = "chat-typing") {
                CalmMeta("正在整理需求…")
            }
            chatError?.let { error -> item(key = "chat-error") { CalmNote("消息未完成", error) } }
            val captureReady = readyForCapture || (liveIntent?.budgetMinor != null && liveIntent.requiredConditions.isNotEmpty())
            if (captureReady && !ended) item(key = "chat-capture-ready") {
                TextButton(onClick = onCapture, modifier = Modifier.fillMaxWidth().glass()) {
                    Text("需求已较明确 · 去开启自动采集 ›")
                }
            }
            item {
                if(rows.isNotEmpty()) CalmMeta("本会话材料 · 核对结果与原文依据")
            }
            when (intake.materials.status) {
                UiStatus.LOADING -> if (rows.isEmpty()) item { CircularProgressIndicator(Modifier.size(24.dp)) }
                UiStatus.ERROR -> item { CalmNote("材料读取失败",intake.materials.message ?: "请刷新后重试") }
                else -> if (rows.isEmpty()) item {
                    Column(Modifier.fillMaxWidth().padding(vertical=48.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                        androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(com.emptor.app.R.drawable.emptor_logo),"交易有据",Modifier.size(84.dp))
                        Text("今天想买什么？",style=MaterialTheme.typography.headlineMedium)
                    }
                }
            }
            items(rows,key={ "material-" + it.materialId }) { material ->
                MaterialCard(material,sessionId,{ onOpenMaterial(material) },readText,readImage)

            }
            item {
                AnimatedVisibility(status != null) {
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp,16.dp,16.dp,4.dp))
                        .border(1.dp,EditPalette.Outline,RoundedCornerShape(16.dp,16.dp,16.dp,4.dp)).padding(14.dp),
                        verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        Text(status.orEmpty(),fontWeight=FontWeight.SemiBold,color=EditPalette.Ink,modifier=Modifier.semantics { liveRegion=LiveRegionMode.Polite })
                        intake.submission?.message?.let { CalmMeta(it) }
                        intake.job?.message?.let { CalmMeta(it) }
                        // 进度条只由下文的 AnalysisProgress 画一条，这里不再叠第二条
                        if (!ended) {
                            roundJob?.let { round ->
                                modelRoundLines(round).forEach { CalmMeta(it) }
                                round.notices.distinct().forEach { CalmMeta("核对提示：$it") }
                            }
                        }
                        if(phase == AnalysisPhase.MODEL_REQUIRED || job?.state==JobState.FAILED) TextButton(onClick=onModelSettings) { Text("检查模型设置") }
                        (intake.receiptText ?: com.emptor.app.domain.submissionReceiptText(job,null))?.let { CalmMeta(it) }
                        AnalysisProgress(intake.analysis,job)
                        TextButton(onClick=onProgress) { Text("查看任务进度") }
                        if (intake.recoverableJob && intake.job?.status == UiStatus.ERROR) TextButton(onClick=onResumeTask) { Text("恢复任务查询") }
                        if (!ended && intake.taskRecoveryVerified && !intake.recoverableJob &&
                            intake.job?.status !in listOf(UiStatus.LOADING, UiStatus.ERROR) && intake.analysis.status==UiStatus.READY && (phase == AnalysisPhase.INCOMPLETE || phase==AnalysisPhase.MODEL_REQUIRED) &&
                            rows.isNotEmpty()) TextButton(onClick=onRetryAnalysis) { Text("重新核对已保存材料") }
                    }
                }
            }
            if(!ended && sessionId!=null && rows.isNotEmpty()) item(key="chat-cards") {
                OutputCards(sessionId,rows,onOpenMaterial,onCopySuggestion,onCard,buyerTarget)
            }
            item { UnverifiedLeadsSection(sessionId, review.leads, onOpenLeadAnchor, onRefresh) }
            if(review.points.status==UiStatus.ERROR) item { CalmNote("确认点读取失败",review.points.message ?: "请刷新") }
            if(pending.isNotEmpty()) {
                item { CalmSection("待确认事项", "${pending.size} 件") }
                items(pending,key={"point-"+it.pointId}) { point ->
                    var expanded by rememberSaveable(point.pointId) { mutableStateOf(false) }
                    Column(Modifier.fillMaxWidth().border(1.dp,EditPalette.Outline,RoundedCornerShape(16.dp)).padding(14.dp),
                        verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        CalmMeta(if (point.scope == "UNGROUPED") "${severityLabel(point.severity)} · 未归类，跨商品需复核" else severityLabel(point.severity))
                        Text(point.title,color=EditPalette.Ink,fontWeight=FontWeight.SemiBold)
                        if(point.suggestion.isNotBlank()) {
                            SelectionContainer { Text(point.suggestion,color=EditPalette.Ink,maxLines=if(expanded) Int.MAX_VALUE else 3,overflow=TextOverflow.Ellipsis) }
                            TextButton(onClick={expanded=!expanded}) { Text(if(expanded) "收起建议" else "展开建议") }
                        }
                        TextButton(onClick={onPoint(point.pointId)}) { Text("查看确认点及原文依据") }
                        if (point.suggestion.isNotBlank()) TextButton(onClick={onCopySuggestion(point.suggestion)}) { Text("复制问法") }
                    }
                }
            }
        }
        if (listState.canScrollForward) {
            TextButton(onClick = { scrollScope.launch { val last = listState.layoutInfo.totalItemsCount - 1; if (last >= 0) listState.animateScrollToItem(last); followingLatest = true } },
                modifier = Modifier.align(Alignment.End).heightIn(min=48.dp)) { Text("查看最新内容 ↓") }
        }
        HorizontalDivider(color=EditPalette.Outline)
        if(ended || intake.analysis.value?.ended==true) {
            Box(Modifier.fillMaxWidth().padding(20.dp)) { CalmMeta("历史交易 · 只读") }
        } else {
            Column(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=10.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                if(intake.pendingShareCount > 0 || intake.uncertainSubmission) {
                    TextButton(onClick=onAttach) { Text(if(intake.pendingShareCount > 0) "待提交材料 · ${intake.pendingShareCount} 份" else "查看待提交材料") }
                }
                if (intake.preparingImages > 0) CalmMeta("正在暂存图片…")
                if(intake.intakeError!=null) {
                    CalmMeta(intake.intakeError)
                    TextButton(onClick=onReloadIntake) { Text("重新读取本机记录") }
                }
                intake.recoveryNotice?.let { CalmMeta(it) }
                if(intake.uncertainSubmission) CalmMeta("有未确认受理的材料，请先查看待提交记录。")
                else if(!intake.taskRecoveryVerified || intake.analysis.status != UiStatus.READY) {
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        CalmMeta("正在确认任务状态")
                        TextButton(onClick=onRefresh) { Text("重新读取") }
                    }
                }
                TextButton(onClick=onCapture) { Text("自动采集与应用选择 ›") }
                if (pasteMaterial) {
                    TextButton(onClick = { pasteMaterial = false }) { Text("返回需求对话") }
                }
                Composer(
                    text = intake.textDraft,
                    change = onDraft,
                    add = { focus.clearFocus(); attachmentOpen = true },
                    enabled = if (pasteMaterial) canSubmitDialogue(ended, sessionId, intake)
                        else !ended && !sessionId.isNullOrBlank() && intake.textDraft.isNotBlank() && !chatSending && !chatLoading,
                    send = {
                        focus.clearFocus()
                        if (pasteMaterial) {
                            onSubmit(intake.textDraft)
                            pasteMaterial = false
                        } else {
                            sendSessionMessage(intake.textDraft)
                        }
                    },
                    hint = if (pasteMaterial) "粘贴商家原文材料…" else "补充预算、偏好或问题",
                )
                if (chatLoading) CalmMeta("正在恢复专属会话")
                if(intake.submission?.status==UiStatus.LOADING || job?.state in listOf(JobState.QUEUED,JobState.RUNNING)) CalmMeta("处理中，请稍候。")
            }
        }
    }
}
