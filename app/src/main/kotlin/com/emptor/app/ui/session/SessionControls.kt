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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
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
import com.emptor.app.ui.DataState
import com.emptor.app.ui.UiStatus
import com.emptor.engine.api.SessionInfo

/** 会话页按“状态 → 操作 → 设置”组织。 */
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
    history: DataState<List<SessionInfo>> = DataState(UiStatus.EMPTY),
    changing: Boolean = false,
    onSelectSession: (String) -> Unit = {},
    onRefreshHistory: () -> Unit = {},
    onEndSession: () -> Unit = {},
    modelSettings: @Composable () -> Unit = {},
) {
    var title by remember { mutableStateOf("") }
    var showNew by rememberSaveable { mutableStateOf(false) }
    var confirmEnd by remember { mutableStateOf(false) }
    val hasSession = !sessionId.isNullOrBlank()
    val current = history.value.orEmpty().firstOrNull { it.sessionId == sessionId }
    val ended = current?.endedAt != null
    if (confirmEnd) AlertDialog(
        onDismissRequest = { confirmEnd = false },
        title = { Text("结束本次交易？") },
        text = { Text("结束后保留材料与确认记录，但不再接受新的材料或反馈。") },
        confirmButton = { TextButton(onClick = { confirmEnd = false; onEndSession() }) { Text("结束交易") } },
        dismissButton = { TextButton(onClick = { confirmEnd = false }) { Text("取消") } },
    )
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
                CalmSection(current?.title ?: "当前交易", if (ended) "已结束" else "进行中")
                EditAction("查看待确认事项", onOpenDecisions, Modifier.fillMaxWidth())
                EditAction(if (ended) "查看材料" else "添加材料", onOpenMaterials, Modifier.fillMaxWidth(), secondary = true)
                if (!ended) TextButton(enabled = !changing, onClick = { confirmEnd = true }) { Text("结束交易") }
            }
            if (!recoverableSessionId.isNullOrBlank() && history.value.orEmpty().isEmpty()) {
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
                enabled = title.isNotBlank() && !changing,
            )
            }
            sessionNotice?.let { CalmMeta(it) }
        }

        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            CalmSection("读屏与权限")
            if (hasSession && !ended) {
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

        CalmSection("交易历史", "${history.value.orEmpty().size} 笔")
        when (history.status) {
            UiStatus.LOADING -> CalmMeta("正在读取交易记录")
            UiStatus.ERROR -> { CalmMeta(history.message ?: "读取失败"); EditAction("重新读取", onRefreshHistory, Modifier.fillMaxWidth(), secondary = true) }
            else -> {
                if (history.value.orEmpty().isEmpty()) CalmMeta("暂无历史交易")
                var visibleHistory by remember { mutableStateOf(20) }
                history.value.orEmpty().take(visibleHistory).forEach { row ->
                    CalmRow(row.title.ifBlank { "未命名交易" },
                        (if (row.sessionId == sessionId) "当前 · " else "") +
                            (if (row.endedAt != null) "已结束" else "进行中") + " · " +
                            java.text.DateFormat.getDateInstance().format(java.util.Date(row.createdAt)),
                        { if (!changing) onSelectSession(row.sessionId) }, leading = if (row.sessionId == sessionId) "✓" else "○")
                }
                if (history.value.orEmpty().size > visibleHistory) {
                    EditAction("显示更多交易", { visibleHistory += 20 }, Modifier.fillMaxWidth(), secondary = true)
                }
            }
        }
        CalmSection("设置")
        modelSettings()

    }
}
