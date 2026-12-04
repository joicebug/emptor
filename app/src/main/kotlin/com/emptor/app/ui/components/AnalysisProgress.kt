package com.emptor.app.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.emptor.app.ui.DataState
import com.emptor.app.ui.UiStatus
import com.emptor.engine.api.*

/** Only real counts and coarse phases. No elapsed-time or estimated percentages. */
@Composable
internal fun AnalysisProgress(analysis: DataState<AnalysisStatus>, job: JobStatus?) {
    val status=analysis.value?.takeIf { analysis.status==UiStatus.READY }
    Column(verticalArrangement=Arrangement.spacedBy(4.dp)) {
        if(status!=null) {
            CalmMeta("已保存 ${status.materialCount} 份 · 待分析 ${status.pendingCount} 份")
            CalmMeta(when(status.phase) {
                AnalysisPhase.NO_MATERIALS -> "第一步 · 添加原始材料"
                AnalysisPhase.MODEL_REQUIRED -> "第二步 · 配置模型后核对"
                AnalysisPhase.PROCESSING -> "第二步 · 引擎正在核对"
                AnalysisPhase.INCOMPLETE -> "第二步 · 检查未完整分析的材料"
                AnalysisPhase.COMPLETE -> "第三步 · 查看核对结果及出处"
            })
        } else CalmMeta("材料统计尚未确认")
        if(job?.state in listOf(JobState.QUEUED,JobState.RUNNING) || status?.phase==AnalysisPhase.PROCESSING)
            LinearProgressIndicator(Modifier.fillMaxWidth(),color=EditPalette.Forest,trackColor=EditPalette.Outline)
    }
}
