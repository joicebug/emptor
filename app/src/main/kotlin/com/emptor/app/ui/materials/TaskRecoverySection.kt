package com.emptor.app.ui.materials

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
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
            val description = when (result.value?.state) {
                JobState.QUEUED -> "已进入等待队列"
                JobState.RUNNING -> "正在处理材料"
                JobState.DONE -> "当前可执行的处理步骤已结束。部分材料可能未被分析；决策清单为空也不代表交易已核验完毕。"
                JobState.FAILED -> "处理失败：${result.message ?: "请检查材料"}"
                null -> result.message ?: "正在向服务查询任务进度"
            }
            CalmNote(
                when (result.status) {
                    UiStatus.LOADING -> "正在查询任务"
                    UiStatus.ERROR -> "任务查询未完成"
                    else -> "任务进度"
                },
                description,
            )
        }
        if (recoverableJob != null && recoverableJob.sessionId == sessionId) {
            CalmSection("任务恢复", "仅保存任务编号")
            CalmNote(
                "上次受理的任务",
                "任务编号：${recoverableJob.jobId}。退出 App 后可继续查询，查询前不代表任务已完成。",
            )
            val polling = job?.status == UiStatus.LOADING ||
                (job?.status == UiStatus.READY &&
                    job.value?.state in listOf(JobState.QUEUED, JobState.RUNNING))
            if (!polling) {
                EditAction(
                    if (job?.status == UiStatus.ERROR) "重新查询任务状态" else "继续查询任务状态",
                    onResume, Modifier.fillMaxWidth(),
                )
            }
            CalmRow(
                "忽略本机任务记录",
                "只清除本机记录，不会取消后台任务",
                onDismiss, leading = "×",
            )
        }
        recoveryNotice?.let { CalmMeta(it) }
    }
}
