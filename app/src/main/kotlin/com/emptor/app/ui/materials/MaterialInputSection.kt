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
import com.emptor.app.ui.components.EditEyebrow
import com.emptor.app.ui.components.EditHeadline
import com.emptor.app.ui.components.EditPalette
import com.emptor.engine.api.JobStatus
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
) {
    var draft by remember { mutableStateOf("") }
    val scrollState = rememberScrollState()
    LaunchedEffect(section) { scrollState.scrollTo(0) }
    val hasSession = !sessionId.isNullOrBlank()
    Column(
        Modifier.verticalScroll(scrollState)
            .padding(start = 16.dp, end = 16.dp, top = 22.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(17.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            EditEyebrow("MATERIALS", EditPalette.Forest)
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
        if (pendingShareCount > 0) {
            CalmNote(
                "有 $pendingShareCount 份分享待提交",
                if (hasSession) "已经可以提交到当前交易会话。"
                else "分享内容暂留在本次打开的页面中；请先创建会话，再返回这里提交。离开应用后可能丢失。",
            )
            if (hasSession) {
                EditAction("提交待处理分享", onSubmitPendingShare, Modifier.fillMaxWidth())
            }
            CalmRow("放弃这次分享", "清除临时待提交内容", onDiscardPendingShare, leading = "×")
        }
        when (section) {
            MaterialsSection.ADD -> {
                CalmSection("从哪里添加？")
                EditAction(
                    "选择图片或截图", onChooseImages, Modifier.fillMaxWidth(), enabled = hasSession,
                )
                CalmRow("读取应用页面", "手动读屏或接收下一张截图",
                    if (hasSession) onReadScreen else onOpenSession, leading = "▧")
                CalmRow(
                    "粘贴剪贴板", "导入已复制的聊天内容",
                    if (hasSession) onPaste else onOpenSession, leading = "≡",
                )
                CalmRow(
                    "手动输入文字", "直接填写交易内容",
                    { onSelectSection(MaterialsSection.TEXT) }, leading = "✎",
                )
                CalmMeta("也可以从其他 App 的分享菜单中添加材料。")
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
                    enabled = hasSession,
                )
                EditAction(
                    "提交文字材料",
                    { onSubmitText(draft) },
                    Modifier.fillMaxWidth(),
                    enabled = hasSession && draft.isNotBlank(),
                )
                CalmMeta(
                    if (hasSession) "提交后可在左侧「进度」查看处理状态。"
                    else "创建会话后即可编辑并提交文字。",
                )
            }
            MaterialsSection.LIST -> {
                if (!hasSession) {
                    CalmNote("暂无材料清单", "创建会话后，这里会显示已提交的材料。")
                } else when (materials.status) {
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
                    UiStatus.READY -> materials.value.orEmpty().forEach { material ->
                        CalmRow(
                            title = when (material.kind) {
                                "IMAGE" -> "图片材料"
                                "TEXT" -> "文字材料"
                                else -> "页面记录"
                            },
                            supporting = "第 ${material.seq} 项 · ${material.pageKind ?: "未分类"}",
                            onClick = { onOpenMaterial(material) },
                            leading = if (material.kind == "IMAGE") "▧" else "≡",
                        )
                    }
                }
                if (materials.status == UiStatus.READY) {
                    if (materials.value.orEmpty().any { it.state == "STAGING" }) {
                        EditAction("核对未处理材料", onAnalyzePending, Modifier.fillMaxWidth())
                    }
                    CalmRow("刷新材料清单", "读取最新记录", onRefresh, leading = "↻")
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
                    submission?.let { state ->
                        CalmNote(
                            when (state.status) {
                                UiStatus.LOADING -> "正在提交"
                                UiStatus.ERROR -> "提交未成功"
                                UiStatus.EMPTY -> "尚未提交"
                                UiStatus.READY -> "已接收提交请求"
                            },
                            state.message ?: when (state.status) {
                                UiStatus.READY -> "任务编号：${state.value.orEmpty()}。请继续核对处理状态。"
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
                }
            }
        }
    }
}
