package com.emptor.app.ui.decision

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.foundation.text.selection.SelectionContainer
import com.emptor.app.ui.components.readableMaterialText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.emptor.app.ui.DataState
import com.emptor.app.ui.UiStatus
import com.emptor.app.ui.components.CalmNote
import com.emptor.app.ui.components.CalmSection
import com.emptor.app.ui.components.EditEyebrow
import com.emptor.app.ui.components.EditHeadline
import com.emptor.app.ui.components.EditPalette
import com.emptor.app.ui.components.OriginalImageState
import com.emptor.engine.api.Anchor
import com.emptor.engine.api.AnchorImage

/** Decision evidence source. It knows nothing about materials input or jobs. */
@Composable
fun EvidenceScreen(anchor: Anchor, state: DataState<AnchorImage>, text: DataState<String> = DataState(UiStatus.EMPTY)) {
    Column(
        modifier = Modifier.verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, top = 13.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        EditEyebrow("BACK TO THE SOURCE", EditPalette.Violet)
        EditHeadline("原文依据")
        CalmSection("引用原文")
        CalmNote("材料 " + anchor.materialId, "“" + anchor.quote + "”")
        if (state.status == UiStatus.READY || state.status == UiStatus.LOADING) {
            CalmSection(if (anchor.box == null) "原始截图 · 请对照上方引用文字" else "原始截图（已标出引用位置）")
            OriginalImageState(state)
        }
        if (text.status == UiStatus.READY) {
            CalmSection("完整原文")
            SelectionContainer { Text(readableMaterialText(text.value.orEmpty())) }
        } else if (text.status == UiStatus.LOADING) {
            CalmNote("正在读取原文", "正在加载材料内容")
        } else if (state.status != UiStatus.READY) {
            CalmNote("文字出处", "目前仅能显示已核实的引用片段。")
        }
        if (anchor.box == null) {
            // 没有坐标就没有「标记」，再说「标记用于定位」就是假话。
            Text("这张图没有标出引用位置，请对照上方文字在原图里查找。",
                color = EditPalette.Subtext, fontSize = 11.sp)
        } else {
            Text("标记用于帮助定位引用内容，请以原始材料为准。",
                color = EditPalette.Subtext, fontSize = 11.sp)
        }
    }
}
