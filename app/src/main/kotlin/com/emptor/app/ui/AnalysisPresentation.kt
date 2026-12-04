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

/** A material returned by getMaterials is already saved; STAGING is not an upload queue. */
fun savedMaterialLabel(state: String): String = when(state) {
    "STAGING", "PROMOTED" -> "已保存"
    "DELETED" -> "已删除"
    else -> "保存状态待确认"
}
