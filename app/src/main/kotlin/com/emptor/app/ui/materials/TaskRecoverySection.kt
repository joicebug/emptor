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
import com.emptor.app.ui.analysisHeadline
import com.emptor.engine.api.AnalysisStatus
import com.emptor.app.ui.UiStatus
import com.emptor.app.ui.components.CalmMeta
import com.emptor.app.ui.components.CalmNote
import com.emptor.app.ui.components.CalmRow
import com.emptor.app.ui.components.CalmSection
import com.emptor.app.ui.components.EditAction
import com.emptor.app.ui.components.EditPalette
import com.emptor.engine.api.JobState
import com.emptor.engine.api.JobStatus
import com.emptor.engine.api.MaterialInfo
import com.emptor.app.ui.components.materialCardTitle
import com.emptor.app.ui.components.AnalysisProgress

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
    analysis: DataState<AnalysisStatus> = DataState(UiStatus.EMPTY),
    materials: List<MaterialInfo> = emptyList(),
    onOpenMaterial: ((MaterialInfo)->Unit)? = null,
    receiptText: String? = null,
    /** Non-null only when this is the live job of the current analysis snapshot. */
    roundJob: JobStatus? = null,
    historical: Boolean = false,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        job?.let { result ->
            val state = result.value?.state
            val headline = if(historical) historicalJobHeadline(state) else analysisHeadline(analysis,result)
            val description = when {
                historical -> "历史任务记录 · 不代表当前交易的核对状态。"
                analysis.value?.phase == com.emptor.engine.api.AnalysisPhase.MODEL_REQUIRED -> "原始材料已保存，配置模型后才能核对。"
                result.status == UiStatus.ERROR -> "请重新查询任务状态。"
                state == JobState.FAILED -> result.message ?: "本次核对未完成；查看已保存材料，检查模型设置后重新核对。"
                state == JobState.DONE -> "任务已结束；分析是否完整以当前核对状态为准。"
                else -> "正在等待引擎返回结果。"
            }
            CalmNote(
                headline,
                description,
            ) {
                if (result.status == UiStatus.LOADING || state in listOf(JobState.QUEUED, JobState.RUNNING)) {
                    LinearProgressIndicator(Modifier.fillMaxWidth(), color = EditPalette.Forest,
                        trackColor = EditPalette.Outline)
                }
            }
            if(!historical && analysis.status==UiStatus.READY) AnalysisProgress(analysis,result.value)
            val receipt=result.value?.takeIf { result.status == UiStatus.READY }
            if (!historical && analysis.status == UiStatus.READY) {
                roundJob?.let { round ->
                    CalmSection("本轮模型核对")
                    com.emptor.app.ui.modelRoundLines(round).forEach { CalmMeta(it) }
                    round.notices.distinct().forEach { CalmMeta("核对提示：$it") }
                }
            }
            val savedReceipt=receiptText ?: com.emptor.app.domain.submissionReceiptText(receipt,null)
            savedReceipt?.let { CalmNote("材料保存回执",it + "。核对状态以实际任务结果为准。") }
            val failures=materialFailures(receipt)
            if(failures.isNotEmpty()) {
                CalmSection("未完整处理", "${receipt?.problemMaterials ?: 0} 份材料 · ${receipt?.problemReasons ?: 0} 条原因")
                failures.forEach { (id,reasons) ->
                    val material=materials.firstOrNull{it.materialId==id && it.state!="DELETED"}
                    val title=material?.let { materialCardTitle(it)+" · 第 ${it.seq} 份" } ?: "未定位到具体材料"
                    val message=reasons.joinToString("\n")
                    if(material!=null && onOpenMaterial!=null) CalmRow(title,message,{onOpenMaterial(material)},leading="▧")
                    else CalmNote(title,message)
                }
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

internal fun historicalJobHeadline(state: JobState?):String = when(state) {
    JobState.DONE -> "历史任务已结束"
    JobState.FAILED -> "历史任务失败"
    JobState.QUEUED -> "历史记录 · 等待处理"
    JobState.RUNNING -> "历史记录 · 处理中"
    null -> "历史任务状态未知"
}

/** Preserve per-material reasons from D; legacy OCR fallback is not a diagnosis of the device. */
internal fun materialFailures(job: JobStatus?): Map<String,List<String>> {
    val rows=linkedMapOf<String,MutableList<String>>()
    job?.skipped.orEmpty().forEach { skip ->
        val reason=if(skip.reason.contains("没配 OCR")) "图片未完成文字识别，具体原因尚未分类。可查看原图或重新选择。" else skip.reason
        rows.getOrPut(skip.materialId){mutableListOf()}.add(reason)
    }
    job?.truncated.orEmpty().forEach { id ->
        rows.getOrPut(id){mutableListOf()}.add("页面内容可能截断，请核对原文，必要时补充材料。")
    }
    return rows.mapValues{(_,reasons)->reasons.distinct()}
}
