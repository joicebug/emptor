package com.emptor.app.ui.session


import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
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
import com.emptor.app.ui.components.EditCard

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
    var showNew by rememberSaveable { mutableStateOf(false) }
    val hasSession = !sessionId.isNullOrBlank()
    LaunchedEffect(sessionId) {
        if (hasSession) { showNew = false; title = "" }
    }

    Column(
        Modifier.verticalScroll(rememberScrollState())
            .padding(start = 22.dp, end = 22.dp, top = 22.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            EditHeadline("交易会话")
        }

        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
            if (hasSession) EditCard(Modifier.fillMaxWidth()) {
                CalmSection("当前交易", "进行中")
                CalmMeta("会话编号：${sessionId.orEmpty()}")
                EditAction("查看待确认事项", onOpenDecisions, Modifier.fillMaxWidth())
                EditAction("添加材料", onOpenMaterials, Modifier.fillMaxWidth(), secondary = true)
            }
            if (!recoverableSessionId.isNullOrBlank()) {
                EditAction(
                    if (hasSession) "切换回上次交易" else "继续上次交易",
                    onRestoreSavedSession,
                    Modifier.fillMaxWidth(), secondary = hasSession,
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (hasSession && !showNew) {
                EditAction("新建交易", { showNew = true }, Modifier.fillMaxWidth(), secondary = true)
            } else {
            CalmSection("新建交易")
            CalmMeta("一笔交易对应一个会话")
            OutlinedTextField(
                value = title, onValueChange = { title = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("本次交易名称") },
                placeholder = { Text("填写实际交易的名称") },
            )
            EditAction(
                "创建交易",
                onClick = { if (title.isNotBlank()) onCreateSession(title) },
                modifier = Modifier.fillMaxWidth(),
                enabled = title.isNotBlank(),
            )
            }
            sessionNotice?.let { CalmMeta(it) }
        }

        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            CalmSection("读屏与权限")
            if (hasSession) {
                CalmRow(if (screenReadEnabled) "查看读屏预览" else "读取页面",
                    if (screenReadEnabled) "正在读取" else "未开启 · 仅手动授权后读取",
                    onToggleScreenRead, leading = "▧")
            }
            screenReadNotice?.let { CalmMeta(it) }
            CalmRow(
                "屏幕读取与隐私",
                "权限与自动停止说明",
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
