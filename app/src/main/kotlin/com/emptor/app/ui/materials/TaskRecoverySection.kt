package com.emptor.app.ui.materials

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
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
import com.emptor.app.ui.components.EditPalette
import com.emptor.engine.api.JobState
import com.emptor.engine.api.JobStatus

/**
 * Materials-owned, reusable task UI. Reads only D-confirmed results.
 * A saved jobId is explicitly marked unverified until getJobStatus returns.
 */
@Composable
fun TaskRecoverySection(
    job: DataState<JobStatus>?,
    recoverableJob: PendingJobRef?,
    sessionId: String?,
    recoveryNotice: String?,
    onResume: () -> Unit,
    onDismiss: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        job?.let { result ->
            val state = result.value?.state
            val description = when (result.value?.state) {
                JobState.QUEUED -> "已进入等待队列"
                JobState.RUNNING -> "正在处理材料"
                JobState.DONE -> if (result.value?.skipped.orEmpty().isNotEmpty() || result.value?.truncated.orEmpty().isNotEmpty())
                    "任务已结束，但部分材料未分析或内容不完整。"
                    else "本次任务已结束，可前往决策页查看结果。"
                JobState.FAILED -> "处理失败：" + (result.value?.error?.takeIf { it.isNotBlank() }
                    ?: result.message ?: "请检查材料")
                null -> result.message ?: "正在向服务查询任务进度"
            }
            CalmNote(
                when (result.status) {
                    UiStatus.LOADING -> "正在查询任务"
                    UiStatus.ERROR -> "任务查询未完成"
                    else -> when (state) {
                        JobState.QUEUED -> "等待处理"
                        JobState.RUNNING -> "正在核对"
                        JobState.DONE -> if (result.value?.skipped.orEmpty().isNotEmpty() || result.value?.truncated.orEmpty().isNotEmpty()) "部分完成" else "处理完成"
                        JobState.FAILED -> "处理未完成"
                        null -> "任务进度"
                    }
                },
                description,
            ) {
                if (result.status == UiStatus.LOADING || state in listOf(JobState.QUEUED, JobState.RUNNING)) {
                    LinearProgressIndicator(Modifier.fillMaxWidth(), color = EditPalette.Forest,
                        trackColor = EditPalette.Outline)
                }
            }
            val skipped = result.value?.skipped.orEmpty()
            if (skipped.isNotEmpty()) {
                CalmSection("未完整处理", "${skipped.size} 项")
                // 先说清这不是按钮，否则用户会以为点进去能看详情
                CalmNote(
                    "这一段是说明，不是入口",
                    "下面是本轮没有进入核对的内容，或没被采纳的判断，以及原因。看完不用点它；想重新跑一遍，用下面的「重新核对材料」。",
                )
                skipped.forEach { CalmMeta(listOf(it.materialId, it.reason).filter(String::isNotBlank).joinToString(" · ")) }
            }
            val truncated = result.value?.truncated.orEmpty()
            if (truncated.isNotEmpty()) {
                CalmSection("内容可能截断", "${truncated.size} 份")
                truncated.forEach { CalmMeta("$it · 请核对原文，必要时补充材料") }
            }
        }
        if (recoverableJob != null && recoverableJob.sessionId == sessionId) {
            val polling = job?.status == UiStatus.LOADING ||
                (job?.status == UiStatus.READY &&
                    job.value?.state in listOf(JobState.QUEUED, JobState.RUNNING))
            if (!polling) {
                CalmSection("任务恢复")
                CalmMeta("可继续查询上次提交的任务。")
                EditAction(
                    if (job?.status == UiStatus.ERROR) "重新查询任务状态" else "继续查询任务状态",
                    onResume, Modifier.fillMaxWidth(),
                )
                CalmRow(
                "忽略本机任务记录",
                "只清除本机记录，不会取消后台任务",
                onDismiss, leading = "×",
                )
            }
        }
        recoveryNotice?.let { CalmMeta(it) }
    }
}
