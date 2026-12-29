package com.emptor.app.ui.materials

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Alignment
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.emptor.engine.api.SubmitItem
import com.emptor.app.domain.PendingJobRef
import com.emptor.app.ui.DataState
import com.emptor.app.ui.analysisHeadline
import com.emptor.app.ui.roundJobFor
import com.emptor.app.ui.savedMaterialLabel
import com.emptor.app.ui.UiStatus
import com.emptor.app.ui.components.CalmMeta
import com.emptor.app.ui.components.CalmNote
import com.emptor.app.ui.components.CalmRow
import com.emptor.app.ui.components.CalmSection
import com.emptor.app.ui.components.EditAction
import com.emptor.app.ui.components.EditHeadline
import com.emptor.app.ui.components.EditCard
import com.emptor.engine.api.JobStatus
import com.emptor.engine.api.JobState
import com.emptor.engine.api.AnalysisPhase
import com.emptor.engine.api.AnalysisStatus
import com.emptor.engine.api.MaterialInfo
import com.emptor.engine.api.AnchorImage
import com.emptor.app.ui.components.MaterialCard
import com.emptor.app.ui.components.MaterialCardFrame
import com.emptor.app.ui.components.AnalysisProgress
import com.emptor.app.ui.components.VisualBanner
import com.emptor.app.ui.components.EvidenceMotif

/**
 * Each left-rail destination is a distinct task. Never stack upload, lists
 * and progress onto the same scrolling screen.
 */
