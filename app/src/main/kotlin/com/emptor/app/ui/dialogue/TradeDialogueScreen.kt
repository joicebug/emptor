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
import com.emptor.app.ui.DataState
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
    onOpenLeadAnchor: (com.emptor.engine.api.Anchor) -> Unit = {},
) {
    val rows = orderedDialogueMaterials(intake.materials.value.orEmpty())
    val listState = rememberLazyListState()
    val pending = review.points.value.orEmpty().filter { it.status == "PENDING" && it.sessionId == sessionId }
    val phase = intake.analysis.value?.phase ?: review.analysis.value?.phase
    val job = intake.job?.value ?: intake.analysis.value?.latestJob ?: review.analysis.value?.latestJob
    val roundAnalysis = if (intake.analysis.status == UiStatus.EMPTY) review.analysis else intake.analysis
    val roundJob = if (roundAnalysis.status == UiStatus.READY)
        intake.job?.takeIf { it.status == UiStatus.READY }?.value
            ?.let { com.emptor.app.ui.currentRoundJob(roundAnalysis, it) }
    else null
    val status = dialogueStatus(intake,review)
    val focus = LocalFocusManager.current
    val scrollScope = rememberCoroutineScope()
    var previousCount by rememberSaveable(sessionId) { mutableIntStateOf(-1) }
    var followingLatest by rememberSaveable(sessionId) { mutableStateOf(true) }
    var attachmentOpen by remember(sessionId) { mutableStateOf(false) }
    val attachmentSheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var attachmentDispatching by remember(sessionId) { mutableStateOf(false) }
    val context=LocalContext.current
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
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress to listState.canScrollForward }.collect { (scrolling, canForward) ->
            if (scrolling) followingLatest = !canForward
        }
    }
    val latestKey = rows.lastOrNull()?.materialId
    LaunchedEffect(latestKey, rows.size, pending.size) {
        val count = rows.size + pending.size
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
            if(attachmentDispatching) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal=12.dp), verticalAlignment=Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { BackRow("交易",onBack) }
            RefreshIcon(onRefresh)
        }
        Row(Modifier.fillMaxWidth().padding(start=20.dp,end=20.dp,bottom=10.dp),verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                EditHeadline("材料与核对")
                CalmMeta(title)
            }
            if (rows.isNotEmpty()) EvidenceArt(EvidenceMotif.DIALOG,Modifier.size(56.dp))
        }
        HorizontalDivider(color=EditPalette.Outline)
        LazyColumn(Modifier.weight(1f).fillMaxWidth(),state=listState,
            contentPadding=PaddingValues(horizontal=20.dp,vertical=14.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            item {
                if(rows.isNotEmpty()) CalmMeta("添加材料 → 核对 → 查看原文依据")
            }
            when (intake.materials.status) {
                UiStatus.LOADING -> if (rows.isEmpty()) item { CircularProgressIndicator(Modifier.size(24.dp)) }
                UiStatus.ERROR -> item { CalmNote("材料读取失败",intake.materials.message ?: "请刷新后重试") }
                else -> if (rows.isEmpty()) item {
                    DirectoryEmpty("从一份材料开始","选择图片、粘贴交易文字或读取页面。材料保存与模型核对是两个步骤。", EvidenceMotif.DIALOG)
                    if (!ended) TextButton(onClick = { attachmentOpen = true }) { Text("添加材料") }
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
                        if (status == "正在核对" || status == "正在提交材料") LinearProgressIndicator(Modifier.fillMaxWidth())
                        if (!ended) {
                            roundJob?.let { round ->
                                com.emptor.app.ui.modelRoundLines(round).forEach { CalmMeta(it) }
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
                Row(verticalAlignment=Alignment.Bottom,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    IconButton(onClick={focus.clearFocus(); attachmentOpen=true},modifier=Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(EditPalette.Mint).semantics { contentDescription="添加材料" }) { StudioGlyph("+") }
                    OutlinedTextField(value=intake.textDraft,onValueChange=onDraft,modifier=Modifier.weight(1f),
                        placeholder={Text("粘贴交易原文")},minLines=1,maxLines=4,shape=RoundedCornerShape(18.dp))
                    Button(onClick={focus.clearFocus(); onSubmit(intake.textDraft)},enabled=canSubmitDialogue(ended,sessionId,intake),
                        colors=ButtonDefaults.buttonColors(containerColor=EditPalette.Forest,contentColor=Color.White),
                        modifier=Modifier.heightIn(min=48.dp)) { Text("提交核对") }
                }
                if(intake.submission?.status==UiStatus.LOADING || job?.state in listOf(JobState.QUEUED,JobState.RUNNING)) CalmMeta("处理中，请稍候。")
            }
        }
    }
}
