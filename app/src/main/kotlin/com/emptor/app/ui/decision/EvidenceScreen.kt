package com.emptor.app.ui.decision

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.emptor.app.ui.DataState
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
fun EvidenceScreen(anchor: Anchor, state: DataState<AnchorImage>) {
    Column(
        modifier = Modifier.verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, top = 13.dp, bottom = 110.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        EditEyebrow("BACK TO THE SOURCE", EditPalette.Violet)
        EditHeadline("回到当时，\n看看原话。")
        CalmSection("引用原文")
        CalmNote("材料 " + anchor.materialId, "“" + anchor.quote + "”")
        if (anchor.box == null) {
            CalmNote("纯文字材料", "引用按文字定位，不存在图片坐标。")
        } else {
            CalmSection("原始截图")
            OriginalImageState(state)
        }
        Text("标记用于帮助定位引用内容，请以原始材料为准。",
            color = EditPalette.Subtext, fontSize = 11.sp)
    }
}