@Composable
fun MaterialInputSection(
    section: MaterialsSection,
    sessionId: String?,
    materials: DataState<List<MaterialInfo>>,
    submission: DataState<String>?,
    job: DataState<JobStatus>?,
    recoverableJob: PendingJobRef?,
    recoveryNotice: String?,
    pendingShareCount: Int = 0,
    pendingShares: List<SubmitItem> = emptyList(),
    uncertainItems: Set<SubmitItem> = emptySet(),
    receiptText: String? = null,
    preparingImages: Boolean = false,
    onSubmitPendingShare: () -> Unit = {},
    onDiscardPendingShare: () -> Unit = {},
    onChooseImages: () -> Unit,
    onPaste: () -> Unit,
    onSubmitText: (String) -> Unit,
    onSelectSection: (MaterialsSection) -> Unit,
    onOpenSession: () -> Unit,
    onOpenMaterial: (MaterialInfo) -> Unit,
    onRefresh: () -> Unit,
    onResumePendingJob: () -> Unit,
    onForgetPendingJob: () -> Unit,
    onAnalyzePending: () -> Unit = {},
    onReadScreen: () -> Unit = onOpenSession,
    analysis: DataState<AnalysisStatus> = DataState(UiStatus.EMPTY),
    recentJobs: List<JobStatus> = emptyList(),
    onModelSettings: () -> Unit = onOpenSession,
    sessionTitle: String? = null,
    intakeReady: Boolean = true,
    intakeError: String? = null,
    pendingOtherSessions: Int = 0,
    uncertainSubmission: Boolean = false,
    taskRecoveryVerified: Boolean = true,
    onReloadIntake: () -> Unit = {},
    draft: String = "",
    onDraftChange: (String) -> Unit = {},
    readText: suspend (String,String) -> DataState<String> = { _,_ -> DataState(UiStatus.EMPTY) },
    readImage: suspend (String,String) -> DataState<AnchorImage> = { _,_ -> DataState(UiStatus.EMPTY) },
    onRemovePending: (SubmitItem) -> Unit = {},
) {
    var visibleMaterials by remember(sessionId) { mutableIntStateOf(20) }
    // 文字入口默认收起：三种输入方式平铺在「添加」里，点「输入文字」才展开编辑框
    var textOpen by remember(sessionId) { mutableStateOf(false) }
    val showTextEditor = textOpen || draft.isNotBlank()
    val scrollState = rememberScrollState()
    LaunchedEffect(section) { scrollState.scrollTo(0) }
    val hasSession = !sessionId.isNullOrBlank()
    val busy = submission?.status == UiStatus.LOADING || job?.status == UiStatus.LOADING ||
        job?.value?.state in listOf(JobState.QUEUED, JobState.RUNNING) ||
        analysis.value?.phase == AnalysisPhase.PROCESSING
    val readOnly = analysis.value?.ended == true
    val canSubmit = intakeReady && intakeError == null && !preparingImages && !busy && !readOnly &&
        taskRecoveryVerified && analysis.status==UiStatus.READY && job?.status!=UiStatus.ERROR && recoverableJob==null
    Column(
        Modifier.verticalScroll(scrollState)
            .padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            EditHeadline(
                when (section) {
                    MaterialsSection.ADD -> "添加材料"
                    MaterialsSection.LIST -> "材料清单"
                },
            )
        }
        if (!hasSession) {
            CalmNote("先创建交易会话", "新材料需要归属到一笔交易。")
            EditAction("创建交易会话", onOpenSession, Modifier.fillMaxWidth())
        }
        if (intakeError != null) {
            CalmNote("待提交记录读取或保存失败", intakeError)
            EditAction("重新读取本机记录", onReloadIntake, Modifier.fillMaxWidth(), secondary = true)
        } else if (!intakeReady) CalmMeta("正在恢复本机待提交记录…")
        if (preparingImages) CalmNote("正在准备材料", "材料先暂存于本机，完成后请确认所属交易。")
        if (pendingOtherSessions > 0) {
            CalmNote("其他交易还有待处理材料", "共 $pendingOtherSessions 份，请返回原交易查看。不会自动转入当前交易。")
            EditAction("查看交易历史", onOpenSession, Modifier.fillMaxWidth(), secondary = true)
        }
        if (pendingShareCount > 0) {
            CalmNote(
                "有 $pendingShareCount 份材料待提交",
                if (hasSession) "请确认归属：${sessionTitle?.takeIf { it.isNotBlank() } ?: sessionId}。确认后只保存到本地，回到会话选择材料并发送。"
                else "材料暂存在应用私有空间，重新打开应用仍可恢复。请先创建会话。",
            )
            PendingCards(pendingShares, uncertainItems, !busy && !preparingImages && intakeReady && intakeError == null && (!uncertainSubmission || taskRecoveryVerified),onRemovePending)
            if (uncertainSubmission) {
                CalmNote("上次提交结果未确认", "请先检查当前交易的材料清单与处理进度。确认需要重试后再提交，不会自动发送。")
                EditAction("核查处理进度", { onRefresh(); onSelectSection(MaterialsSection.ADD) },
                    Modifier.fillMaxWidth(), secondary = true)
            }
            if (hasSession) {
                EditAction("加入会话待发队列", onSubmitPendingShare, Modifier.fillMaxWidth(), enabled = canSubmit)
                EditAction("更换交易", onOpenSession, Modifier.fillMaxWidth(), secondary = true)
            }
            if (!busy && !preparingImages && intakeReady && intakeError == null && (!uncertainSubmission || taskRecoveryVerified))
                CalmRow("放弃待提交材料", "仅清除当前待提交内容，不删除已入库材料", onDiscardPendingShare, leading = "×")
        }
        if (!hasSession) return@Column
        if (readOnly && section == MaterialsSection.ADD) {
            CalmNote("历史交易 · 只读", "已结束的交易保留原始材料与记录，不再添加新材料。")
            EditAction("查看材料清单", { onSelectSection(MaterialsSection.LIST) }, Modifier.fillMaxWidth())
            EditAction("管理交易", onOpenSession, Modifier.fillMaxWidth(), secondary = true)
            return@Column
        }
        if (!readOnly && !busy && (!taskRecoveryVerified || analysis.status!=UiStatus.READY || job?.status==UiStatus.ERROR)) {
            CalmNote("核对状态尚未确认","先重新读取当前交易和任务状态。")
            EditAction("刷新状态",onRefresh,Modifier.fillMaxWidth(),secondary=true)
        }
        if (busy && section == MaterialsSection.LIST) {
            CalmNote("已有任务正在处理", "处理进度与重新核对都在「添加」页底部。")
            EditAction("查看处理进度", { onSelectSection(MaterialsSection.ADD) }, Modifier.fillMaxWidth(), secondary = true)
        }
        when (section) {
            MaterialsSection.ADD -> {
                if (intakeReady && intakeError == null && !preparingImages && pendingShareCount == 0 && !uncertainSubmission) {
                    VisualBanner("暂无待提交材料", "图片、文字或读取页面，准备好后再确认提交。", EvidenceMotif.ARCHIVE)
                }
                CalmSection("添加截图或图片")
                CalmMeta("商品页、报价单、聊天截图均可")
                EditAction("从相册选择", onChooseImages, Modifier.fillMaxWidth(), enabled = canSubmit)

                CalmSection("输入文字")
                if (showTextEditor) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = onDraftChange,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("交易文字") },
                        placeholder = { Text("粘贴商品描述或聊天记录") },
                        minLines = 4,
                        maxLines = 10,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        EditAction(
                            "提交文字材料",
                            { onSubmitText(draft) },
                            Modifier.weight(1f),
                            enabled = draft.isNotBlank() && canSubmit,
                        )
                        TextButton(onClick = { onDraftChange(""); textOpen = false }) { Text("收起") }
                    }
                } else {
                    CalmRow("手动输入文字", "直接填写交易内容", { textOpen = true }, leading = "✎")
                }
                CalmRow(
                    "粘贴剪贴板", "导入已复制的聊天内容",
                    if (busy) ({ onSelectSection(MaterialsSection.ADD) }) else onPaste, leading = "≡",
                )

                CalmSection("读取页面")
                CalmRow("读取当前页面（无障碍树）", "抓取屏幕上这一页的文字",
                    if (busy) ({ onSelectSection(MaterialsSection.ADD) }) else onReadScreen, leading = "▧")
                CalmMeta("也可以从其他应用直接分享图片或文字。")
                if (submission?.status == UiStatus.ERROR) {
                    CalmNote("提交未成功", submission.message ?: "请稍后再试。")
                }
                MaterialsStatusPane(
                    job = job, analysis = analysis, receiptText = receiptText,
                    recoverableJob = recoverableJob, recoveryNotice = recoveryNotice,
                    sessionId = sessionId, readOnly = readOnly, busy = busy,
                    materials = materials.value.orEmpty(), onOpenMaterial = onOpenMaterial,
                    submissionStatus = submission?.status, submissionMessage = submission?.message,
                    onResume = onResumePendingJob, onDismiss = onForgetPendingJob,
                    onAnalyzePending = onAnalyzePending, onModelSettings = onModelSettings,
                    onRefresh = onRefresh, recentJobs = recentJobs,
                )
            }
            MaterialsSection.LIST -> {
                CalmMeta(analysisHeadline(analysis,job))
                when (materials.status) {
                    UiStatus.LOADING -> CalmNote("正在读取材料", "请稍候。")
                    UiStatus.EMPTY -> {
                        CalmNote("暂无材料", "可以先添加一张截图或文字。")
                        EditAction(
                            "添加材料",
                            { onSelectSection(MaterialsSection.ADD) },
                            Modifier.fillMaxWidth(),
                        )
                    }
                    UiStatus.ERROR -> {
                        CalmNote("读取失败", materials.message ?: "请稍后重试。")
                        EditAction("重新加载", onRefresh, Modifier.fillMaxWidth())
                    }
                    UiStatus.READY -> {
                        CalmSection("已收材料", "${materials.value.orEmpty().size} 份")
                        materials.value.orEmpty().filter { it.state != "DELETED" }.take(visibleMaterials).forEach { material ->
                            androidx.compose.runtime.key(material.materialId) {
                                MaterialCard(material,sessionId,{ onOpenMaterial(material) },readText,readImage)
                            }
                        }
                        if (materials.value.orEmpty().size > visibleMaterials) {
                            EditAction("显示更多材料", { visibleMaterials += 20 }, Modifier.fillMaxWidth(), secondary = true)
                        }
                    }
                }
                if (materials.status == UiStatus.READY) {
                    if (analysis.value?.phase == AnalysisPhase.MODEL_REQUIRED) {
                        CalmNote(analysisHeadline(analysis,job), "原始材料已保存，可在会话设置中接入模型。")
                        EditAction("前往配置", onModelSettings, Modifier.fillMaxWidth())
                    } else if (!readOnly && ((analysis.value?.needsAnalysisCount ?: 0) > 0 || analysis.value?.phase == AnalysisPhase.INCOMPLETE || materials.value.orEmpty().any { it.state == "STAGING" })) {
                        EditAction("重新核对材料", onAnalyzePending, Modifier.fillMaxWidth(), enabled = !busy)
                    }
                    EditAction("刷新清单", onRefresh, Modifier.fillMaxWidth(), secondary = true)
                }
            }
        }
    }
}

