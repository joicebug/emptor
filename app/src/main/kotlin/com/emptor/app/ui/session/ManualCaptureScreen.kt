package com.emptor.app.ui.session

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.emptor.app.EmptorApplication
import com.emptor.app.entry.AutoReadPrefs
import com.emptor.app.ui.components.ceramicCta
import com.emptor.app.ui.components.GlassCircleIcon
import com.emptor.app.ui.components.LineIcon
import com.emptor.app.ui.components.Mark
import com.emptor.app.ui.components.ceramicPill
import com.emptor.app.ui.components.ceramicSubcard
import com.emptor.app.ui.components.insetSlot
import com.emptor.app.ui.components.pressBounce
import com.emptor.app.ui.dialogue.glass
import com.emptor.app.ui.theme.Mono
import com.emptor.collect.capture.SystemScreenshot
import com.emptor.collect.capture.SystemScreenshotObserver
import com.emptor.collect.service.CaptureFrame
import com.emptor.collect.service.CaptureService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 极净瓷白 · 读取页面（完全摒弃旧绿靶心大图与大块绿底，平板横屏限宽居中）。
 *
 * 精确拆分并可视化展示：读屏含截图 X 份 / 纯文本 Y 份 / 相册截图 Z 张，
 * 下方直接横向陈列缩略图与文本摘要卡，点击即可放大核验。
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
    var previewBytes by remember { mutableStateOf<Pair<String, ByteArray>?>(null) }
    var previewFilePath by remember { mutableStateOf<Pair<String, String>?>(null) }
    var previewText by remember { mutableStateOf<Pair<String, String>?>(null) }
    var previewUri by remember { mutableStateOf<Pair<String, Uri>?>(null) }

    val targets = AutoReadPrefs.targets.map { (pkg, label) -> label to pkg }
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (allowed && sessionId != null) capture.start(sessionId, target.trim())
        else if (!allowed) Toast.makeText(context, "需要允许采集通知才能开始监听。", Toast.LENGTH_LONG).show()
    }
    val photos = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (SystemScreenshotObserver.hasFullImageAccess(context)) capture.watchScreenshot()
        else Toast.makeText(context, "需要完整照片权限，也可以直接导入截图。", Toast.LENGTH_LONG).show()
    }

    val pages = capture.pages
    val pageShotPaths = capture.pageScreenshots
    val shots = capture.shots
    val pagesWithShot = remember(pages, pageShotPaths) {
        pages.count { pageShotPaths[it.capturedAt] != null || it.tree.previewScreenshotPng != null }
    }
    val pagesTextOnly = remember(pages, pagesWithShot) { (pages.size - pagesWithShot).coerceAtLeast(0) }
    val totalShots = pagesWithShot + shots.size
    val totalMaterials = pages.size + shots.size
    val progress = capture.pageProgress

    val hasService = app.captureService != null
    val recoveryPending = capture.recovering || capture.recoveryNeedsSettings
    val ready = systemEnabled && hasService && !recoveryPending
    val hasMaterials = totalMaterials > 0
    val statusDotColor = when {
        capture.reading -> Mono.StatusOkFg
        ready -> Mono.Black
        else -> Mono.Clay
    }
    val statusBadgeText = when {
        capture.reading -> "读取中"
        capture.recovering -> "恢复中"
        capture.recoveryNeedsSettings || !systemEnabled -> "待授权"
        !hasService -> "未连接"
        hasMaterials -> "待保存"
        else -> "已就绪"
    }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier
                .widthIn(max = 720.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 单行极简顶栏
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                GlassCircleIcon(Mark.Back, "返回", Mono.Black, size = 38.dp, click = onBack)
                Text(
                    "读取页面",
                    Modifier.weight(1f),
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = Mono.Black,
                )
                Row(
                    Modifier
                        .clip(CircleShape)
                        .background(if (ready || capture.reading) Mono.Slot else Mono.ClayTint)
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Box(Modifier.size(6.dp).clip(CircleShape).background(statusDotColor))
                    Text(
                        statusBadgeText,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (ready || capture.reading) Mono.Black else Mono.Clay,
                    )
                }
            }

            // 核心状态卡（极净黑白 + 纤细线性图标）
            Column(
                Modifier.fillMaxWidth().glass(24).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(Mono.Slot),
                        contentAlignment = Alignment.Center,
                    ) {
                        LineIcon(
                            if (ready || capture.reading) Mark.Scan else Mark.Lock,
                            if (ready || capture.reading) Mono.Black else Mono.Clay,
                            iconSize = 18.dp,
                        )
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            when {
                                capture.recovering -> "正在恢复连接"
                                capture.recoveryNeedsSettings -> "需要重新开启无障碍"
                                capture.reading -> "正在监听目标应用"
                                !systemEnabled -> "请先开启无障碍服务"
                                !hasService -> "等待读屏服务连接"
                                hasMaterials -> "已采集 $totalMaterials 份材料，等待保存"
                                else -> "选好购物应用即可开始"
                            },
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Mono.Black,
                        )
                        Text(
                            when {
                                capture.reading -> "切到购物应用浏览，顶部会显示随身核对微胶囊"
                                !ready -> "系统设置 → 已下载的应用 → 交易有据"
                                hasMaterials -> "含截图 $totalShots 张 · 纯文本 $pagesTextOnly 份"
                                else -> "自动读屏并同步截图，返回即可预览与 AI 提纯"
                            },
                            fontSize = 12.sp,
                            color = Mono.Muted,
                        )
                    }
                }
                if (!capture.reading && !ready) {
                    CeramicCtaButton(
                        label = "打开无障碍设置",
                        icon = Mark.Out,
                        onClick = {
                            try {
                                context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                            } catch (_: ActivityNotFoundException) {
                                Toast.makeText(context, "请在系统设置中搜索无障碍服务。", Toast.LENGTH_LONG).show()
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (recoveryPending) {
                        TextButton(onClick = capture::stop, enabled = !capture.busy) {
                            Text("取消恢复并停止监听", color = Mono.Muted, fontSize = 12.sp)
                        }
                    }
                }
            }

            // 采集计数与图文预览区（清晰说明几张截图、几份文本，并可直接点开预览）
            if (hasMaterials || progress.failed > 0 || progress.written > 0) {
                Column(
                    Modifier.fillMaxWidth().glass(24).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            "本轮材料 · $totalMaterials 份",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = Mono.Black,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (totalShots > 0) {
                                CountChip("截图 $totalShots 张")
                            }
                            if (pagesTextOnly > 0) {
                                CountChip("纯文本 $pagesTextOnly 份")
                            }
                            if (progress.written > 0) {
                                CountChip("已落盘 ${progress.written}")
                            }
                        }
                    }
                    if (progress.failed > 0) {
                        Text(
                            "有 ${progress.failed} 页写入失败，请停留片刻重采或导入截图。",
                            fontSize = 11.sp,
                            color = Mono.Clay,
                        )
                    }
                    if (hasMaterials) {
                        LazyRow(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            itemsIndexed(pages, key = { i, p -> "p_${p.capturedAt}_$i" }) { idx, page ->
                                val png = page.tree.previewScreenshotPng
                                val shotPath = pageShotPaths[page.capturedAt]
                                val hasShot = shotPath != null || png != null
                                CapturedPageThumbCard(
                                    index = idx + 1,
                                    page = page,
                                    pngBytes = png,
                                    pngFilePath = shotPath,
                                    onClick = {
                                        when {
                                            shotPath != null -> previewFilePath = "第 ${idx + 1} 份 · 截图+文本" to shotPath
                                            png != null -> previewBytes = "第 ${idx + 1} 份 · 截图+文本" to png
                                            else -> previewText = "第 ${idx + 1} 份 · 纯文本" to cleanCaptureSummary(page.summary, maxLines = 40)
                                        }
                                    },
                                )
                            }
                            itemsIndexed(shots, key = { i, s -> "s_${s.uri}_$i" }) { idx, shot ->
                                CapturedShotThumbCard(
                                    index = idx + 1,
                                    shot = shot,
                                    onClick = { previewUri = "相册截图 ${idx + 1}" to shot.uri },
                                )
                            }
                        }
                    }
                }
            }

            if (!capture.reading) {
                if (hasMaterials) {
                    CeramicCtaButton(
                        label = "保存本次 $totalMaterials 份材料（截图 $totalShots 张 · 文本 $pagesTextOnly 份）",
                        icon = Mark.Check,
                        enabled = !capture.busy,
                        onClick = { capture.saveAll(onSaved) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                // 购物应用折叠选择卡（极净黑白）
                val canChoose = !recoveryPending && !capture.busy
                var expanded by remember(canChoose) { mutableStateOf(false) }
                BackHandler(enabled = expanded) { expanded = false }
                val angle by animateFloatAsState(if (expanded) 180f else 0f, tween(240), label = "app-arrow")
                val currentLabel = if (customTarget) "其他" else targets.find { it.second == target }?.first ?: "请选择"
                Column(Modifier.fillMaxWidth().glass(24).animateContentSize(tween(240))) {
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable(enabled = canChoose, role = Role.Button) { expanded = !expanded }
                            .semantics { stateDescription = if (expanded) "已展开" else "已收起" }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(Mono.Slot),
                            contentAlignment = Alignment.Center,
                        ) {
                            LineIcon(Mark.Folder, Mono.Black, iconSize = 16.dp)
                        }
                        Text("购物应用", Modifier.weight(1f), color = Mono.Black, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Box(Modifier.clip(CircleShape).background(Mono.Slot).padding(horizontal = 10.dp, vertical = 4.dp)) {
                            Text(currentLabel, color = Mono.Black, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        }
                        LineIcon(Mark.Down, Mono.Muted, Modifier.graphicsLayer { rotationZ = angle }, iconSize = 15.dp)
                    }
                    if (expanded) {
                        Column(
                            Modifier.selectableGroup().padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            (targets + ("其他" to "")).forEach { (label, pkg) ->
                                val active = if (pkg.isEmpty()) customTarget else !customTarget && target == pkg
                                Row(
                                    Modifier.fillMaxWidth().heightIn(min = 42.dp).clip(RoundedCornerShape(12.dp))
                                        .background(if (active) Mono.Slot else Color.Transparent)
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
                                        color = Mono.Black,
                                        fontSize = 14.sp,
                                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                    )
                                    if (active) LineIcon(Mark.Check, Mono.Black, iconSize = 15.dp)
                                }
                            }
                        }
                    } else if (customTarget) {
                        OutlinedTextField(
                            value = target,
                            onValueChange = capture::selectTarget,
                            enabled = canChoose,
                            label = { Text("应用包名") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                        )
                    }
                }

                // 自动读取开关行
                Row(
                    Modifier.fillMaxWidth().glass(24).padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(Mono.Slot),
                        contentAlignment = Alignment.Center,
                    ) {
                        LineIcon(Mark.Sliders, Mono.Black, iconSize = 16.dp)
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text("切到应用自动读取", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Mono.Black)
                        Text("仅在当前会话生效，关闭即停", fontSize = 11.sp, color = Mono.Muted)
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

                if (ready) {
                    if (hasMaterials) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .ceramicPill(50)
                                .pressBounce(enabled = sessionId != null && !capture.busy && target.isNotBlank()) {
                                    val id = sessionId ?: return@pressBounce
                                    if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                                        notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    else capture.start(id, target.trim())
                                }
                                .padding(vertical = 13.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            LineIcon(Mark.Scan, Mono.Black, iconSize = 16.dp)
                            Spacer(Modifier.width(6.dp))
                            Text("继续监听采集", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Mono.Black)
                        }
                    } else {
                        CeramicCtaButton(
                            label = "开始监听",
                            icon = Mark.Scan,
                            enabled = sessionId != null && !capture.busy && !recoveryPending && target.isNotBlank(),
                            onClick = {
                                val id = sessionId ?: return@CeramicCtaButton
                                if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                                    notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                                else capture.start(id, target.trim())
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            } else {
                // 监听中：简洁双动作卡片（彻底移除旧大绿靶心）
                CeramicCtaButton(
                    label = "打开目标应用去逛店",
                    icon = Mark.Out,
                    onClick = {
                        try {
                            val launch = context.packageManager.getLaunchIntentForPackage(target.trim())
                            if (launch != null) context.startActivity(launch)
                            else Toast.makeText(context, "无法直接打开目标应用，请从桌面打开。", Toast.LENGTH_LONG).show()
                        } catch (_: ActivityNotFoundException) {
                            Toast.makeText(context, "目标应用不可用，请从桌面打开。", Toast.LENGTH_LONG).show()
                        } catch (_: SecurityException) {
                            Toast.makeText(context, "系统限制了启动目标应用，请从桌面打开。", Toast.LENGTH_LONG).show()
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        Modifier
                            .weight(1f)
                            .ceramicPill(50)
                            .pressBounce(enabled = totalMaterials > 0 && !capture.busy) {
                                capture.saveAll(onSaved)
                            }
                            .padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            if (totalMaterials > 0) "保存材料 ($totalMaterials)" else "暂无材料",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (totalMaterials > 0) Mono.Black else Mono.Muted,
                        )
                    }
                    Box(
                        Modifier
                            .weight(1f)
                            .ceramicPill(50)
                            .pressBounce(enabled = !capture.busy) { capture.stop() }
                            .padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("停止监听", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Mono.Clay)
                    }
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .glass(18)
                        .pressBounce(enabled = !capture.busy) {
                            if (capture.watching) capture.cancelShots()
                            else if (SystemScreenshotObserver.hasFullImageAccess(context)) capture.watchScreenshot()
                            else photos.launch(when {
                                Build.VERSION.SDK_INT >= 34 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
                                Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES)
                                else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
                            })
                        }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    LineIcon(Mark.Scan, Mono.Black, iconSize = 16.dp)
                    Text(
                        if (capture.watching) "正在收集相册截图 · 点击停止" else "补收手机手动截图",
                        Modifier.weight(1f),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = Mono.Black,
                    )
                    LineIcon(Mark.Next, Mono.Muted, iconSize = 14.dp)
                }
                if (shots.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(
                            Modifier.weight(1f).clip(CircleShape).background(Mono.Pine).pressBounce(enabled = !capture.busy) {
                                capture.submitShots(onSaved)
                            }.padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("提交 ${shots.size} 张截图", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Mono.OnPine)
                        }
                        Box(
                            Modifier.clip(CircleShape).background(Mono.Slot).pressBounce(enabled = !capture.busy) {
                                capture.cancelShots()
                            }.padding(horizontal = 16.dp, vertical = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("清空", fontSize = 12.sp, color = Mono.Muted)
                        }
                    }
                }
            }

            if (sessionId == null) {
                Text("请先创建或进入一个商品会话。", fontSize = 12.sp, color = Mono.Muted)
            }
            capture.notice?.takeUnless { it == "读屏已停止" }?.let { note ->
                Box(Modifier.fillMaxWidth().insetSlot(14).padding(horizontal = 12.dp, vertical = 10.dp)) {
                    Text(note, fontSize = 12.sp, color = Mono.BlackSoft)
                }
            }
        }
    }

    // 预览弹窗：落盘截图文件
    previewFilePath?.let { (label, path) ->
        var fullBitmap by remember(path) { mutableStateOf<Bitmap?>(null) }
        LaunchedEffect(path) {
            fullBitmap = withContext(Dispatchers.IO) {
                runCatching {
                    val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
                    BitmapFactory.decodeFile(path, opts)
                }.getOrNull()
            }
        }
        Dialog(onDismissRequest = { previewFilePath = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Column(Modifier.fillMaxSize().background(Mono.Paper).systemBarsPadding().padding(16.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GlassCircleIcon(Mark.Back, "关闭预览", Mono.Black, size = 38.dp) { previewFilePath = null }
                    Text(label, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Mono.Black)
                }
                Spacer(Modifier.height(10.dp))
                Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Mono.Slot), contentAlignment = Alignment.Center) {
                    fullBitmap?.let {
                        Image(it.asImageBitmap(), label, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                    } ?: Text("读取截图…", fontSize = 13.sp, color = Mono.Muted)
                }
            }
        }
    }

    // 预览弹窗：截图字节
    previewBytes?.let { (label, bytes) ->
        var fullBitmap by remember(bytes) { mutableStateOf<Bitmap?>(null) }
        LaunchedEffect(bytes) {
            fullBitmap = withContext(Dispatchers.IO) {
                runCatching {
                    val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                }.getOrNull()
            }
        }
        Dialog(onDismissRequest = { previewBytes = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Column(Modifier.fillMaxSize().background(Mono.Paper).systemBarsPadding().padding(16.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GlassCircleIcon(Mark.Back, "关闭预览", Mono.Black, size = 38.dp) { previewBytes = null }
                    Text(label, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Mono.Black)
                }
                Spacer(Modifier.height(10.dp))
                Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Mono.Slot), contentAlignment = Alignment.Center) {
                    fullBitmap?.let {
                        Image(it.asImageBitmap(), label, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                    } ?: Text("读取截图…", fontSize = 13.sp, color = Mono.Muted)
                }
            }
        }
    }

    // 预览弹窗：纯文本
    previewText?.let { (label, body) ->
        Dialog(onDismissRequest = { previewText = null }) {
            Column(
                Modifier.fillMaxWidth().glass(20).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(label, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Mono.Black)
                Text(body, fontSize = 13.sp, lineHeight = 20.sp, color = Mono.BlackSoft, modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { previewText = null }) { Text("关闭", color = Mono.Black) }
                }
            }
        }
    }

    // 预览弹窗：相册截图 URI
    previewUri?.let { (label, uri) ->
        var fullBitmap by remember(uri) { mutableStateOf<Bitmap?>(null) }
        LaunchedEffect(uri) {
            fullBitmap = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
                        BitmapFactory.decodeStream(input, null, opts)
                    }
                }.getOrNull()
            }
        }
        Dialog(onDismissRequest = { previewUri = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Column(Modifier.fillMaxSize().background(Mono.Paper).systemBarsPadding().padding(16.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GlassCircleIcon(Mark.Back, "关闭预览", Mono.Black, size = 38.dp) { previewUri = null }
                    Text(label, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Mono.Black)
                }
                Spacer(Modifier.height(10.dp))
                Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Mono.Slot), contentAlignment = Alignment.Center) {
                    fullBitmap?.let {
                        Image(it.asImageBitmap(), label, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                    } ?: Text("无法读取图片", fontSize = 13.sp, color = Mono.Muted)
                }
            }
        }
    }
}

