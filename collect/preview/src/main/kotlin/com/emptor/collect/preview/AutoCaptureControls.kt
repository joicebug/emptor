package com.emptor.collect.preview

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.emptor.collect.service.AutoCaptureOptions
import com.emptor.collect.service.isAutoApp

@Composable
internal fun AutoCaptureCard(
    preview: CapturePreviewApp,
    onConfigure: () -> Unit,
    onAccessibilitySettings: () -> Unit,
    onNotificationSettings: () -> Unit,
) {
    val enabled = preview.autoCapture.enabled
    val service = preview.captureService
    val status = when {
        !enabled -> "选好平台后，打开它就会自动保存可读取的页面原文。"
        service == null -> "请在系统设置启用「交易有据 · 采集」无障碍服务。"
        !service.canNotify() -> "请允许通知，以便在自动采集时暂停。"
        preview.autoReadingTarget != null -> "采集中 · " + preview.autoReadingTarget
        else -> "等待进入已选平台。"
    }
    OutlinedCard {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("自动采集", style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
            Text(status)
            when {
                enabled && service == null -> Button(onClick = onAccessibilitySettings) { Text("打开无障碍设置") }
                enabled && service?.canNotify() == false -> Button(onClick = onNotificationSettings) { Text("打开通知设置") }
                !enabled -> Button(onClick = onConfigure, enabled = !preview.busy) { Text("设置自动采集") }
            }
            if (enabled) {
                OutlinedButton(onClick = onConfigure) { Text("修改采集范围") }
                TextButton(onClick = { preview.configureAutoCapture(preview.autoCapture.copy(enabled = false)) }) {
                    Text("暂停自动采集")
                }
            }
        }
    }
}

@Composable
internal fun AutoCaptureDialog(
    options: AutoCaptureOptions,
    hostPackage: String,
    onClose: () -> Unit,
    onSave: (AutoCaptureOptions) -> Unit,
) {
    var selected by remember(options) { mutableStateOf(options.apps.intersect(SHOPPING_PLATFORMS.keys)) }
    var extraApps by rememberSaveable { mutableStateOf((options.apps - SHOPPING_PLATFORMS.keys).joinToString("\n")) }
    var miniPrograms by rememberSaveable { mutableStateOf(options.wechatMiniPrograms.joinToString("\n")) }
    val extra = extraApps.split(Regex("[\\s,，]+")).filter(String::isNotBlank).toSet()
    val titles = miniPrograms.lineSequence().map(String::trim).filter(String::isNotBlank).toSet()
    val validApps = extra.all { isAutoApp(it, hostPackage) }
    val validTitles = titles.all { it.length <= 80 }
    val hasTarget = selected.isNotEmpty() || extra.isNotEmpty() || titles.isNotEmpty()

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("设置自动采集") },
        text = {
            Column(
                Modifier.heightIn(max = 420.dp).imePadding().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text("仅保存所选平台的可见原文到本机。")
                SHOPPING_PLATFORMS.entries.chunked(2).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { (pkg, label) ->
                            FilterChip(
                                selected = pkg in selected,
                                onClick = { selected = if (pkg in selected) selected - pkg else selected + pkg },
                                label = { Text(label) },
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = extraApps,
                    onValueChange = { extraApps = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("其他购物 App 包名") },
                    maxLines = 3,
                    isError = !validApps,
                    supportingText = {
                        Text(if (validApps) "可选，每行一个" else "请填写购物 App 的包名，微信小程序在下方填写")
                    },
                )
                OutlinedTextField(
                    value = miniPrograms,
                    onValueChange = { miniPrograms = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("微信小程序名称") },
                    maxLines = 3,
                    isError = !validTitles,
                    supportingText = { Text(if (validTitles) "可选，填写页面顶部显示的全名，每行一个" else "每个名称最多 80 字") },
                )
                if (!hasTarget) Text("请先选择至少一个平台。")
            }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("取消") } },
        confirmButton = {
            Button(
                enabled = validApps && validTitles && hasTarget,
                onClick = { onSave(AutoCaptureOptions(true, selected + extra, titles)) },
            ) { Text("保存并开启") }
        },
    )
}
