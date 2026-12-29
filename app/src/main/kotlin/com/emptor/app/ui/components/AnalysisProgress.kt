package com.emptor.app.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.text.style.TextOverflow
import com.emptor.app.ui.theme.Mono
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.emptor.app.ui.DataState
import com.emptor.app.ui.UiStatus
import com.emptor.engine.api.*

internal fun analysisStage(phase: AnalysisPhase?): Int? = when(phase) {
    AnalysisPhase.NO_MATERIALS -> 0
    AnalysisPhase.MODEL_REQUIRED, AnalysisPhase.PROCESSING, AnalysisPhase.INCOMPLETE -> 1
    AnalysisPhase.COMPLETE -> 2
    null -> null
}

/** Only real counts and coarse phases. No elapsed-time or estimated percentages. */
@Composable
internal fun AnalysisProgress(analysis: DataState<AnalysisStatus>, job: JobStatus?) {
    val status=analysis.value?.takeIf { analysis.status==UiStatus.READY }
    Column(verticalArrangement=Arrangement.spacedBy(4.dp)) {
        if(status!=null) {
            MetricStrip(listOf("已保存" to status.materialCount.toString(),"待分析" to status.needsAnalysisCount.toString()))
            val stage=analysisStage(status.phase) ?: 0
            Row(Modifier.fillMaxWidth().padding(vertical=6.dp),verticalAlignment=Alignment.Top) {
                listOf("添加","核对","查看").forEachIndexed { index,label ->
                    Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally,
                        verticalArrangement=Arrangement.spacedBy(5.dp)) {
                        Box(Modifier.padding(top=8.dp).size(8.dp).background(
                            if(index==stage) EditPalette.Forest else EditPalette.Outline,CircleShape))
                        Text(label,color=if(index==stage) EditPalette.Forest else EditPalette.Subtext,
                            fontWeight=if(index==stage) FontWeight.SemiBold else FontWeight.Normal)
                    }
                    if(index<2) Box(Modifier.padding(top=11.dp).width(16.dp).height(2.dp)
                        .background(EditPalette.Outline,RoundedCornerShape(2.dp)))
                }
            }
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

@Composable
internal fun CompactProgress(label: String, expanded: Boolean, toggle: () -> Unit) {
    Row(Modifier.fillMaxWidth().background(Mono.PineTint,RoundedCornerShape(16.dp))
        .clickable(onClick=toggle).padding(horizontal=12.dp,vertical=9.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(6.dp).background(Mono.Pine,CircleShape))
        Text(label, Modifier.weight(1f),color=Mono.Pine,maxLines=1,overflow=TextOverflow.Ellipsis)
        Text(if (expanded) "收起" else "详情",color=Mono.Pine)
        LineIcon(if (expanded) Mark.Down else Mark.Next)
    }
}
