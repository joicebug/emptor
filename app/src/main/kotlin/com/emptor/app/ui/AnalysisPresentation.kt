package com.emptor.app.ui

import com.emptor.engine.api.AnalysisPhase
import com.emptor.engine.api.AnalysisStatus
import com.emptor.engine.api.JobState
import com.emptor.engine.api.JobStatus

/** Saving, analysis and job completion are different axes. Never derive analysis completion from DONE alone. */
fun analysisHeadline(phase: AnalysisPhase?, job: JobStatus?): String = when {
    phase == AnalysisPhase.PROCESSING || job?.state in listOf(JobState.QUEUED, JobState.RUNNING) -> "正在核对"
    phase == AnalysisPhase.MODEL_REQUIRED -> "材料已保存，等待模型配置"
    phase == AnalysisPhase.NO_MATERIALS -> "尚未添加材料"
    job?.state == JobState.FAILED -> "核对任务失败"
    phase == AnalysisPhase.INCOMPLETE || job?.skipped.orEmpty().isNotEmpty() || job?.truncated.orEmpty().isNotEmpty() -> "本轮核对不完整"
    phase == AnalysisPhase.COMPLETE -> "本轮核对结束"
    job?.state == JobState.DONE -> "任务已结束，核对状态待确认"
    else -> "核对状态待确认"
}

fun analysisHeadline(analysis: DataState<AnalysisStatus>, job: DataState<JobStatus>? = null): String {
    if (analysis.status == UiStatus.ERROR || job?.status == UiStatus.ERROR) return "核对状态读取失败"
    if (analysis.status == UiStatus.LOADING || job?.status == UiStatus.LOADING) return "正在读取核对状态"
    return analysisHeadline(analysis.value?.phase, job?.value ?: analysis.value?.latestJob)
}

/**
 * P84: a round is not the session's current material list. Only IDs actually
 * reported as sent by D may be used for coverage; null means not reported.
 * Duplicate intake is not a failed analysis and notices are not material errors.
 */
internal fun modelRoundLines(job: JobStatus?, reportedMaterialIds: List<String>? = null): List<String> {
    if (job == null) return emptyList()
    return buildList {
        val coverage = reportedMaterialIds?.filter { it.isNotBlank() }?.distinct()?.size
        add(if (coverage == null) "本轮模型覆盖：暂未提供送达材料数" else "本轮模型覆盖：$coverage 份材料")
        if (job.state == JobState.DONE || job.state == JobState.FAILED) {
            add("未分析（跳过）：${job.skipped.map { it.materialId }.filter { it.isNotBlank() }.distinct().size} 份")
            add("可能截断：${job.truncated.filter { it.isNotBlank() }.distinct().size} 份")
            add("重复提交（已存在）：${job.duplicates.size} 项")
        }
    }
}

/** A material returned by getMaterials is already saved; STAGING is not an upload queue. */
fun savedMaterialLabel(state: String): String = when(state) {
    "STAGING", "PROMOTED" -> "已保存"
    "DELETED" -> "已删除"
    else -> "保存状态待确认"
}