/**
 * 处理状态区：原「进度」整页缩进到「添加」页底部（用户 2026-12-17 反馈进度页多余）。
 * 只读 D 确认过的状态；进度条只由 [AnalysisProgress] 画一条，这里不再叠加。
 */
@Composable
private fun MaterialsStatusPane(
    job: DataState<JobStatus>?,
    analysis: DataState<AnalysisStatus>,
    receiptText: String?,
    recoverableJob: PendingJobRef?,
    recoveryNotice: String?,
    sessionId: String?,
    readOnly: Boolean,
    busy: Boolean,
    materials: List<MaterialInfo>,
    onOpenMaterial: (MaterialInfo) -> Unit,
    submissionStatus: UiStatus?,
    submissionMessage: String?,
    onResume: () -> Unit,
    onDismiss: () -> Unit,
    onAnalyzePending: () -> Unit,
    onModelSettings: () -> Unit,
    onRefresh: () -> Unit,
    recentJobs: List<JobStatus>,
) {
    var showRecentJobs by remember(sessionId) { mutableStateOf(false) }
    if (recoveryNotice != null && job == null && recoverableJob == null) CalmMeta(recoveryNotice)
    if (analysis.status == UiStatus.ERROR) CalmNote("核对状态暂不可用", analysis.message ?: "请刷新后重试")
    CalmSection("处理状态")
    if (job == null && recoverableJob == null && analysis.value?.latestJob == null) {
        CalmNote(analysisHeadline(analysis, job), "提交材料后，进度会显示在这里。")
        AnalysisProgress(analysis, null)
        if (analysis.value?.phase == AnalysisPhase.MODEL_REQUIRED) {
            EditAction("配置模型", onModelSettings, Modifier.fillMaxWidth())
        }
    } else {
        if (submissionStatus != null && (job == null || submissionStatus == UiStatus.ERROR)) {
            CalmNote(
                when (submissionStatus) {
                    UiStatus.LOADING -> "正在提交"
                    UiStatus.ERROR -> "提交未成功"
                    UiStatus.EMPTY -> "尚未提交"
                    UiStatus.READY -> "已接收提交请求"
                },
                submissionMessage ?: when (submissionStatus) {
                    UiStatus.READY -> "材料已提交，正在获取处理进度。"
                    UiStatus.LOADING -> "正在请求服务受理材料。"
                    else -> "请核对后重试。"
                },
            )
        }
        TaskRecoverySection(
            job = job ?: analysis.value?.latestJob?.let { DataState(UiStatus.READY, it) },
            roundJob = roundJobFor(analysis, job?.value),
            analysis = analysis,
            receiptText = receiptText,
            materials = materials, onOpenMaterial = onOpenMaterial,
            recoverableJob = recoverableJob,
            sessionId = sessionId,
            recoveryNotice = recoveryNotice,
            onResume = onResume,
            onDismiss = onDismiss,
        )
        if (analysis.value?.phase == AnalysisPhase.MODEL_REQUIRED) {
            EditAction("配置模型", onModelSettings, Modifier.fillMaxWidth())
        } else if (!readOnly && !busy && (materials.isNotEmpty() || (analysis.value?.needsAnalysisCount ?: 0) > 0)) {
            // 只要这轮会话里有材料就允许重跑：换了模型、改了提示词之后，用户需要一条不用
            // 「再传一份料」就能重算全链的路
            val pending = analysis.value?.needsAnalysisCount ?: 0
            EditAction(
                if (pending > 0) "重新核对材料（$pending 份待分析）" else "重新核对全部材料",
                onAnalyzePending,
                Modifier.fillMaxWidth(),
            )
        }
        val currentJobId = (job?.value ?: analysis.value?.latestJob)?.jobId
        val otherJobs = recentJobs.filterNot { it.jobId == currentJobId }
        if (otherJobs.isNotEmpty()) {
            TextButton(onClick = { showRecentJobs = !showRecentJobs }) {
                Text(if (showRecentJobs) "收起近期任务" else "展开近期任务 · ${otherJobs.size} 项")
            }
            if (showRecentJobs) otherJobs.take(8).forEach { row ->
                TaskRecoverySection(DataState(UiStatus.READY, row), null, sessionId, null, {}, {},
                    materials = materials, onOpenMaterial = onOpenMaterial, historical = true)
            }
            if (showRecentJobs && otherJobs.size > 8) CalmMeta("显示最近 8 项，共 ${otherJobs.size} 项")
        }
    }
    EditAction("刷新处理进度", onRefresh, Modifier.fillMaxWidth(), secondary = true)
}

