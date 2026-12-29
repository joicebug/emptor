package com.emptor.app.ui.session

import android.Manifest
import android.content.Intent
import android.content.ComponentName
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.content.ActivityNotFoundException
import android.widget.Toast
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.emptor.app.EmptorApplication
import com.emptor.app.entry.AutoReadPrefs
import com.emptor.collect.service.CaptureService
import com.emptor.app.ui.components.BackRow
import com.emptor.app.ui.components.CalmMeta
import com.emptor.app.ui.components.CalmNote
import com.emptor.app.ui.components.CalmSection
import com.emptor.app.ui.components.EditAction
import com.emptor.app.ui.components.EditHeadline
import com.emptor.app.ui.components.EditPalette
import com.emptor.app.ui.components.EvidenceArt
import com.emptor.app.ui.components.EvidenceMotif
import com.emptor.app.ui.components.VisualBanner
import com.emptor.app.ui.components.MetricStrip
import com.emptor.app.ui.components.ArtActionCard
import com.emptor.collect.capture.SystemScreenshotObserver

/**
 * 读取页面：只有一个「开始监听 / 停止监听」开关。
 *
 * 默认走读屏（`A11Y_TREE`，带页面结构，能回到原文那一句）；读不到结构时用户可以截一张图，
 * 走 OCR（`IMAGE`，只有文字，定位退回整段）。来源不在入口处让用户选，而是在材料上标出来。
 */
