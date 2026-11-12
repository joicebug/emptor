package com.emptor.app.ui.materials

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.emptor.app.domain.PendingJobRef
import com.emptor.app.ui.DataState
import com.emptor.app.ui.DesignPage
import com.emptor.app.ui.UiStatus
import com.emptor.engine.api.JobState
import com.emptor.engine.api.JobStatus
import com.emptor.app.ui.components.CalmNote
import com.emptor.app.ui.components.CalmRow
import com.emptor.app.ui.components.CalmSection
import com.emptor.app.ui.components.EditPalette

/** Materials preview content only: images, text and the job state component. */
fun LazyListScope.materialsPreviewItems(
    page: DesignPage,
    onOpen: (DesignPage) -> Unit,
    onMaterials: () -> Unit,
) {
    when (page) {
        DesignPage.MATERIAL_IMAGE -> {
            item {
                CalmSection("原始图片")
                Box(
                    Modifier.fillMaxWidth().height(228.dp)
                        .border(1.dp, EditPalette.Outline, RoundedCornerShape(15.dp))
                        .background(EditPalette.Cream, RoundedCornerShape(15.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("▧", fontSize = 30.sp, color = EditPalette.Subtext)
                        Text("由 C 组负责添加原始图片", fontSize = 14.sp, color = EditPalette.Ink)
                        Text("D 组提供材料来源和状态", fontSize = 12.sp, color = EditPalette.Subtext)
                    }
                }
            }
            item {
                CalmNote("图片材料待接入", "当前仅检查预览布局，不展示假图或虚构高亮。")
                CalmRow("查看文字版本", "切换到文字材料预览",
                    { onOpen(DesignPage.MATERIAL_TEXT) }, leading = "≡")
            }
        }
        DesignPage.MATERIAL_TEXT -> {
            item {
                CalmSection("文字内容")
                CalmNote("由 C 组负责添加文字材料",
                    "D 组负责材料列表与全文读取接口，当前没有测试内容。")
            }
            item {
                CalmRow("查看图片版本", "切换到图片材料预览",
                    { onOpen(DesignPage.MATERIAL_IMAGE) }, leading = "▧")
            }
        }
        DesignPage.JOB_STATUS -> {
            item {
                CalmNote("由 D 组负责提供任务进度",
                    "下方仅预览四种状态组件，不表示存在真实任务或分析已完成。")
            }
            item { JobStatusPreview() }
            item {
                CalmRow("返回材料页", "查看材料提交入口及材料列表", onMaterials, leading = "▧")
            }
        }
        else -> Unit
    }
}

@Composable
private fun JobStatusPreview() {
    var status by remember { mutableStateOf("RECOVER") }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        CalmSection("选择组件状态", "仅用于界面设计")
        listOf(
            listOf("RECOVER", "QUERY_ERR", "QUEUED"),
            listOf("RUNNING", "DONE", "FAILED"),
        ).forEach { choices ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                choices.forEach { choice ->
                    Box(
                        Modifier.weight(1f)
                            .background(
                                if (status == choice) EditPalette.Ink else EditPalette.Cream,
                                RoundedCornerShape(10.dp),
                            )
                            .clickable { status = choice }
                            .padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(choice, fontSize = 10.sp,
                            color = if (status == choice) Color.White else EditPalette.Ink)
                    }
                }
            }
        }
        CalmNote(
            "仅用于界面设计",
            "下方预览真实材料任务组件，不创建任务、会话或模拟接口成功。",
        )
        val pending = if (status in listOf("RECOVER", "QUERY_ERR", "QUEUED", "RUNNING"))
            PendingJobRef("preview-session", "preview-job") else null
        val sampleJob = when (status) {
            "QUERY_ERR" -> DataState<JobStatus>(
                UiStatus.ERROR, message = "任务暂不可查询，可稍后重试。",
            )
            "QUEUED", "RUNNING", "DONE", "FAILED" -> DataState(
                UiStatus.READY,
                JobStatus(
                    "preview-job",
                    JobState.valueOf(status),
                    if (status == "FAILED") "E_TOO_LARGE" else null,
                ),
                if (status == "FAILED") "文件超过了大小限制，请重新选择。" else null,
            )
            else -> null
        }
        TaskRecoverySection(
            job = sampleJob,
            recoverableJob = pending,
            sessionId = "preview-session",
            recoveryNotice = null,
            onResume = { status = "RUNNING" },
            onDismiss = { status = "DONE" },
        )
    }
}
