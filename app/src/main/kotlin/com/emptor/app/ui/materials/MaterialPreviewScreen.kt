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
import com.emptor.app.ui.UiStatus
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import com.emptor.app.ui.components.CalmNote
import com.emptor.app.ui.components.CalmRow
import com.emptor.app.ui.components.CalmSection
import com.emptor.app.ui.components.EditEyebrow
import com.emptor.app.ui.components.EditHeadline
import com.emptor.app.ui.components.EditPalette
import com.emptor.app.ui.components.OriginalImageState
import com.emptor.app.ui.components.readableMaterialText
import com.emptor.engine.api.AnchorImage
import com.emptor.engine.api.MaterialInfo

/** Materials preview. Only MaterialsViewModel loads this image; Decision never touches it. */
@Composable
fun MaterialPreviewScreen(
    material: MaterialInfo,
    image: DataState<AnchorImage>,
    onBack: () -> Unit,
    onDecisions: () -> Unit,
    originalText: DataState<String> = DataState(UiStatus.EMPTY),
) {
    Column(
        modifier = Modifier.verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, top = 13.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(17.dp),
    ) {
        EditEyebrow("MATERIAL / " + material.materialId, EditPalette.Forest)
        EditHeadline("材料原文")
        CalmSection("材料信息")
        CalmNote(
            "来源页面：" + (material.pageKind ?: "OTHER"),
            "编号 " + material.seq + " · " + material.kind + " · 状态 " + material.state,
        )
        if (material.kind != "IMAGE") {
            CalmSection(if (material.kind == "TEXT") "完整正文" else "页面记录")
            when (originalText.status) {
                UiStatus.READY -> SelectionContainer {
                    Text(if (material.kind == "A11Y_TREE") readableMaterialText(originalText.value.orEmpty()) else originalText.value.orEmpty())
                }
                UiStatus.LOADING -> CalmNote("正在读取", "正在打开原文")
                else -> CalmNote("原文暂不可用", originalText.message ?: "暂无可读原文")
            }
        }
        if (material.kind != "TEXT" && image.status != UiStatus.EMPTY) {
            CalmSection("原始截图")
            OriginalImageState(image)
        }
        CalmSection("继续操作")
        CalmRow("返回材料墙", "查看当前会话的材料列表", onBack, leading = "←")
        CalmRow("查看待确认问题", "返回当前交易的决策清单", onDecisions, leading = "○")
    }
}