/**
 * 待提交图片的缩略图（P57）。用户选完图后经常问「它到底收进去了没有」，
 * 只给一个数字看不出来，所以把前几张图直接画出来。
 * 只解码到 240 px 左右，避免鸿蒙上整页长截图把内存吃满。
 */
@Composable
private fun PendingCards(items: List<SubmitItem>, uncertainItems: Set<SubmitItem>, canRemove: Boolean, onRemove: (SubmitItem)->Unit) {
    var confirm by remember { mutableStateOf<SubmitItem?>(null) }
    var opened by remember { mutableStateOf<SubmitItem?>(null) }
    confirm?.let { item ->
        AlertDialog(onDismissRequest={confirm=null}, title={Text("移除这份待提交材料？")},
            text={Text("仅删除本机待提交副本，不影响已保存的原文。")},
            confirmButton={TextButton(enabled=canRemove,onClick={confirm=null;onRemove(item)}){Text("移除")}},
            dismissButton={TextButton(onClick={confirm=null}){Text("取消")}})
    }
    opened?.let { item ->
        AlertDialog(onDismissRequest={opened=null},title={Text("待提交原文")},
            text={Column(Modifier.heightIn(max=440.dp).verticalScroll(rememberScrollState())) {
                if(item.kind=="IMAGE") PendingImage(item.uri,Modifier.fillMaxWidth().heightIn(min=200.dp,max=420.dp),1600)
                else SelectionContainer { Text(item.text.orEmpty()) }
            }},confirmButton={TextButton(onClick={opened=null}){Text("关闭")}})
    }
    items.forEachIndexed { index,item ->
        androidx.compose.runtime.key(item) {
            MaterialCardFrame(title="待提交 · ${if(item.kind=="IMAGE") "图片" else "文字"} ${index+1}",
                supporting=if(item in uncertainItems) "受理结果待确认 · 请先检查已保存材料" else "仅本机暂存 · 尚未提交",onOpen={opened=item},
                excerpt=item.text?.take(200),
                thumbnail=if(item.kind=="IMAGE") ({ PendingImage(item.uri,Modifier.size(72.dp),320) }) else null,
                action={TextButton(enabled=canRemove,onClick={confirm=item}){Text("移除这份")}})
        }
    }
}

@Composable
private fun PendingImage(raw: String?, modifier: Modifier, maxPx: Int) {
    val context=LocalContext.current
    var image by remember(raw,maxPx){mutableStateOf<Bitmap?>(null)}
    var complete by remember(raw,maxPx){mutableStateOf(false)}
    LaunchedEffect(raw,maxPx) {
        image=withContext(Dispatchers.IO){raw?.let{decodeThumbnail(context,Uri.parse(it),maxPx)}}
        complete=true
    }
    Box(modifier.clip(RoundedCornerShape(10.dp)),contentAlignment=Alignment.Center) {
        val bitmap=image
        if(bitmap!=null) Image(bitmap.asImageBitmap(),"待提交图片",modifier=Modifier.fillMaxWidth(),contentScale=ContentScale.Fit)
        else Text(if(complete) "图片无法预览" else "读取图片…")
    }
}

private fun decodeThumbnail(context: Context, uri: Uri, maxPx: Int): Bitmap? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxPx) {
        sample *= 2
    }
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
}.getOrNull()
