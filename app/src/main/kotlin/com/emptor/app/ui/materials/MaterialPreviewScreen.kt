package com.emptor.app.ui.materials

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.emptor.app.ui.DataState
import com.emptor.app.ui.components.CalmNote
import com.emptor.app.ui.components.CalmRow
import com.emptor.app.ui.components.CalmSection
import com.emptor.app.ui.components.EditEyebrow
import com.emptor.app.ui.components.EditHeadline
import com.emptor.app.ui.components.EditPalette
import com.emptor.app.ui.components.OriginalImageState
import com.emptor.engine.api.AnchorImage
import com.emptor.engine.api.MaterialInfo

/** Materials preview. Only MaterialsViewModel loads this image; Decision never touches it. */
@Composable
fun MaterialPreviewScreen(
    material: MaterialInfo,
    image: DataState<AnchorImage>,
    onBack: () -> Unit,
    onDecisions: () -> Unit,
) {
    Column(
        modifier = Modifier.verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, top = 13.dp, bottom = 110.dp),
        verticalArrangement = Arrangement.spacedBy(17.dp),
    ) {
        EditEyebrow("MATERIAL / " + material.materialId, EditPalette.Forest)
        EditHeadline("这一份，\n从哪里来？")
        CalmSection("材料信息")
        CalmNote(
            "来源页面：" + (material.pageKind ?: "OTHER"),
            "编号 " + material.seq + " · " + material.kind + " · 状态 " + material.state,
        )
        if (material.kind == "TEXT") {
            CalmNote("文字材料暂无原图",
                "这份材料没有可查看的图片。你仍可在确认点详情中查看相关引用。")
        } else {
            CalmSection("原始截图")
            OriginalImageState(image)
        }
        CalmSection("继续操作")
        CalmRow("返回材料墙", "查看当前会话的材料列表", onBack, leading = "←")
        CalmRow("查看待确认问题", "返回当前交易的决策清单", onDecisions, leading = "○")
    }
}
