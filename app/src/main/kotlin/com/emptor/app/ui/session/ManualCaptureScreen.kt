package com.emptor.app.ui.session

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.TextButton
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.emptor.app.ui.components.EditPalette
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
    var customTarget by rememberSaveable { mutableStateOf(false) }
    // 两种取数方式分开：读屏（A11Y_TREE，带结构）与截图（IMAGE，只有 OCR 文字）
    var mode by rememberSaveable { mutableStateOf("READ") }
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
            "两种方式任选其一",
            "读屏抓取读的是页面结构，能定位到原文那一句；截图识别只把图片里的文字读出来，定位不到原文。材料清单里会标出来源。",
        )

        CalmSection("选择方式")
        Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ModeCard("读屏抓取", "带页面结构 · 推荐", mode == "READ") { mode = "READ" }
            ModeCard("截图识别", "只有文字 · 兜底", mode == "SHOT") { mode = "SHOT" }
        }

        if (mode == "READ") {
            CalmNote(
                if (capture.reading) "读屏正在运行"
                else if (app.captureService != null) "已授权 · 等待开启"
                else "需要无障碍授权",
                "仅读取所选应用；灭屏、切换交易或 10 分钟无操作即停止。",
            )
            if (app.captureService == null) EditAction("开启系统无障碍权限", {
                context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }, Modifier.fillMaxWidth())
            if (!capture.reading) {
                CalmSection("选择要读取的应用")
                Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    (targets + ("其他" to "")).chunked(2).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { (label, pkg) ->
                                val active = if (pkg.isEmpty()) customTarget else !customTarget && target == pkg
                                val shape = RoundedCornerShape(12.dp)
                                Column(Modifier.weight(1f).heightIn(min = 52.dp).clip(shape)
                                    .background(if (active) EditPalette.Mint else EditPalette.Cream)
                                    .border(1.dp, if (active) EditPalette.Forest else EditPalette.Outline, shape)
                                    .selectable(selected = active, role = Role.RadioButton, onClick = {
                                        customTarget = pkg.isEmpty()
                                        target = pkg
                                    }).padding(12.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center) {
                                    Text(if (active) "✓  $label" else label, fontSize = 15.sp,
                                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                        color = EditPalette.Ink)
                                }
                            }
                        }
                    }
                }
                if (customTarget) OutlinedTextField(value = target, onValueChange = { target = it }, label = { Text("应用包名") },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                EditAction("开启读屏", {
                    val id = sessionId ?: return@EditAction
                    if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                        notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                    else capture.start(id, target.trim())
                }, Modifier.fillMaxWidth(), enabled = sessionId != null && app.captureService != null && !capture.busy && target.isNotBlank())
                CalmMeta("开启后切换到目标应用，返回这里预览并保存。")
            } else {
                FramePreview("来源：读屏抓取 · 页面结构", capture.frame?.summary)
                EditAction("保存这一页并核对", { capture.save(onSaved) }, Modifier.fillMaxWidth(),
                    enabled = capture.frame != null && !capture.busy)
                EditAction("停止读屏", capture::stop, Modifier.fillMaxWidth(), enabled = !capture.busy, secondary = true)
            }
        } else {
            CalmNote("截图识别", "先自己截一张图（或从相册里选），这里只读文字；原文定位会退回整段文字。")
            if (capture.watching) {
                EditAction("取消等待截图", capture::cancelWatch, Modifier.fillMaxWidth(),
                    enabled = !capture.busy, secondary = true)
            } else EditAction("接收下一张系统截图", {
                if (SystemScreenshotObserver.hasFullImageAccess(context)) capture.watchScreenshot(onSaved)
                else photos.launch(when {
                    Build.VERSION.SDK_INT >= 34 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
                    Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES)
                    else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
                })
            }, Modifier.fillMaxWidth(), enabled = !capture.busy)
            if (capture.frame != null) {
                FramePreview("来源：截图识别 · OCR 文字", capture.frame?.summary)
                EditAction("保存这一页并核对", { capture.save(onSaved) }, Modifier.fillMaxWidth(),
                    enabled = !capture.busy)
            } else CalmMeta("收到截图后，这里会显示识别出的文字。")
        }
        if (sessionId == null) CalmMeta("请先创建交易会话。")
        capture.notice?.let { CalmMeta(it) }
    }
}

@Composable
private fun RowScope.ModeCard(title: String, hint: String, active: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Column(Modifier.weight(1f).heightIn(min = 64.dp).clip(shape)
        .background(if (active) EditPalette.Mint else EditPalette.Cream)
        .border(1.dp, if (active) EditPalette.Forest else EditPalette.Outline, shape)
        .selectable(selected = active, role = Role.RadioButton, onClick = onClick).padding(12.dp),
        verticalArrangement = Arrangement.Center) {
        Text((if (active) "✓  " else "") + title, fontSize = 15.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal, color = EditPalette.Ink)
        Text(hint, fontSize = 12.sp, color = EditPalette.Ink.copy(alpha = 0.66f))
    }
}

@Composable
private fun FramePreview(source: String, summary: String?) {
    CalmSection("页面预览")
    CalmNote(source, summary ?: "还没有读到内容。")
}