@Composable
private fun CountChip(label: String) {
    Box(
        Modifier
            .clip(CircleShape)
            .background(Mono.Slot)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(label, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = Mono.BlackSoft, style = TextStyle(fontFeatureSettings = "tnum"))
    }
}

@Composable
private fun CapturedPageThumbCard(
    index: Int,
    page: CaptureFrame,
    pngBytes: ByteArray?,
    pngFilePath: String?,
    onClick: () -> Unit,
) {
    val hasShot = pngFilePath != null || pngBytes != null
    val cleanTitle = remember(page.summary) { cleanCaptureSummary(page.summary, maxLines = 1) }
    val cleanBody = remember(page.summary) { cleanCaptureSummary(page.summary, maxLines = 6) }
    var thumb by remember(page.capturedAt, pngFilePath, pngBytes?.size) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(page.capturedAt, pngFilePath, pngBytes?.size) {
        if (!hasShot) return@LaunchedEffect
        thumb = withContext(Dispatchers.IO) {
            runCatching {
                val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
                when {
                    pngFilePath != null -> BitmapFactory.decodeFile(pngFilePath, opts)
                    pngBytes != null -> BitmapFactory.decodeByteArray(pngBytes, 0, pngBytes.size, opts)
                    else -> null
                }
            }.getOrNull()
        }
    }
    Column(
        Modifier
            .width(if (hasShot) 114.dp else 142.dp)
            .height(148.dp)
            .ceramicSubcard(14)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
    ) {
        Box(
            Modifier.weight(1f).fillMaxWidth().background(Mono.Slot),
            contentAlignment = Alignment.Center,
        ) {
            if (thumb != null) {
                Image(thumb!!.asImageBitmap(), "截图 $index", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            } else if (hasShot) {
                LineIcon(Mark.Scan, Mono.Muted, iconSize = 20.dp)
            } else {
                Text(
                    cleanBody.ifBlank { "商品页面文本" }.take(64),
                    Modifier.padding(10.dp),
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    color = Mono.BlackSoft,
                    maxLines = 5,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .clip(CircleShape)
                    .background(if (hasShot) Mono.Black.copy(alpha = 0.72f) else Mono.White.copy(alpha = 0.9f))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Text(
                    if (hasShot) "截图+文本" else "纯文本",
                    fontSize = 9.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (hasShot) Mono.White else Mono.Black,
                )
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                "#$index " + cleanTitle.ifBlank { if (hasShot) "商品截图" else "页面文本" }.take(12),
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium,
                color = Mono.Black,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private val NOISE_NAV_LINE = Regex("""^(?:返回|分享|搜索|关闭|取消|确认|更多\s*\d*|购物车\s*\d*)[，,\s]*(?:按钮|图标)?$|^\d+(?:\s+\d+)*$""")

/** 清洗无障碍原文中的图标字体私有区符号（PUA）与导航壳短行，生成干净可读的预览标题与摘要。 */
internal fun cleanCaptureSummary(raw: String, maxLines: Int = 6): String {
    val lines = raw.lineSequence()
        .map { line ->
            line.replace(Regex("""[\uE000-\uF8FF\u200B-\u200D\uFEFF]"""), "")
                .replace(Regex("""\s+"""), " ")
                .trim()
        }
        .filter { it.length >= 2 && !NOISE_NAV_LINE.matches(it) }
        .distinct()
        .take(maxLines)
        .toList()
    return lines.joinToString("\n")
}

@Composable
private fun CapturedShotThumbCard(
    index: Int,
    shot: SystemScreenshot,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    var thumb by remember(shot.uri) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(shot.uri) {
        thumb = withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.openInputStream(shot.uri)?.use { input ->
                    val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
                    BitmapFactory.decodeStream(input, null, opts)
                }
            }.getOrNull()
        }
    }
    Column(
        Modifier
            .width(114.dp)
            .height(148.dp)
            .ceramicSubcard(14)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
    ) {
        Box(Modifier.weight(1f).fillMaxWidth().background(Mono.Slot), contentAlignment = Alignment.Center) {
            thumb?.let {
                Image(it.asImageBitmap(), "相册截图 $index", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            } ?: LineIcon(Mark.Scan, Mono.Muted, iconSize = 20.dp)
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .clip(CircleShape)
                    .background(Mono.Black.copy(alpha = 0.72f))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Text("相册截图", fontSize = 9.sp, fontWeight = FontWeight.SemiBold, color = Mono.White)
            }
        }
        Text(
            "截图 #$index",
            Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
            color = Mono.Black,
            maxLines = 1,
        )
    }
}

@Composable
private fun CeramicCtaButton(
    label: String,
    icon: Mark,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val fg = if (enabled) Mono.OnPine else Mono.Muted
    Row(
        modifier = if (enabled) {
            modifier
                .ceramicCta(50)
                .pressBounce(enabled = true, role = Role.Button, onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 14.dp)
        } else {
            modifier
                .clip(RoundedCornerShape(50.dp))
                .background(Mono.Slot)
                .padding(horizontal = 16.dp, vertical = 14.dp)
        },
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LineIcon(icon, fg, iconSize = 16.dp)
        Spacer(Modifier.width(6.dp))
        Text(
            label,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
