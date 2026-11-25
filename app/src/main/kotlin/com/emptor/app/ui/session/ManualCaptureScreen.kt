package com.emptor.app.ui.session

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.emptor.app.EmptorApplication
import com.emptor.app.ui.components.BackRow
import com.emptor.app.ui.components.CalmMeta
import com.emptor.app.ui.components.CalmNote
import com.emptor.app.ui.components.CalmRow
import com.emptor.app.ui.components.CalmSection
import com.emptor.app.ui.components.EditAction
import com.emptor.app.ui.components.EditHeadline
import com.emptor.collect.capture.SystemScreenshotObserver

@Composable
fun ManualCaptureScreen(app: EmptorApplication, sessionId: String?, onSaved: (String) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val capture = app.manualCapture
    var target by rememberSaveable { mutableStateOf("com.android.chrome") }
    val targets = listOf("Chrome" to "com.android.chrome", "京东" to "com.jingdong.app.mall",
        "淘宝" to "com.taobao.taobao", "闲鱼" to "com.taobao.idlefish", "微信" to "com.tencent.mm")
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (allowed && sessionId != null) capture.start(sessionId, target.trim())
    }
    val photos = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        capture.watchScreenshot(onSaved)
    }
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BackRow("会话", onBack)
        EditHeadline("读取页面")
        CalmNote(
            if (capture.reading) "读屏正在运行" else if (app.captureService != null) "已授权 · 等待开启" else "需要无障碍授权",
            "仅读取你选定的应用。返回这里预览并保存一页，灭屏、切换交易或 10 分钟无操作即停止。",
        )
        if (app.captureService == null) EditAction("开启系统无障碍权限", {
            context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }, Modifier.fillMaxWidth())
        if (!capture.reading) {
            CalmSection("选择目标应用")
            targets.forEach { (label, pkg) ->
                CalmRow(label, if (target == pkg) "已选择" else "点击选择", { target = pkg },
                    leading = if (target == pkg) "✓" else "○")
            }
            OutlinedTextField(value = target, onValueChange = { target = it }, label = { Text("应用包名") },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            EditAction("开启读屏", {
                val id = sessionId ?: return@EditAction
                if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                    notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                else capture.start(id, target.trim())
            }, Modifier.fillMaxWidth(), enabled = sessionId != null && app.captureService != null && !capture.busy)
        } else {
            CalmSection("页面预览")
            CalmNote("已读取的内容", capture.frame?.summary ?: "请切换到目标应用，滑动页面后返回。")
            EditAction("保存这一页并核对", { capture.save(onSaved) }, Modifier.fillMaxWidth(),
                enabled = capture.frame != null && !capture.busy && !capture.watching)
            EditAction(if (capture.watching) "正在等待下一张截图" else "接收下一张系统截图", {
                if (SystemScreenshotObserver.hasFullImageAccess(context)) capture.watchScreenshot(onSaved)
                else photos.launch(when {
                    Build.VERSION.SDK_INT >= 34 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
                    Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES)
                    else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
                })
            }, Modifier.fillMaxWidth(), enabled = !capture.busy && !capture.watching)
            EditAction("停止读屏", capture::stop, Modifier.fillMaxWidth(), enabled = !capture.busy)
        }
        if (sessionId == null) CalmMeta("请先创建交易会话。")
        capture.notice?.let { CalmMeta(it) }
    }
}
