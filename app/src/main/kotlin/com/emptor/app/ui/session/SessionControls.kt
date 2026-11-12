package com.emptor.app.ui.session


import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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

/** 会话页按“状态 → 操作 → 设置”组织，开发预览不混入真实业务操作。 */
@Composable
fun SessionControls(
    sessionId: String?,
    sessionNotice: String?,
    recoverableSessionId: String?,
    screenReadEnabled: Boolean,
    screenReadNotice: String?,
    onCreateSession: (String) -> Unit,
    onRestoreSavedSession: () -> Unit,
    onToggleScreenRead: () -> Unit,
    onOpenMaterials: () -> Unit,
    onOpenDecisions: () -> Unit,
    onOpenPermissions: () -> Unit,
    onOpenDesignTools: (() -> Unit)? = null,
) {
    var title by remember { mutableStateOf("") }
    val hasSession = !sessionId.isNullOrBlank()

    Column(
        Modifier.verticalScroll(rememberScrollState())
            .padding(start = 22.dp, end = 22.dp, top = 22.dp, bottom = 110.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            EditEyebrow("CURRENT TRANSACTION", EditPalette.Forest)
            EditHeadline("会话")
            Text("一笔交易对应一个会话，由你决定何时开始。",
                color = EditPalette.Subtext, fontSize = 13.sp)
        }

        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
            CalmSection("当前会话")
            CalmNote(
                if (hasSession) "正在核对本次交易" else "尚未创建交易会话",
                sessionId ?: "先创建一笔交易，就可以管理材料和待确认事项。",
            )
            if (!recoverableSessionId.isNullOrBlank()) {
                CalmNote(
                    "本机保存了上次交易记录",
                    "可重新载入会话编号，再前往材料或决策页核对内容是否仍可访问。",
                )
                EditAction(
                    if (hasSession) "切换回上次交易" else "继续上次交易",
                    onRestoreSavedSession,
                    Modifier.fillMaxWidth(),
                )
            }
            if (hasSession) {
                CalmRow("查看待确认事项", "回到决策清单", onOpenDecisions, leading = "○")
                CalmRow("添加材料", "为当前交易补充实际截图或文字",
                    onOpenMaterials, leading = "+")
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            CalmSection("新建交易会话")
            Text("每笔交易独立记录，退出 App 不代表这笔交易已结束。",
                color = EditPalette.Subtext, fontSize = 12.sp)
            OutlinedTextField(
                value = title, onValueChange = { title = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("本次交易名称") },
                placeholder = { Text("填写实际交易的名称") },
            )
            EditAction(
                "新建会话",
                onClick = { if (title.isNotBlank()) onCreateSession(title) },
                modifier = Modifier.fillMaxWidth(),
                enabled = title.isNotBlank(),
            )
            sessionNotice?.let { CalmNote("会话提示", it) }
        }

        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            CalmSection("读屏与权限")
            CalmNote(
                if (screenReadEnabled) "当前已开启读屏" else "读屏默认关闭",
                "仅在你主动开启并授权后读取屏幕信息；连续 10 分钟无操作将自动停止。",
            )
            if (hasSession) {
                EditAction(
                    if (screenReadEnabled) "关闭读屏" else "尝试开启读屏",
                    onToggleScreenRead,
                    Modifier.fillMaxWidth(),
                )
            }
            screenReadNotice?.let { CalmMeta(it) }
            CalmRow(
                "屏幕读取与隐私",
                "查看授权、自动停止及手动关闭说明",
                onOpenPermissions,
                leading = "☷",
            )
        }

        if (onOpenDesignTools != null) {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                CalmSection("开发工具", "仅调试版本可见")
                CalmRow("打开页面设计工作台", "预览全部子页面和组件状态",
                    onOpenDesignTools, leading = "☷")
            }
        }
    }
}
