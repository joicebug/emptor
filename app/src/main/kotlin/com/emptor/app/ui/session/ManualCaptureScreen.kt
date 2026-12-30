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
import androidx.activity.compose.BackHandler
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
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.emptor.app.ui.components.CalmMeta
import com.emptor.app.ui.components.CalmNote
import com.emptor.app.ui.components.CalmSection
import com.emptor.app.ui.components.EditAction
import com.emptor.app.ui.components.EditHeadline
import com.emptor.app.ui.components.EditPalette
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.ui.graphics.Color
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.stateDescription
import com.emptor.app.ui.dialogue.glass
import com.emptor.app.ui.theme.Mono
import com.emptor.app.ui.components.GlassCircleIcon
import com.emptor.app.ui.components.LineIcon
import com.emptor.app.ui.components.Mark
import com.emptor.app.ui.components.EvidenceMotif
import com.emptor.app.ui.components.MetricStrip
import com.emptor.app.ui.components.ArtActionCard
import com.emptor.app.ui.components.pressBounce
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
    var customTarget by rememberSaveable { mutableStateOf(target !in AutoReadPrefs.apps) }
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
        Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val hasService = app.captureService != null
        val recoveryPending = capture.recovering || capture.recoveryNeedsSettings
        val ready = systemEnabled && hasService && !recoveryPending
        val hasMaterials = capture.pages.isNotEmpty() || capture.shots.isNotEmpty()
        val statusBg = if (ready || capture.reading) Mono.StatusOkBg else Mono.ClayTint
        val statusFg = if (ready || capture.reading) Mono.StatusOkFg else Mono.Clay
        val statusPillLabel = when {
            capture.reading -> "读取中"
            capture.recovering -> "恢复中"
            capture.recoveryNeedsSettings || !systemEnabled -> "待授权"
            !hasService -> "未连接"
            hasMaterials -> "待保存"
            else -> "已就绪"
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            GlassCircleIcon(Mark.Back, "返回交易", Mono.Black, size = 44.dp, click = onBack)
            EditHeadline("读取页面")
        }
        Column(
            Modifier.fillMaxWidth().glass(24).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(statusBg),
                    contentAlignment = Alignment.Center,
                ) {
                    LineIcon(if (ready || capture.reading) Mark.Scan else Mark.Lock, statusFg, iconSize = 20.dp)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            when {
                                capture.recovering -> "正在恢复连接"
                                capture.recoveryNeedsSettings -> "请重新授权"
                                capture.reading -> "正在读取页面"
                                !systemEnabled -> "先开启无障碍服务"
                                !hasService -> "读屏服务未连接"
                                hasMaterials -> "已暂停，材料待保存"
                                else -> "可以开始读取了"
                            },
                            Modifier.weight(1f),
                            color = Mono.Black,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Row(
                            Modifier
                                .clip(CircleShape)
                                .background(statusBg)
                                .padding(horizontal = 9.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            LineIcon(if (ready || capture.reading) Mark.Check else Mark.Warn, statusFg, iconSize = 11.dp)
                            Text(statusPillLabel, color = statusFg, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    CalmMeta(when {
                        recoveryPending -> "恢复后将继续读取同一笔交易。"
                        capture.reading -> "浏览商品详情后，回到这里保存。"
                        !ready -> "在系统设置中开启「交易有据」即可。"
                        else -> "选择应用并开始监听，浏览后返回保存。"
                    })
                }
            }
            if (!capture.reading && !ready) {
                EditAction("打开无障碍设置", {
                    try { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                    catch (_: ActivityNotFoundException) {
                        Toast.makeText(context, "请在系统设置中搜索无障碍服务。", Toast.LENGTH_LONG).show()
                    }
                }, Modifier.fillMaxWidth())
                if (recoveryPending) {
                    TextButton(onClick = capture::stop, enabled = !capture.busy) { Text("取消恢复并停止监听") }
                }
            }
        }
        val progress = capture.pageProgress
        if (progress.captured > 0 || progress.pending > 0 || progress.written > 0) {
            MetricStrip(listOf("已采到" to progress.captured.toString(), "已写入本机" to progress.written.toString(),
                "待写入" to progress.pending.toString()))
        }
        if (progress.failed > 0) CalmNote("有 ${progress.failed} 页写入失败", "这些页面不算已保存，请回到原页面重新读取或导入截图。")
        if (progress.captured == 0 && capture.reading) CalmMeta("尚未采到有效页面。")
        if (capture.reading && capture.lastSampleEmpty) CalmMeta("最近一次采样未读到有效内容；此前已采材料仍保留，请停留或补充截图。")
        if (!capture.reading) {
            if (hasMaterials) {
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
            val canChoose = !recoveryPending && !capture.busy
            var expanded by remember(canChoose) { mutableStateOf(false) }
            BackHandler(enabled = expanded) { expanded = false }
            val angle by animateFloatAsState(if (expanded) 180f else 0f, tween(260), label = "应用列表箭头")
            val currentLabel = if (customTarget) "其他" else targets.find { it.second == target }?.first ?: "请选择"
            Column(Modifier.fillMaxWidth().glass(24).animateContentSize(tween(280))) {
                Row(
                    Modifier.fillMaxWidth()
                        .clickable(enabled = canChoose, role = Role.Button,
                            onClickLabel = if (expanded) "收起应用列表" else "选择购物应用") { expanded = !expanded }
                        .semantics { stateDescription = if (expanded) "已展开" else "已收起" }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(Mono.Slot),
                        contentAlignment = Alignment.Center,
                    ) {
                        LineIcon(Mark.Folder, Mono.Black, iconSize = 17.dp)
                    }
                    Text("购物应用", Modifier.weight(1f), color = Mono.Black, fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold)
                    Box(
                        Modifier.clip(CircleShape).background(Mono.Slot).padding(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text(currentLabel, color = Mono.Black, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }
                    LineIcon(Mark.Down, Mono.Muted, Modifier.graphicsLayer { rotationZ = angle }, iconSize = 16.dp)
                }
                if (expanded) {
                    Column(
                        Modifier.selectableGroup().padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        (targets + ("其他" to "")).forEach { (label, pkg) ->
                            val active = if (pkg.isEmpty()) customTarget else !customTarget && target == pkg
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(12.dp))
                                    .background(if (active) Mono.StatusOkBg else Color.Transparent)
                                    .selectable(selected = active, enabled = canChoose, role = Role.RadioButton) {
                                        if (!active) {
                                            customTarget = pkg.isEmpty()
                                            capture.selectTarget(pkg)
                                        }
                                        expanded = false
                                    }.padding(horizontal = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    label,
                                    Modifier.weight(1f),
                                    color = if (active) Mono.StatusOkFg else Mono.Black,
                                    fontSize = 14.sp,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                )
                                if (active) LineIcon(Mark.Check, Mono.StatusOkFg, iconSize = 16.dp)
                            }
                        }
                    }
                } else if (customTarget) {
                    OutlinedTextField(
                        value = target, onValueChange = capture::selectTarget, enabled = canChoose,
                        label = { Text("应用包名") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    )
                }
            }
            Row(Modifier.fillMaxWidth().glass(24).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("自动读取购物页面", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = EditPalette.Ink)
                    CalmMeta("切到购物应用时自动读取，关闭即停。")
                }
                Switch(
                    checked = app.autoCapture.enabled,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Mono.OnPine,
                        checkedTrackColor = Mono.Pine,
                        uncheckedThumbColor = Mono.SwitchKnob,
                        uncheckedTrackColor = Mono.SwitchOff,
                        uncheckedBorderColor = Mono.SwitchOff,
                    ),
                    onCheckedChange = { on ->
                        if (on) sessionId?.let { capture.bind(it) }
                        app.setAutoRead(on)
                    },
                    enabled = sessionId != null && !capture.busy && !recoveryPending,
                )
            }
            if (ready) EditAction(
                "开始监听",
                {
                    val id = sessionId ?: return@EditAction
                    if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                        notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                    else capture.start(id, target.trim())
                },
                Modifier.fillMaxWidth(),
                enabled = sessionId != null && !capture.busy && !recoveryPending && target.isNotBlank(),
                secondary = hasMaterials,
            )
            if (ready || app.autoCapture.enabled) CalmMeta("仅限本次会话。锁屏、切换交易或闲置 10 分钟后停止。")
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
                    Modifier.fillMaxWidth(), enabled = !capture.busy, secondary = true)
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
                    Modifier.fillMaxWidth(), enabled = !capture.busy, secondary = true,
                )
                CalmMeta(if (capture.watching) "正在收图：截几张都行，回来点「停止收集截图」再提交。" else "读不到结构时用这个：截图会先攒起来，等你回来一起提交。")
            }
        }
        if (sessionId == null) CalmMeta("请先创建交易会话。")
        capture.notice?.takeUnless { it == "读屏已停止" }?.let { CalmNote("读屏提示", it) }
    }
}

@Composable
private fun FramePreview(source: String, summary: String?) {
    CalmSection("页面预览")
    CalmNote(source, summary ?: "还没有读到内容。")
}