@Composable
fun ManualCaptureScreen(app: EmptorApplication, sessionId: String?, onSaved: (String) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val capture = app.manualCapture
    val target = capture.selectedTarget
    val resolver = context.contentResolver
    val serviceComponent = remember(context.packageName) { ComponentName(context.packageName, CaptureService::class.java.name) }
    fun systemReadEnabled(): Boolean = Settings.Secure.getString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        .orEmpty().split(':').any { ComponentName.unflattenFromString(it) == serviceComponent }
    var systemEnabled by remember(serviceComponent) { mutableStateOf(systemReadEnabled()) }
    DisposableEffect(resolver, serviceComponent) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { systemEnabled = systemReadEnabled() }
        }
        resolver.registerContentObserver(Settings.Secure.getUriFor(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES), false, observer)
        systemEnabled = systemReadEnabled()
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    var customTarget by rememberSaveable { mutableStateOf(false) }
    val targets = AutoReadPrefs.targets.map { (pkg, label) -> label to pkg }
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (allowed && sessionId != null) capture.start(sessionId, target.trim())
        else if(!allowed) Toast.makeText(context,"需要允许采集通知才能开始监听。",Toast.LENGTH_LONG).show()
    }
    val photos = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if(SystemScreenshotObserver.hasFullImageAccess(context)) capture.watchScreenshot()
        else Toast.makeText(context,"需要完整照片权限，也可以直接导入截图。",Toast.LENGTH_LONG).show()
    }
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BackRow("交易", onBack)
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            EditHeadline("读取页面",Modifier.weight(1f))
            EvidenceArt(EvidenceMotif.SCAN,Modifier.size(74.dp))
        }
        VisualBanner(
            when {
                capture.reading -> "监听中"
                capture.recovering -> "服务断开 · 正在恢复"
                capture.recoveryNeedsSettings -> "需要重新授权"
                capture.pages.isNotEmpty() || capture.shots.isNotEmpty() -> "已暂停 · 材料待确认"
                else -> "开始前"
            },
            "选择应用 → 浏览页面 → 返回保存。读不到页面结构时可收集截图。",
            EvidenceMotif.SCAN,
        )

        val hasService = app.captureService != null
        val recoveryPending = capture.recovering || capture.recoveryNeedsSettings
        CalmMeta("系统授权：${if (systemEnabled) "已开启" else "未开启"} · 服务：${if (hasService) "已连接" else "未连接"}")
        val progress = capture.pageProgress
        MetricStrip(listOf("已采到" to progress.captured.toString(), "已写入本机" to progress.written.toString(),
            "待写入" to progress.pending.toString()))
        if (progress.failed > 0) CalmNote("有 ${progress.failed} 页写入失败", "这些页面不算已保存，请回到原页面重新读取或导入截图。")
        if (progress.captured == 0 && capture.reading) CalmMeta("尚未采到有效页面。")
        if (capture.reading && capture.lastSampleEmpty) CalmMeta("最近一次采样未读到有效内容；此前已采材料仍保留，请停留或补充截图。")
        if (!capture.reading) {
            if (capture.pages.isNotEmpty() || capture.shots.isNotEmpty()) {
                CalmNote(
                    "已读 ${capture.pages.size} 页 · 待提交截图 ${capture.shots.size} 张",
                    "已经写入本机的材料仍保留。可先确认保存，也可恢复同一目标的监听。",
                )
                EditAction(
                    "保存本次已采材料",
                    { capture.saveAll(onSaved) },
                    Modifier.fillMaxWidth(),
                    enabled = !capture.busy,
                )
                CalmSection("继续读取")
            }
            if (!systemEnabled || !hasService) {
                CalmMeta("只需开启服务开关，无需勾选系统“无障碍快捷方式”悬浮球，以免遮挡页面。")
            }
            if (!systemEnabled || !hasService || capture.recoveryNeedsSettings || capture.recovering) EditAction("打开系统无障碍设置", {
                try { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                catch (_: ActivityNotFoundException) { Toast.makeText(context,"请在系统设置中搜索无障碍服务。",Toast.LENGTH_LONG).show() }
            }, Modifier.fillMaxWidth())
            if (capture.recovering || capture.recoveryNeedsSettings) {
                CalmMeta("重新开启「交易有据」后将恢复同一笔交易的监听。")
                TextButton(onClick = capture::stop, enabled = !capture.busy) { Text("取消恢复并停止监听") }
            }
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
                                    if (!recoveryPending && !capture.busy) {
                                        customTarget = pkg.isEmpty()
                                        capture.selectTarget(pkg)
                                    }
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
            if (customTarget) OutlinedTextField(value = target, onValueChange = { capture.selectTarget(it) }, enabled = !recoveryPending && !capture.busy, label = { Text("应用包名") },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            CalmSection("自动读取")
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("切到购物应用就自动读", fontSize = 15.sp, color = EditPalette.Ink)
                    CalmMeta("开着的时候状态栏有常驻提示；关掉立刻停。")
                }
                Switch(
                    checked = app.autoCapture.enabled,
                    onCheckedChange = { on ->
                        if (on) sessionId?.let { capture.bind(it) }
                        app.setAutoRead(on)
                    },
                    enabled = sessionId != null && !capture.busy && !recoveryPending,
                )
            }
            EditAction("开始监听", {
                val id = sessionId ?: return@EditAction
                if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                    notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                else capture.start(id, target.trim())
            }, Modifier.fillMaxWidth(), enabled = sessionId != null && !capture.busy && !recoveryPending && target.isNotBlank())
            CalmMeta("监听只在本次会话内有效；灭屏、切换交易或 10 分钟无操作即停止。")
        } else {
            CalmMeta("收到截图 ${capture.shots.size} 张 · 尚未确认提交")
            ArtActionCard("打开目标应用","浏览后点击系统采集通知或返回本应用",EvidenceMotif.SCAN) {
                try {
                    val launch=context.packageManager.getLaunchIntentForPackage(target.trim())
                    if(launch!=null) context.startActivity(launch)
                    else Toast.makeText(context,"无法直接打开目标应用，请从桌面打开。",Toast.LENGTH_LONG).show()
                } catch(_:ActivityNotFoundException) { Toast.makeText(context,"目标应用不可用，请从桌面打开。",Toast.LENGTH_LONG).show() }
                catch(_:SecurityException) { Toast.makeText(context,"系统限制了启动目标应用，请从桌面打开。",Toast.LENGTH_LONG).show() }
            }
            if (capture.frame != null) FramePreview("来源：页面读取", capture.frame?.summary)
            else CalmNote("还没读到内容", "切到目标应用，打开要核对的那一页，再回到这里。")
            CalmNote("采集覆盖提醒", "只统计实际采到的页面快照，快滑可能跳过中间内容。请在商品详情、规格和关键承诺处停留，返回确认预览；遗漏可重读或导入截图。")
            EditAction(
                buildString {
                    append("保存本次所有材料")
                    val parts = listOfNotNull(
                        capture.pages.size.takeIf { it > 0 }?.let { "$it 页" },
                        capture.shots.size.takeIf { it > 0 }?.let { "$it 张截图" },
                    )
                    if (parts.isNotEmpty()) append("（${parts.joinToString(" + ")}）")
                },
                { capture.saveAll(onSaved) },
                Modifier.fillMaxWidth(),
                enabled = (capture.pages.isNotEmpty() || capture.shots.isNotEmpty()) && !capture.busy,
            )
            EditAction("停止监听", capture::stop, Modifier.fillMaxWidth(), enabled = !capture.busy, secondary = true)
            if (capture.shots.isNotEmpty()) {
                CalmNote("已收到 ${capture.shots.size} 张截图", "截图先攒着不提交，一起核对才有对照。点下面的按钮一次性入库。")
                EditAction("提交这 ${capture.shots.size} 张截图", { capture.submitShots(onSaved) },
                    Modifier.fillMaxWidth(), enabled = !capture.busy)
                EditAction("清空截图", capture::cancelShots, Modifier.fillMaxWidth(), enabled = !capture.busy, secondary = true)
            } else {
                EditAction(
                    if (capture.watching) "停止收集截图" else "截图自动读取",
                    {
                        if (capture.watching) capture.cancelShots()
                        else if (SystemScreenshotObserver.hasFullImageAccess(context)) capture.watchScreenshot()
                        else photos.launch(when {
                            Build.VERSION.SDK_INT >= 34 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
                            Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES)
                            else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
                        })
                    },
                    Modifier.fillMaxWidth(), enabled = !capture.busy,
                )
                CalmMeta(if (capture.watching) "正在收图：截几张都行，回来点「停止收集截图」再提交。" else "读不到结构时用这个：截图会先攒起来，等你回来一起提交。")
            }
        }
        if (sessionId == null) CalmMeta("请先创建交易会话。")
        capture.notice?.let { CalmNote("读屏提示", it) }
    }
}

@Composable
private fun FramePreview(source: String, summary: String?) {
    CalmSection("页面预览")
    CalmNote(source, summary ?: "还没有读到内容。")
}
