package com.emptor.app.ui.session

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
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
    val context = LocalContext.current
    Column(
        Modifier.verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        BackRow("会话", onBack)
        EditHeadline("屏幕读取与隐私")
        CalmNote(
            if (screenReadEnabled) "已请求开启屏幕读取" else "未请求开启屏幕读取",
            "这里显示的是会话开关意向，不是系统无障碍服务的实时状态。请在系统设置核实权限；你可以随时请求关闭。",
        )
        CalmSection("使用说明")
        CalmNote("避免遮挡页面", "只需开启服务开关即可，无需勾选系统“无障碍快捷方式”悬浮球，以免遮挡页面。")
        CalmNote("授权由你决定", "系统可能要求允许辅助功能访问。未授权时仍可以手动上传图片或粘贴文字。")
        CalmNote("自动停止", "连续 10 分钟没有操作时，屏幕读取会停止；当前交易会话不会因此结束。")
        EditAction(
            "打开系统无障碍设置",
            { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
            Modifier.fillMaxWidth(),
        )
        EditAction(
            if (screenReadEnabled) "关闭屏幕读取" else "尝试开启屏幕读取",
            onToggle, Modifier.fillMaxWidth(), enabled = canToggle,
        )
        if (!canToggle) CalmMeta("请先在会话页创建交易，再开启屏幕读取。")
        screenReadNotice?.let { CalmNote("操作提示", it) }
        CalmMeta("是否能够启动采集，以系统权限和当前设备支持情况为准。")
    }
}
