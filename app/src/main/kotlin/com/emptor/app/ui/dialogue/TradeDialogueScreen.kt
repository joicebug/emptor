@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.emptor.app.ui.dialogue

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import android.widget.Toast
import android.content.ActivityNotFoundException
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import com.emptor.engine.api.AnchorImage
import com.emptor.app.ui.modelRoundLines
import com.emptor.app.ui.roundJobFor
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.AnnotatedString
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
import com.emptor.engine.api.ReferenceModelHint
import com.emptor.app.ui.theme.Mono
import com.emptor.app.ui.theme.severityColor
import com.emptor.app.ui.theme.severityLabel
import com.emptor.app.EmptorApplication
import com.emptor.engine.api.EngineResult
import com.emptor.engine.api.Intent
import com.emptor.engine.api.SessionChatMessage
import com.emptor.engine.api.SessionChatRole
import com.emptor.engine.api.BuyerTarget
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext

/** An earlier identical sentence does not acknowledge this attempt. */
internal fun containsSubmittedTurn(history: List<SessionChatMessage>, previousId: String?, text: String): Boolean {
    val start = if (previousId == null) 0 else history.indexOfLast { it.msgId == previousId } + 1
    return history.drop(start).any { it.role == SessionChatRole.USER && it.text == text }
}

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
    onOpenCitation: (MaterialInfo, List<Double>?, String?) -> Unit,
    onPoint: (String) -> Unit,
    onProgress: () -> Unit,
    onRetryAnalysis: () -> Unit,
    onCopySuggestion: (String) -> Unit,
    onModelSettings: () -> Unit,
    readText: suspend (String, String) -> DataState<String>,
    readImage: suspend (String, String) -> DataState<AnchorImage>,
    initialIntent: Intent?,
    intentLoading: Boolean,
    intentError: String?,
    retryIntent: () -> Unit,
    onCard: (com.emptor.app.entry.CardKind) -> Unit = {},
    onOpenLeadAnchor: (com.emptor.engine.api.Anchor) -> Unit = {},
    onIntentUpdated: (Intent) -> Unit = {},
) {
    val context = LocalContext.current
    val app = remember(context) { context.applicationContext as? EmptorApplication }
    val rows = orderedDialogueMaterials(intake.materials.value.orEmpty())
    val listState = rememberLazyListState()
    val parameters = com.emptor.app.ui.products.LocalParameters.current?.takeIf { it.sessionId == sessionId }
    val chatMessages = remember(sessionId) { mutableStateListOf<SessionChatMessage>() }
    var chatLoading by remember(sessionId) { mutableStateOf(true) }
    var chatSending by remember(sessionId) { mutableStateOf(false) }
    var chatError by remember(sessionId) { mutableStateOf<String?>(null) }
    val intentReady = !intentLoading && intentError == null
    val buyerTarget = if (initialIntent?.usePersonalHistory == true) BuyerTarget.SELF else BuyerTarget.OTHER
    var readyForCapture by rememberSaveable(sessionId) { mutableStateOf(false) }
    var pasteMaterial by rememberSaveable(sessionId) { mutableStateOf(false) }
    var chatDraft by rememberSaveable(sessionId) { mutableStateOf("") }
    var pendingText by rememberSaveable(sessionId) { mutableStateOf<String?>(null) }
    var previousMessageId by rememberSaveable(sessionId) { mutableStateOf<String?>(null) }
    var recoveredDraft by rememberSaveable(sessionId) { mutableStateOf<String?>(null) }
    var historyError by remember(sessionId) { mutableStateOf<String?>(null) }
    var retryHistory by remember(sessionId) { mutableIntStateOf(0) }
    var followReply by remember(sessionId) { mutableStateOf(false) }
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
    suspend fun reloadHistory(id: String) {
        val engine = app?.engine ?: return
        try {
            when (val result = withContext(Dispatchers.IO) { engine.listSessionChatHistory(id) }) {
                is EngineResult.Err -> historyError = result.userFacingMessage()
                is EngineResult.Ok -> {
                    val history = result.data
                    pendingText?.let { text ->
                        if (!containsSubmittedTurn(history, previousMessageId, text)) {
                            if (chatDraft.isBlank()) chatDraft = text else recoveredDraft = text
                        }
                        pendingText = null
                    }
                    chatMessages.clear()
                    chatMessages.addAll(history)
                    historyError = null
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            historyError = error.message ?: "暂时无法读取对话记录"
        }
    }
    LaunchedEffect(app, sessionId, retryHistory) {
        if (sessionId.isNullOrBlank()) return@LaunchedEffect
        chatLoading = true
        try { reloadHistory(sessionId) } finally { chatLoading = false }
    }

    fun sendSessionMessage(text: String) {
        val id = sessionId ?: return
        val engine = app?.engine ?: return
        val message = text.trim()
        if (message.isEmpty() || chatSending || ended || !intentReady || historyError != null) return
        parameters?.receive(message)
        chatSending = true
        chatError = null
        readyForCapture = false
        followReply = true
        previousMessageId = chatMessages.lastOrNull()?.msgId
        pendingText = message
        chatDraft = ""
        chatMessages.add(SessionChatMessage("pending-${System.nanoTime()}", id, SessionChatRole.USER, message))
        chatScope.launch {
            try {
                val result = withContext(Dispatchers.IO) { engine.sendSessionChat(id, message, buyerTarget) }
                when (result) {
                    is EngineResult.Ok -> {
                        pendingText = null
                        chatMessages.add(result.data.message)
                        result.data.updatedIntent?.let {
                            onIntentUpdated(it)
                            parameters?.syncFromIntent(it)
                        }
                        readyForCapture = result.data.readyForCapture
                    }
                    is EngineResult.Err -> chatError = result.userFacingMessage()
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                chatError = error.message ?: "消息发送失败"
            }
            try { reloadHistory(id) } finally { chatSending = false }
        }
    }
    val dragging by listState.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(dragging) {
        if (dragging) {
            followReply = false
            followingLatest = false
        } else followingLatest = !listState.canScrollForward
    }
    LaunchedEffect(chatMessages.lastOrNull()?.msgId, chatSending) {
        if (!followReply || chatMessages.isEmpty()) return@LaunchedEffect
        withFrameNanos { }
        if (followReply) listState.animateScrollToItem(chatMessages.lastIndex)
        if (!chatSending) followReply = false
    }
    LaunchedEffect(rows.lastOrNull()?.materialId, rows.size, pending.size) {
        val count = rows.size + pending.size
        if (previousCount >= 0 && count > previousCount && followingLatest && !chatSending) {
            withFrameNanos { }
            val last = listState.layoutInfo.totalItemsCount - 1
            if (last >= 0) listState.animateScrollToItem(last)
        }
        previousCount = count
    }
    var details by rememberSaveable(sessionId) { mutableStateOf(false) }
    var showRawMaterials by rememberSaveable(sessionId) { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    var showRefs by rememberSaveable(sessionId) { mutableStateOf(true) }
    var elderMode by rememberSaveable(sessionId) { mutableStateOf(false) }
    var liveBudgetMinor by rememberSaveable(sessionId, initialIntent?.budgetMinor) {
        mutableStateOf(initialIntent?.budgetMinor)
    }
    var budgetDirty by remember(sessionId, initialIntent?.budgetMinor) { mutableStateOf(false) }
    LaunchedEffect(sessionId, initialIntent?.requiredConditions, parameters) {
        if (initialIntent != null) parameters?.syncFromIntent(initialIntent)
    }
    // 两阶段滑块：0 = ① 需求对话，1 = ② 有据终审（有实采材料且无聊天时默认落在有据终审）
    var stageTab by rememberSaveable(sessionId) { mutableIntStateOf(if (rows.isNotEmpty() && chatMessages.isEmpty()) 1 else 0) }
    LaunchedEffect(stageTab) {
        listState.scrollToItem(0)
    }
    val effectiveBuyerTarget = if (elderMode) BuyerTarget.OTHER else buyerTarget
    val clipboard = LocalClipboardManager.current
    LaunchedEffect(parameters?.question) {
        val question = parameters?.question ?: return@LaunchedEffect
        if (chatDraft.isNotBlank() && chatDraft != question) recoveredDraft = chatDraft
        pasteMaterial = false
        stageTab = 0
        chatDraft = question
        parameters.question = null
    }
    val latestKeywords = remember(chatMessages.size, chatMessages.lastOrNull()?.msgId) {
        chatMessages.lastOrNull { it.searchKeywords.isNotEmpty() }?.searchKeywords.orEmpty()
    }
    val latestRefs = remember(chatMessages.size, chatMessages.lastOrNull()?.msgId) {
        chatMessages.lastOrNull { it.referenceModels.isNotEmpty() }?.referenceModels.orEmpty()
    }
    val edit = { onCard(com.emptor.app.entry.CardKind.requirement_bar) }
    if (attachmentOpen && !ended) ModalBottomSheet(containerColor=Mono.White,sheetState=attachmentSheet,onDismissRequest = { if(!attachmentDispatching) attachmentOpen = false }) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal=20.dp, vertical=12.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Box(Modifier.weight(1f)){CalmSection("添加材料")}
                TextButton(onClick={if(!attachmentDispatching) attachmentOpen=false}){Text("关闭")}
            }
            CalmRow("自动采集与应用选择", "读取应用页面", { dispatchAttachment(onCapture) }, leading="◎")
            ArtActionCard("从相册选择", "选择截图或图片，先暂存后确认提交", EvidenceMotif.ARCHIVE) {
                dispatchAttachment { try { picker.launch(arrayOf("image/*")) } catch(_:ActivityNotFoundException) {
                    Toast.makeText(context,"没有可用的图片选择器，请从其他应用分享图片。",Toast.LENGTH_LONG).show()
                } catch(_:SecurityException) { Toast.makeText(context,"图片选择器权限受限，请尝试从其他应用分享。",Toast.LENGTH_LONG).show() } }
            }
            CalmRow("待提交记录", "逐项查看、移除或确认提交", { dispatchAttachment(onAttach) }, leading="▤")
            CalmRow("粘贴原文材料", "把商家说明作为材料提交并保留出处", {
                dispatchAttachment { pasteMaterial = true }
            }, leading="▤")
            if(attachmentDispatching) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }
    Column(Modifier.fillMaxSize().background(Mono.sky)) {
        val cleanTitle = remember(title, parameters?.data?.products) {
            val cleaned = cleanMaterialLabel(title, "")
            val isDummy = cleaned.isBlank() || Regex("""(?i)^(?:p\d{1,3}test|test[\w-]*|未命名.*)$""").matches(cleaned)
            if (!isDummy) cleaned else parameters?.data?.products?.firstOrNull()?.title?.take(16) ?: "商品会话"
        }
        val isolated = buyerTarget == BuyerTarget.OTHER || elderMode
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            GlassCircleIcon(Mark.Back, "返回", Mono.Black, size = 38.dp, click = onBack)
            Text(
                cleanTitle,
                Modifier.weight(1f).clickable(enabled = intentReady && !ended, onClick = edit),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontWeight = FontWeight.Bold,
                fontSize = if (elderMode) 18.sp else 16.sp,
                color = Mono.Black,
            )
            // 1:1 对齐样板屏 01 右上角单一胶囊：本人 ↔ 替爸妈（大字护眼 + 隔离记忆）
            Row(
                Modifier
                    .then(
                        if (elderMode) Modifier.clip(CircleShape).background(Mono.ClayTint)
                        else Modifier.ceramicPill(50),
                    )
                    .pressBounce { elderMode = !elderMode }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                LineIcon(Mark.User, if (isolated) Mono.Clay else Mono.Black, iconSize = 13.dp)
                Text(
                    when {
                        elderMode -> "替爸妈 · 隔离"
                        buyerTarget == BuyerTarget.OTHER -> "替他人"
                        else -> "本人"
                    },
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isolated) Mono.Clay else Mono.Black,
                )
            }
            Box {
                GlassCircleIcon(Mark.More, "更多操作", Mono.Black, size = 38.dp) { more = true }
                DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                    if (!ended) DropdownMenuItem(text = { Text("自动采集页面") }, onClick = { more = false; onCapture() })
                    if (!ended && intentReady) DropdownMenuItem(text = { Text("交易条件与预算") }, onClick = { more = false; edit() })
                    DropdownMenuItem(text = { Text("核对进度") }, onClick = { more = false; onProgress() })
                    DropdownMenuItem(text = { Text("刷新") }, onClick = { more = false; onRefresh() })
                }
            }
        }
        // 两阶段液态弹性滑块：① 需求对话 ↔ ② 有据终审（分屏内容完全不同，切换立见分明）
        val stageLabels = listOf(
            "① 需求对话",
            if (rows.isNotEmpty() || pending.isNotEmpty()) "② 有据终审 · ${rows.size}" else "② 有据终审",
        )
        BoxWithConstraints(
            Modifier
                .padding(horizontal = 16.dp, vertical = 4.dp)
                .fillMaxWidth()
                .glass(50)
                .padding(4.dp),
        ) {
            val halfWidth = maxWidth / 2
            val slideX by androidx.compose.animation.core.animateDpAsState(
                targetValue = if (stageTab == 0) 0.dp else halfWidth,
                animationSpec = androidx.compose.animation.core.spring(dampingRatio = 0.84f, stiffness = 265f),
                label = "stage-slide",
            )
            Box(
                Modifier
                    .offset(x = slideX)
                    .width(halfWidth)
                    .height(34.dp)
                    .clip(CircleShape)
                    .background(Mono.Pine),
            )
            Row(Modifier.fillMaxWidth()) {
                stageLabels.forEachIndexed { idx, label ->
                    val selected = stageTab == idx
                    val textColor = key(Mono.night) {
                        val c by androidx.compose.animation.animateColorAsState(
                            targetValue = if (selected) Mono.OnPine else Mono.Muted,
                            animationSpec = androidx.compose.animation.core.tween(220),
                            label = "stage-color-$idx",
                        )
                        c
                    }
                    Box(
                        Modifier
                            .weight(1f)
                            .height(34.dp)
                            .clip(CircleShape)
                            .pressBounce(pressedScale = 0.96f) { stageTab = idx },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            label,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = textColor,
                        )
                    }
                }
            }
        }
        val spokenRisk = remember(pending, cleanTitle) {
            if (pending.isEmpty()) "关于「$cleanTitle」，当前没有必须追问的风险缺项，核对价格和规格无误即可。"
            else buildString {
                append("为您朗读「$cleanTitle」的 ${pending.size} 条必问提醒：")
                pending.take(3).forEachIndexed { idx, p ->
                    append("第 ${idx + 1} 条，${displayMaterialText(p.title)}。")
                    if (p.suggestion.isNotBlank()) append("可以这样问客服：${displayMaterialText(p.suggestion)}。")
                }
            }
        }
        ElderCareVoiceBar(
            visible = elderMode,
            spokenSummary = spokenRisk,
            onExit = { elderMode = false },
        )
        if (!ended && intentError != null) {
            TextButton(onClick = retryIntent, modifier = Modifier.padding(horizontal = 16.dp)) {
                Text("需求读取失败，点击重试", fontSize = 12.sp)
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            Modifier.fillMaxHeight().fillMaxWidth().widthIn(max = 820.dp),
            state = listState,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (stageTab == 0) {
                // ① 需求对话：仅展示 1 行极简关注胶囊 + 极净瓷白/炭黑气泡聊天流 + 搜词
                if (parameters != null) item(key = "compact-focus") {
                    com.emptor.app.ui.products.CompactFocusPillStrip(historical = ended)
                }
                if (chatMessages.isEmpty() && chatLoading) item(key = "chat-loading") {
                    CalmMeta("正在恢复对话…")
                }
                items(chatMessages, key = { "chat-${it.msgId}" }) { message ->
                    val fromUser = message.role == SessionChatRole.USER
                    if (fromUser) {
                        Box(Modifier.fillMaxWidth().padding(start = 48.dp), contentAlignment = Alignment.CenterEnd) {
                            Box(
                                Modifier
                                    .widthIn(max = 520.dp)
                                    .clip(RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp))
                                    .background(Mono.Pine)
                                    .padding(horizontal = 15.dp, vertical = 10.dp),
                            ) {
                                Text(
                                    message.text,
                                    color = Mono.OnPine,
                                    fontSize = if (elderMode) 16.sp else 14.5.sp,
                                    lineHeight = if (elderMode) 24.sp else 21.sp,
                                )
                            }
                        }
                    } else {
                        Box(Modifier.fillMaxWidth().padding(end = 36.dp), contentAlignment = Alignment.CenterStart) {
                            Column(
                                Modifier
                                    .widthIn(max = 620.dp)
                                    .glass(20)
                                    .padding(horizontal = 14.dp, vertical = 11.dp),
                                verticalArrangement = Arrangement.spacedBy(7.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Box(Modifier.size(6.dp).clip(CircleShape).background(Mono.StatusOkFg))
                                    Text(
                                        "交易有据 · 需求整理",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Mono.Muted,
                                    )
                                }
                                Text(
                                    message.text,
                                    color = Mono.Black,
                                    fontSize = if (elderMode) 16.sp else 14.5.sp,
                                    lineHeight = if (elderMode) 25.sp else 22.sp,
                                )
                                if (message.searchKeywords.isNotEmpty() && !ended) {
                                    androidx.compose.foundation.layout.FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        message.searchKeywords.take(3).forEach { kw ->
                                            Row(
                                                Modifier
                                                    .clip(CircleShape)
                                                    .background(Mono.Slot)
                                                    .clickable {
                                                        clipboard.setText(AnnotatedString(kw))
                                                        Toast.makeText(context, "已复制搜索词：$kw", Toast.LENGTH_SHORT).show()
                                                    }
                                                    .padding(horizontal = 9.dp, vertical = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            ) {
                                                LineIcon(Mark.Search, Mono.BlackSoft, iconSize = 11.dp)
                                                Text(kw, fontSize = 11.sp, fontWeight = FontWeight.Medium, color = Mono.Black)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (chatSending && pendingText != null) item(key = "chat-typing") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        InferenceStageStrip(active = true, ragCount = 0, materialCount = rows.size)
                        BusyLine("正在整理条件…")
                    }
                }
                chatError?.let { error -> item(key = "chat-error") { CalmNote("消息未完成", error) } }

                // 精准搜索词条（一键复制搜词 + 开启自动采集）
                if (latestKeywords.isNotEmpty() && !ended) {
                    item(key = "search-keywords") {
                        val primaryQuery = latestKeywords.first()
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .glass(20)
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            LineIcon(Mark.Search, Mono.Black, iconSize = 15.dp)
                            Text(primaryQuery, Modifier.weight(1f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Mono.Black, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Box(
                                Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(Mono.Slot)
                                    .semantics { contentDescription = "复制搜索词" }
                                    .clickable {
                                        clipboard.setText(AnnotatedString(primaryQuery))
                                        Toast.makeText(context, "已复制：$primaryQuery", Toast.LENGTH_SHORT).show()
                                    },
                                contentAlignment = Alignment.Center,
                            ) { LineIcon(Mark.Copy, Mono.Muted, iconSize = 14.dp) }
                            Box(
                                Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(Mono.Pine)
                                    .semantics { contentDescription = "带词开启自动采集" }
                                    .clickable {
                                        clipboard.setText(AnnotatedString(primaryQuery))
                                        Toast.makeText(context, "已复制搜词，去开启自动采集", Toast.LENGTH_SHORT).show()
                                        onCapture()
                                    },
                                contentAlignment = Alignment.Center,
                            ) { LineIcon(Mark.Scan, Mono.OnPine, iconSize = 14.dp) }
                        }
                    }
                }

                // 可折叠「参考型号」起手卡片
                if (latestRefs.isNotEmpty() && !ended) {
                    item(key = "ref-header") {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                if (showRefs) "参考型号 (${latestRefs.size}) ▴" else "展开参考型号 (${latestRefs.size}) ▾",
                                Modifier.clickable { showRefs = !showRefs },
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Mono.Black,
                            )
                            Text("待核验 · 含缺点", fontSize = 11.sp, color = Mono.Hint)
                        }
                    }
                    if (showRefs) {
                        items(latestRefs, key = { "ref-${it.name}" }) { ref ->
                            ReferenceModelCard(
                                ref = ref,
                                onCopy = {
                                    clipboard.setText(AnnotatedString(ref.name))
                                    Toast.makeText(context, "已复制：${ref.name}", Toast.LENGTH_SHORT).show()
                                },
                                onGoCapture = {
                                    clipboard.setText(AnnotatedString(ref.name))
                                    Toast.makeText(context, "已复制「${ref.name}」", Toast.LENGTH_SHORT).show()
                                    onCapture()
                                },
                                onOpenSource = {
                                    clipboard.setText(AnnotatedString(ref.sourceUrl ?: ref.sourceTitle))
                                    Toast.makeText(context, "已复制出处：${ref.sourceTitle}", Toast.LENGTH_SHORT).show()
                                },
                            )
                        }
                    }
                }

                if (readyForCapture && !ended && intentReady) item(key = "chat-capture-ready") {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .ceramicCta(50)
                            .pressBounce(onClick = onCapture)
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("需求已明确 · 去采集商品页", color = Mono.OnPine, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        LineIcon(Mark.Out, Mono.OnPine, iconSize = 15.dp)
                    }
                }
                if (chatMessages.isEmpty() && !chatLoading && latestKeywords.isEmpty() && latestRefs.isEmpty()) item(key = "stage0-empty") {
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 44.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        BrandMark(Modifier.size(64.dp), "交易有据")
                        Text("聊聊你的预算和硬条件", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Mono.Black)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("预算 1500 内，重点看质保", "帮我对比这几款的核心差异").forEach { tip ->
                                Box(
                                    Modifier.ceramicPill(50).pressBounce { chatDraft = tip }.padding(horizontal = 12.dp, vertical = 7.dp),
                                ) {
                                    Text(tip, fontSize = 12.sp, color = Mono.BlackSoft)
                                }
                            }
                        }
                    }
                }
            } else {
                // ② 有据终审：1:1 复刻样板屏 01（3步微进度 → 0ms预算滑块 → 2列并排瓷釉商品对比 → 合并问法 → 折叠原材）
                if (rows.isEmpty() && pending.isEmpty() && intake.materials.status != UiStatus.LOADING) {
                    item(key = "stage1-empty") {
                        Column(
                            Modifier.fillMaxWidth().glass(24).padding(22.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            LineIcon(Mark.Scan, Mono.Black, iconSize = 24.dp)
                            Text("还没有实采材料", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = Mono.Black)
                            Text("开启自动采集去逛商品页，回到这里自动生成对比卡。", fontSize = 12.sp, color = Mono.Muted)
                            if (!ended) {
                                CeramicCtaButton("开启自动采集", icon = Mark.Scan, onClick = onCapture)
                            }
                        }
                    }
                }
                if (rows.isNotEmpty()) {
                    val aiSnap = parameters?.data?.aiSnapshot
                    item(key = "stage-micro-progress") {
                        InferenceStageStrip(
                            active = parameters?.aiExtracting == true ||
                                phase == AnalysisPhase.PROCESSING ||
                                job?.state in listOf(JobState.QUEUED, JobState.RUNNING),
                            ragCount = aiSnap?.products?.size ?: 0,
                            materialCount = rows.size,
                            ignoredNoiseCount = aiSnap?.ignoredNoiseCount ?: 0,
                        )
                    }
                }
                if (!ended && sessionId != null && (liveBudgetMinor != null || rows.isNotEmpty())) item(key = "budget-slider") {
                    val activeBudget = liveBudgetMinor ?: 160000L
                    LocalBudgetRecalcCard(
                        budgetMinor = activeBudget,
                        currency = initialIntent?.currency ?: "CNY",
                        dirty = budgetDirty,
                        sessionKey = sessionId,
                        onBudgetChange = { next ->
                            liveBudgetMinor = next
                            budgetDirty = true
                        },
                        onEditConditions = if (intentReady) edit else null,
                        onPersistBudget = {
                            val eng = app?.engine ?: return@LocalBudgetRecalcCard
                            val base = initialIntent
                            val draft = com.emptor.engine.api.IntentDraft(
                                purpose = base?.purpose?.ifBlank { cleanTitle } ?: cleanTitle,
                                budgetMinor = liveBudgetMinor,
                                currency = base?.currency ?: "CNY",
                                requiredConditions = base?.requiredConditions.orEmpty(),
                                usePersonalHistory = !elderMode && (base?.usePersonalHistory ?: true),
                            )
                            chatScope.launch {
                                val res = withContext(Dispatchers.IO) { eng.saveIntent(sessionId, draft) }
                                if (res is EngineResult.Ok) {
                                    budgetDirty = false
                                    onIntentUpdated(res.data)
                                    Toast.makeText(context, "新预算已保存", Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                    )
                }
                if (parameters != null) item(key = "dual-offer-compare") {
                    com.emptor.app.ui.products.CeramicDualOfferComparisonCard(
                        liveBudgetMinor = liveBudgetMinor,
                        elderMode = elderMode,
                        historical = ended,
                        sessionTitle = cleanTitle,
                        materialCount = rows.size,
                    )
                }
                val aiAskQuestions = parameters?.data?.aiSnapshot?.askQuestions.orEmpty()
                val mergedQuestions = if (aiAskQuestions.isNotEmpty()) {
                    aiAskQuestions.map { q ->
                        if (q.productName.isNotBlank() && !q.question.contains(q.productName)) {
                            "${q.productName}：${q.question}"
                        } else q.question
                    }
                } else {
                    pending.map { p -> displayMaterialText(p.suggestion.ifBlank { p.title }) }
                }
                if (mergedQuestions.isNotEmpty()) {
                    item(key = "merged-ask") {
                        MergedAskCard(
                            questions = mergedQuestions,
                            elderMode = elderMode,
                            onCopyMerged = { merged ->
                                clipboard.setText(AnnotatedString(merged))
                                Toast.makeText(context, "已合并 ${mergedQuestions.size} 条问法，直接发客服即可", Toast.LENGTH_SHORT).show()
                            },
                            onCaptureMore = onCapture,
                        )
                    }
                }
                if (intentReady && !ended && sessionId != null && rows.isNotEmpty() && aiAskQuestions.isEmpty()) item(key = "chat-cards") {
                    OutputCards(
                        session = sessionId,
                        rows = rows,
                        open = onOpenCitation,
                        copy = onCopySuggestion,
                        action = onCard,
                        buyerTarget = effectiveBuyerTarget,
                        liveBudgetMinor = liveBudgetMinor,
                        sessionTitle = cleanTitle,
                    )
                }
                item { UnverifiedLeadsSection(sessionId, review.leads, onOpenLeadAnchor, onRefresh) }
                if (review.points.status == UiStatus.ERROR) item { CalmNote("确认点读取失败", review.points.message ?: "请刷新") }
                if (pending.isNotEmpty() && aiAskQuestions.isEmpty()) {
                    item(key = "points-header") { CalmSection("逐项待问", "${pending.size} 项") }
                    items(pending.take(6), key = { "point-" + it.pointId }) { point ->
                        var expanded by rememberSaveable(point.pointId) { mutableStateOf(false) }
                        Row(
                            Modifier.fillMaxWidth().glass(20).padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Column(Modifier.weight(1f).clickable { expanded = !expanded }, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    val tint = severityColor(point.severity)
                                    Text(
                                        severityLabel(point.severity),
                                        Modifier.background(tint.copy(0.12f), CircleShape).padding(horizontal = 7.dp, vertical = 2.dp),
                                        color = tint,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        displayMaterialText(point.title),
                                        color = Mono.Black,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = if (elderMode) 15.sp else 13.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (point.suggestion.isNotBlank()) {
                                    Text(
                                        displayMaterialText(point.suggestion),
                                        color = Mono.Muted,
                                        fontSize = if (elderMode) 14.sp else 12.sp,
                                        maxLines = if (expanded) Int.MAX_VALUE else 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            Box(
                                Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(Mono.Slot)
                                    .semantics { contentDescription = "查看依据" }
                                    .clickable { onPoint(point.pointId) },
                                contentAlignment = Alignment.Center,
                            ) { LineIcon(Mark.Doc, Mono.Black, iconSize = 15.dp) }
                            if (point.suggestion.isNotBlank()) {
                                Box(
                                    Modifier
                                        .size(32.dp)
                                        .clip(CircleShape)
                                        .background(Mono.Pine)
                                        .semantics { contentDescription = "复制问法" }
                                        .clickable { onCopySuggestion(displayMaterialText(point.suggestion)) },
                                    contentAlignment = Alignment.Center,
                                ) { LineIcon(Mark.Copy, Mono.OnPine, iconSize = 14.dp) }
                            }
                        }
                    }
                }
                if (rows.isNotEmpty()) {
                    val shotCount = rows.count { it.hasImage || it.kind == "IMAGE" }
                    val textOnlyCount = (rows.size - shotCount).coerceAtLeast(0)
                    item(key = "raw-materials-toggle") {
                        Column(
                            Modifier.fillMaxWidth().glass(20).padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                Modifier.fillMaxWidth().clickable { showRawMaterials = !showRawMaterials },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        "本会话材料（${rows.size} 份）",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Mono.Black,
                                    )
                                    Box(Modifier.clip(CircleShape).background(Mono.Slot).padding(horizontal = 7.dp, vertical = 2.dp)) {
                                        Text(
                                            when {
                                                shotCount > 0 && textOnlyCount > 0 -> "含截图 $shotCount 张 · 文本 $textOnlyCount 份"
                                                shotCount > 0 -> "截图 $shotCount 张"
                                                else -> "纯文本 $textOnlyCount 份"
                                            },
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = Mono.BlackSoft,
                                        )
                                    }
                                }
                                Text(if (showRawMaterials) "收起列表 ▴" else "展开详情 ▾", fontSize = 12.sp, color = Mono.Muted)
                            }
                            if (!showRawMaterials) {
                                androidx.compose.foundation.lazy.LazyRow(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    items(rows.take(12), key = { "thumb-" + it.materialId }) { mat ->
                                        SessionMaterialThumbCard(
                                            mat = mat,
                                            sessionId = sessionId,
                                            readImage = readImage,
                                            onClick = { onOpenMaterial(mat) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (showRawMaterials) {
                        items(rows, key = { "material-" + it.materialId }) { material ->
                            MaterialCard(material, sessionId, { onOpenMaterial(material) }, readText, readImage)
                        }
                    }
                }
            }
        }
        if (!followingLatest && listState.canScrollForward) {
            Box(Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 10.dp)) {
                GlassCircleIcon(
                    mark = Mark.Down,
                    label = "查看最新内容",
                    color = Mono.Pine,
                    size = 38.dp,
                ) {
                    scrollScope.launch {
                        val last = listState.layoutInfo.totalItemsCount - 1
                        if (last >= 0) listState.animateScrollToItem(last)
                        followingLatest = true
                    }
                }
            }
        }
        }
        if (historyError != null) {
            TextButton(onClick = { retryHistory++ }, enabled = !chatLoading && !chatSending) {
                Text("对话记录读取失败，点击重新读取")
            }
        }
        HorizontalDivider(color=EditPalette.Outline)
        if(ended || intake.analysis.value?.ended==true) {
            Box(Modifier.fillMaxWidth().padding(20.dp)) { CalmMeta("历史交易 · 只读") }
        } else {
            Column(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=10.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                val notice = when {
                    intake.intakeError != null -> intake.intakeError + " · 重试" to onReloadIntake
                    intake.pendingShareCount > 0 || intake.uncertainSubmission ->
                        (if (intake.pendingShareCount > 0) "待提交材料 · ${intake.pendingShareCount} 份" else "查看未确认的提交") to onAttach
                    intake.preparingImages > 0 -> "正在暂存图片…" to onAttach
                    pasteMaterial -> "粘贴材料 · 返回需求对话" to { pasteMaterial = false }
                    recoveredDraft != null && chatDraft.isBlank() -> "恢复未发送的消息" to {
                        chatDraft = recoveredDraft.orEmpty()
                        recoveredDraft = null
                    }
                    intake.recoveryNotice != null -> intake.recoveryNotice to onRefresh
                    !intake.taskRecoveryVerified || intake.analysis.status == UiStatus.ERROR -> "确认任务状态 · 重新读取" to onRefresh
                    intake.submission?.status==UiStatus.LOADING || job?.state in listOf(JobState.QUEUED,JobState.RUNNING) ->
                        "处理中 · 查看进度" to onProgress
                    else -> null
                }
                notice?.let { (label,click) ->
                    Text(label,Modifier.fillMaxWidth().clickable(onClick=click).padding(vertical=4.dp),
                        color=Mono.Pine,fontSize=13.sp,lineHeight=20.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                }
                if (!pasteMaterial && parameters != null && parameters.selected.isNotEmpty() &&
                    chatDraft.isNotBlank() && !chatDraft.startsWith("【参数核对】") &&
                    (chatDraft.contains("对比") || com.emptor.app.ui.products.mentioned(chatDraft,parameters.catalog).isNotEmpty())) {
                    TextButton(onClick = { chatDraft = parameters.withSources(chatDraft) }) {
                        Text("附上相关商品原文再提问 ›")
                    }
                }
                // Dispose any active voice transcription when changing the destination of the draft.
                key(pasteMaterial) {
                    Composer(
                        text = if (pasteMaterial) intake.textDraft else chatDraft,
                        change = if (pasteMaterial) onDraft else { value -> chatDraft = value },
                        add = { focus.clearFocus(); attachmentOpen = true },
                        enabled = if (pasteMaterial) canSubmitDialogue(ended, sessionId, intake)
                            else intentReady && !sessionId.isNullOrBlank() && chatDraft.isNotBlank() &&
                                !chatSending && !chatLoading && historyError == null,
                        send = {
                            focus.clearFocus()
                            if (pasteMaterial) {
                                onSubmit(intake.textDraft)
                                pasteMaterial = false
                            } else {
                                stageTab = 0
                                sendSessionMessage(chatDraft)
                            }
                        },
                        hint = if (pasteMaterial) "粘贴商家原文材料…" else "补充条件或直接采集",
                    )
                }
            }
        }
    }
}

/** 起手参考型号卡片：必标「待核验」微签 + 哑光陶土缺点框 + 核验点 + 原文出处 + 双图标操作。 */
@Composable
private fun ReferenceModelCard(
    ref: ReferenceModelHint,
    onCopy: () -> Unit,
    onGoCapture: () -> Unit,
    onOpenSource: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().glass(18).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(ref.name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Mono.Black)
                val meta = listOfNotNull(
                    ref.priceHint.takeIf { it.isNotBlank() },
                    ref.highlights.takeIf { it.isNotBlank() },
                ).joinToString(" · ")
                if (meta.isNotBlank()) {
                    Text(meta, fontSize = 12.sp, color = Mono.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier
                    .clip(CircleShape)
                    .background(Mono.PineTint)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            ) {
                Text("待核验", fontSize = 11.sp, color = Mono.Pine, fontWeight = FontWeight.Medium)
            }
        }
        // 明确缺点（哑光陶土底，绝不隐瞒）
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(Mono.ClayTint)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.padding(top = 2.dp)) { LineIcon(Mark.Warn, Mono.Clay, iconSize = 14.dp) }
                Text("缺点：${ref.drawbacks}", fontSize = 12.sp, lineHeight = 18.sp, color = Mono.Clay, fontWeight = FontWeight.Medium)
            }
            if (ref.verifyPoints.isNotBlank()) {
                Text("核验点：${ref.verifyPoints}", fontSize = 12.sp, lineHeight = 17.sp, color = Mono.Muted, modifier = Modifier.padding(start = 20.dp))
            }
        }
        // 底部：原文出处 + 复制 / 带词去采集双图标钮
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier.weight(1f).clickable(onClick = onOpenSource),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                LineIcon(Mark.Link, Mono.Pine, iconSize = 14.dp)
                Text("出处 · ${ref.sourceTitle}", fontSize = 12.sp, color = Mono.Pine, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(Mono.Subtle)
                        .semantics { contentDescription = "复制参考型号" }
                        .clickable(onClick = onCopy),
                    contentAlignment = Alignment.Center,
                ) { LineIcon(Mark.Copy, Mono.Muted, iconSize = 14.dp) }
                Box(
                    Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(Mono.Pine)
                        .semantics { contentDescription = "带型号去自动采集" }
                        .clickable(onClick = onGoCapture),
                    contentAlignment = Alignment.Center,
                ) { LineIcon(Mark.Out, Mono.White, iconSize = 14.dp) }
            }
        }
    }
}

@Composable
private fun SessionMaterialThumbCard(
    mat: MaterialInfo,
    sessionId: String?,
    readImage: suspend (String, String) -> DataState<AnchorImage>,
    onClick: () -> Unit,
) {
    val isVisual = mat.hasImage || mat.kind == "IMAGE"
    val label = displayMaterialText(mat.title.orEmpty()).ifBlank { "材料 #${mat.seq}" }
    val badge = when {
        mat.kind == "IMAGE" -> "纯截图"
        mat.hasImage -> "截图+文本"
        else -> "纯文本"
    }
    var thumb by remember(sessionId, mat.materialId, isVisual) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(sessionId, mat.materialId, isVisual) {
        if (!isVisual || sessionId.isNullOrBlank()) return@LaunchedEffect
        val state = readImage(sessionId, mat.materialId)
        val path = state.value?.imagePath ?: return@LaunchedEffect
        thumb = withContext(Dispatchers.IO) {
            runCatching {
                val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
                BitmapFactory.decodeFile(path, opts)
            }.getOrNull()
        }
    }
    Column(
        Modifier
            .width(116.dp)
            .height(126.dp)
            .ceramicSubcard(12)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
    ) {
        Box(
            Modifier.weight(1f).fillMaxWidth().background(Mono.Slot),
            contentAlignment = Alignment.Center,
        ) {
            if (thumb != null) {
                Image(thumb!!.asImageBitmap(), label, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            } else if (isVisual) {
                LineIcon(Mark.Scan, Mono.Muted, iconSize = 18.dp)
            } else {
                Text(
                    label.take(36),
                    Modifier.padding(8.dp),
                    fontSize = 10.sp,
                    lineHeight = 14.sp,
                    color = Mono.BlackSoft,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .padding(5.dp)
                    .clip(CircleShape)
                    .background(if (isVisual) Mono.Black.copy(alpha = 0.72f) else Mono.White.copy(alpha = 0.9f))
                    .padding(horizontal = 5.dp, vertical = 1.5.dp),
            ) {
                Text(
                    badge,
                    fontSize = 8.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isVisual) Mono.White else Mono.Black,
                )
            }
        }
        Text(
            label,
            Modifier.fillMaxWidth().padding(horizontal = 7.dp, vertical = 5.dp),
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
            color = Mono.Black,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
