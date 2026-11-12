package com.emptor.app.ui.session

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.emptor.app.ui.components.BackRow
import com.emptor.app.ui.components.CalmMeta
import com.emptor.app.ui.components.CalmNote
import com.emptor.app.ui.components.CalmSection
import com.emptor.app.ui.components.EditAction
import com.emptor.app.ui.components.EditHeadline

/** End-user permissions explanation. No team names or development-only placeholders. */
@Composable
fun ScreenPermissionScreen(
    screenReadEnabled: Boolean,
    screenReadNotice: String?,
    canToggle: Boolean,
    onToggle: () -> Unit,
    onBack: () -> Unit,
) {
    Column(
        Modifier.verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        BackRow("会话", onBack)
        EditHeadline("屏幕读取与隐私")
        CalmNote(
            if (screenReadEnabled) "已开启屏幕读取" else "屏幕读取已关闭",
            "只有你明确开启后，才会尝试读取屏幕上的交易信息。你可以随时关闭。",
        )
        CalmSection("使用说明")
        CalmNote("授权由你决定", "系统可能要求允许辅助功能访问。未授权时仍可以手动上传图片或粘贴文字。")
        CalmNote("自动停止", "连续 10 分钟没有操作时，屏幕读取会停止；当前交易会话不会因此结束。")
        EditAction(
            if (screenReadEnabled) "关闭屏幕读取" else "尝试开启屏幕读取",
            onToggle, Modifier.fillMaxWidth(), enabled = canToggle,
        )
        if (!canToggle) CalmMeta("请先在会话页创建交易，再开启屏幕读取。")
        screenReadNotice?.let { CalmNote("操作提示", it) }
        CalmMeta("是否能够启动采集，以系统权限和当前设备支持情况为准。")
    }
}
