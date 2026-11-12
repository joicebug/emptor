package com.emptor.app.ui.decision

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.emptor.app.ui.components.CalmMeta
import com.emptor.app.ui.components.CalmNote
import com.emptor.app.ui.components.CalmRow
import com.emptor.app.ui.components.CalmSection
import com.emptor.app.ui.components.EditAction
import com.emptor.app.ui.components.EditEyebrow
import com.emptor.app.ui.components.EditHeadline
import com.emptor.app.ui.components.EditPalette

/** Production no-session screen: a complete empty state, never a developer storyboard. */
@Composable
fun DecisionWelcomeScreen(
    onMaterials: () -> Unit,
    onSession: () -> Unit,
) {
    LazyColumn(
        contentPadding = PaddingValues(start = 22.dp, end = 22.dp, top = 22.dp, bottom = 122.dp),
        verticalArrangement = Arrangement.spacedBy(19.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                EditEyebrow("BEFORE YOU BUY", EditPalette.Forest)
                EditHeadline("先问清楚，\n再做决定。")
                Text("把一次交易中的信息整理清楚，再逐项核对。",
                    fontSize = 13.sp, color = EditPalette.Subtext)
            }
        }
        item {
            CalmNote("还没有开始的交易",
                "创建一笔交易会话，添加商品信息或聊天截图后，就可以在这里查看待确认事项。")
        }
        item {
            EditAction("创建交易会话", onSession, Modifier.fillMaxWidth())
        }
        item {
            CalmSection("接下来怎么做")
            CalmRow("添加材料", "可以选择截图、粘贴或输入文字", onMaterials, leading = "+")
            CalmRow("查看会话", "管理正在核对的交易", onSession, leading = "▤")
        }
        item {
            CalmMeta("这里提供核对辅助信息，不能代替你对交易的最终判断。")
        }
    }
}
