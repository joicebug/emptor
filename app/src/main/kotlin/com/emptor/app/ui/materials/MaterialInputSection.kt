package com.emptor.app.ui.materials

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.emptor.app.domain.PendingJobRef
import com.emptor.app.ui.DataState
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
) {
    var draft by remember { mutableStateOf("") }
    val scrollState = rememberScrollState()
    LaunchedEffect(section) { scrollState.scrollTo(0) }
    val hasSession = !sessionId.isNullOrBlank()
    val busy = submission?.status == UiStatus.LOADING || job?.status == UiStatus.LOADING ||
        job?.value?.state in listOf(JobState.QUEUED, JobState.RUNNING)
    val readOnly = analysis.value?.ended == true
    Column(
        Modifier.verticalScroll(scrollState)
            .padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            EditHeadline(
                when (section) {
                    MaterialsSection.ADD -> "添加材料"
                    MaterialsSection.TEXT -> "输入文字"
                    MaterialsSection.LIST -> "材料清单"
                    MaterialsSection.TASKS -> "处理进度"
                },
            )
        }
        if (!hasSession) {
            CalmNote("先创建交易会话", "新材料需要归属到一笔交易。")
            EditAction("创建交易会话", onOpenSession, Modifier.fillMaxWidth())
        }
        if (preparingImages) CalmNote("正在准备图片", "图片先暂存于本机，完成后请确认所属交易。")
        if (pendingShareCount > 0) {
            CalmNote(
                "有 $pendingShareCount 份材料待提交",
                if (hasSession) "请确认归属：${sessionTitle?.takeIf { it.isNotBlank() } ?: sessionId}。确认后才会提交并核对。"
                else "分享内容暂留在本次打开的页面中；请先创建会话，再返回这里提交。离开应用后可能丢失。",
            )
            if (hasSession) {
                EditAction("提交待处理材料", onSubmitPendingShare, Modifier.fillMaxWidth(), enabled = !busy && !readOnly && !preparingImages)
                EditAction("更换交易", onOpenSession, Modifier.fillMaxWidth(), secondary = true)
            }
            if (!busy && !preparingImages) CalmRow("放弃待提交材料", "清除临时待提交内容", onDiscardPendingShare, leading = "×")
        }
        if (!hasSession) return@Column
        if (readOnly && section in listOf(MaterialsSection.ADD, MaterialsSection.TEXT)) {
            CalmNote("历史交易 · 只读", "已结束的交易保留原始材料与记录，不再添加新材料。")
            EditAction("查看材料清单", { onSelectSection(MaterialsSection.LIST) }, Modifier.fillMaxWidth())
            EditAction("管理交易", onOpenSession, Modifier.fillMaxWidth(), secondary = true)
            return@Column
        }
        if (busy && section != MaterialsSection.TASKS) {
            CalmNote("已有任务正在处理", "请等待任务结束后再添加，避免重复提交。")
            EditAction("查看处理进度", { onSelectSection(MaterialsSection.TASKS) }, Modifier.fillMaxWidth(), secondary = true)
        }
        when (section) {
            MaterialsSection.ADD -> {
                EditCard(Modifier.fillMaxWidth()) {
                    CalmSection("添加截图或图片")
                    CalmMeta("商品页、报价单、聊天截图均可")
                    EditAction("从相册选择", onChooseImages, Modifier.fillMaxWidth(), enabled = !busy && !preparingImages)
                }
                CalmSection("其他导入方式")
                CalmRow("读取应用页面", "读取屏幕文字或接收截图",
                    if (busy) ({ onSelectSection(MaterialsSection.TASKS) }) else onReadScreen, leading = "▧")
                CalmRow(
                    "粘贴剪贴板", "导入已复制的聊天内容",
                    if (busy) ({ onSelectSection(MaterialsSection.TASKS) }) else onPaste, leading = "≡",
                )
                CalmRow(
                    "手动输入文字", "直接填写交易内容",
                    { onSelectSection(MaterialsSection.TEXT) }, leading = "✎",
                )
                CalmMeta("支持从其他应用直接分享图片或文字。")
                if (submission?.status == UiStatus.ERROR) {
                    CalmNote("提交未成功", submission.message ?: "请稍后再试。")
                }
            }
            MaterialsSection.TEXT -> {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("交易文字") },
                    placeholder = { Text("粘贴商品描述或聊天记录") },
                    minLines = 6,
                    maxLines = 12,
                )
                EditAction(
                    "提交文字材料",
                    { onSubmitText(draft) },
                    Modifier.fillMaxWidth(),
                    enabled = draft.isNotBlank() && !busy,
                )
                CalmMeta(
                    "提交后可在「进度」查看核对状态。",
                )
            }
            MaterialsSection.LIST -> {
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
                        materials.value.orEmpty().forEach { material ->
                            CalmRow(
                            title = when (material.kind) {
                                "IMAGE" -> "图片材料"
                                "TEXT" -> "文字材料"
                                else -> "页面记录"
                            },
                            supporting = "第 ${material.seq} 份 · " + when (material.state) {
                                "PROMOTED" -> "已入库"
                                "STAGING" -> "待处理"
                                else -> "状态待核对"
                            },
                            onClick = { onOpenMaterial(material) },
                            leading = if (material.kind == "IMAGE") "▧" else "≡",
                            )
                        }
                    }
                }
                if (materials.status == UiStatus.READY) {
                    if (analysis.value?.phase == AnalysisPhase.MODEL_REQUIRED) {
                        CalmNote("模型尚未配置", "原始材料已保存，可在会话设置中接入模型。")
                        EditAction("前往配置", onModelSettings, Modifier.fillMaxWidth())
                    } else if (!readOnly && ((analysis.value?.pendingCount ?: 0) > 0 || analysis.value?.phase == AnalysisPhase.INCOMPLETE || materials.value.orEmpty().any { it.state == "STAGING" })) {
                        EditAction("重新核对材料", onAnalyzePending, Modifier.fillMaxWidth(), enabled = !busy)
                    }
                    EditAction("刷新清单", onRefresh, Modifier.fillMaxWidth(), secondary = true)
                }
            }
            MaterialsSection.TASKS -> {
                if (submission == null && job == null && recoverableJob == null) {
                    CalmNote("暂无处理任务", "提交材料后，进度会显示在这里。")
                    EditAction(
                        "去添加材料",
                        { onSelectSection(MaterialsSection.ADD) },
                        Modifier.fillMaxWidth(),
                    )
                } else {
                    submission?.takeIf { job == null || it.status == UiStatus.ERROR }?.let { state ->
                        CalmNote(
                            when (state.status) {
                                UiStatus.LOADING -> "正在提交"
                                UiStatus.ERROR -> "提交未成功"
                                UiStatus.EMPTY -> "尚未提交"
                                UiStatus.READY -> "已接收提交请求"
                            },
                            state.message ?: when (state.status) {
                                UiStatus.READY -> "材料已提交，正在获取核对进度。"
                                UiStatus.LOADING -> "正在请求服务受理材料。"
                                else -> "请核对后重试。"
                            },
                        )
                    }
                    TaskRecoverySection(
                        job = job,
                        recoverableJob = recoverableJob,
                        sessionId = sessionId,
                        recoveryNotice = recoveryNotice,
                        onResume = onResumePendingJob,
                        onDismiss = onForgetPendingJob,
                    )
                    if (analysis.value?.phase == AnalysisPhase.MODEL_REQUIRED) {
                        EditAction("配置模型", onModelSettings, Modifier.fillMaxWidth())
                    } else if (!readOnly && ((analysis.value?.pendingCount ?: 0) > 0 || analysis.value?.phase == AnalysisPhase.INCOMPLETE) && !busy) {
                        EditAction("重新核对材料", onAnalyzePending, Modifier.fillMaxWidth())
                    }
                    val otherJobs = recentJobs.filterNot { it.jobId == job?.value?.jobId }
                    if (otherJobs.isNotEmpty()) {
                        CalmSection("近期任务", "${otherJobs.size} 项")
                        otherJobs.take(8).forEach { row ->
                            TaskRecoverySection(DataState(UiStatus.READY, row), null, sessionId, null, {}, {})
                        }
                    }
                }
            }
        }
    }
}
