package com.emptor.collect.preview

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.emptor.collect.capture.Provenance
import com.emptor.collect.capture.SourceKind
import com.emptor.collect.service.AutoCaptureOptions
import com.emptor.collect.service.WECHAT
import com.emptor.collect.service.isExternalAppPackage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date

private val CaptureColors = lightColorScheme(
    primary = Color(0xFF175548),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDDEDE5),
    onPrimaryContainer = Color(0xFF123F34),
    background = Color(0xFFF6F7F3),
    onBackground = Color(0xFF192823),
    surface = Color(0xFFFFFEFA),
    onSurface = Color(0xFF192823),
    onSurfaceVariant = Color(0xFF45554E),
    outline = Color(0xFF71847B),
)

internal fun targetName(pkg: String): String = when {
    pkg.startsWith("$WECHAT/") -> "微信 · " + pkg.substringAfter('/')
    pkg == WECHAT -> "微信小程序"
    else -> SHOPPING_PLATFORMS[pkg] ?: pkg
}

@Composable
internal fun CaptureHome(
    preview: CapturePreviewApp,
    sharedMaterial: SharedMaterial?,
    onConfirmShare: () -> Unit,
    onDiscardShare: () -> Unit,
    onChooseImage: () -> Unit,
    onAccessibilitySettings: () -> Unit,
    onNotificationSettings: () -> Unit,
    onStartRead: () -> Unit,
    onWatchScreenshot: () -> Unit,
    onSaveAutoCapture: (AutoCaptureOptions) -> Unit,
) {
    var newSession by rememberSaveable { mutableStateOf(false) }
    var addText by rememberSaveable { mutableStateOf(false) }
    var showHistory by rememberSaveable { mutableStateOf(false) }
    var archive by remember { mutableStateOf<PreviewSession?>(null) }
    var detail by remember { mutableStateOf<PreviewMaterial?>(null) }
    var autoSettings by rememberSaveable { mutableStateOf(false) }
    val active = preview.current
    val hostPackage = LocalContext.current.packageName
    MaterialTheme(colorScheme = CaptureColors) {
        Scaffold(contentWindowInsets = WindowInsets.safeDrawing) { insets ->
            LazyColumn(
                modifier = Modifier.padding(insets).fillMaxWidth(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "交易有据", style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() },
                        )
                        if (preview.sessions.size > 1) TextButton(onClick = { showHistory = true }) {
                            Text("历史会话")
                        }
                    }
                }
                if (preview.message != null) item {
                    Text(
                        preview.message.orEmpty(), style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary, modifier = Modifier.semantics {
                            liveRegion = LiveRegionMode.Polite
                        },
                    )
                }
                item {
                    AutoCaptureCard(
                        preview, onConfigure = { autoSettings = true }, onAccessibilitySettings, onNotificationSettings,
                    )
                }
                item {
                    ElevatedCard(
                        colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    ) {
                        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                if (active == null) "开始一笔交易" else "当前会话",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() },
                            )
                            if (active != null) {
                                Text(targetName(active.target) + " · " + displayTime(active.createdAt))
                                Text(
                                    when {
                                        preview.autoCapture.enabled -> "自动采集已开启"
                                        preview.reading -> "正在读屏 · 仅限所选应用"
                                        else -> "读屏已关闭"
                                    },
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            } else {
                                Text("把商品页、沟通文本和截图收进同一个会话。")
                            }
                            if (active == null) {
                                Button(enabled = !preview.busy, onClick = { newSession = true }) { Text("新建会话") }
                            } else {
                                OutlinedButton(enabled = !preview.busy, onClick = { newSession = true }) { Text("新建会话") }
                            }
                        }
                    }
                }
                if (sharedMaterial != null) item {
                    OutlinedCard {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("收到分享", style = MaterialTheme.typography.titleMedium)
                            val description = when (sharedMaterial) {
                                is SharedMaterial.Image -> "图片"
                                is SharedMaterial.Text -> sharedMaterial.value.take(180)
                            }
                            Text(description, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            if (active == null) Text("新建会话后即可保存这份分享。")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(enabled = active != null && !preview.busy, onClick = onConfirmShare) { Text("保存分享") }
                                TextButton(onClick = onDiscardShare) { Text("放弃") }
                            }
                        }
                    }
                }
                if (active != null) {
                    if (!preview.autoCapture.enabled) {
                        item {
                            ReadScreenCard(preview, onAccessibilitySettings, onNotificationSettings, onStartRead)
                        }
                    }
                    item {
                        HorizontalDivider()
                        Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                "会话材料 · " + preview.materials.size,
                                style = MaterialTheme.typography.titleLarge,
                                modifier = Modifier.semantics { heading() },
                            )
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedButton(
                                    modifier = Modifier.weight(1f), enabled = !preview.busy,
                                    onClick = onChooseImage,
                                ) { Text("添加图片") }
                                OutlinedButton(
                                    modifier = Modifier.weight(1f), enabled = !preview.busy,
                                    onClick = { addText = true },
                                ) { Text("添加文本") }
                            }
                            if (preview.reading) {
                                OutlinedButton(
                                    enabled = preview.awaitingScreenshot || !preview.busy,
                                    onClick = if (preview.awaitingScreenshot) preview::cancelScreenshotWatch else onWatchScreenshot,
                                ) {
                                    Text(if (preview.awaitingScreenshot) "取消接收截图" else "接收下一张系统截图")
                                }
                                if (preview.awaitingScreenshot) {
                                    Text("请在 60 秒内截取要保存的画面。", Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                                }
                            }
                            if (preview.materials.isEmpty()) Text("保存页面原文，或添加你已有的截图和聊天文本。")
                        }
                    }
                    items(preview.materials, key = { it.file.name }) { material ->
                        MaterialRow(material) { detail = material }
                    }
                }
            }
        }
        when {
            detail != null -> MaterialDialog(requireNotNull(detail)) { detail = null }
            autoSettings -> AutoCaptureDialog(preview.autoCapture, hostPackage, onClose = { autoSettings = false }) { options ->
                autoSettings = false
                onSaveAutoCapture(options)
            }
            archive != null -> {
                val selected = requireNotNull(archive)
                var items by remember(selected) { mutableStateOf<List<PreviewMaterial>?>(null) }
                LaunchedEffect(selected) { items = preview.archive(selected) }
                AlertDialog(
                    onDismissRequest = { archive = null },
                    title = { Text(targetName(selected.target) + "的会话") },
                    text = {
                        Column(
                            Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            val saved = items
                            if (saved == null) CircularProgressIndicator()
                            else if (saved.isEmpty()) Text("此会话暂无材料")
                            else saved.forEach { material -> MaterialRow(material) { detail = material } }
                        }
                    },
                    confirmButton = { TextButton(onClick = { archive = null }) { Text("返回") } },
                )
            }
            showHistory -> AlertDialog(
                onDismissRequest = { showHistory = false },
                title = { Text("历史会话") },
                text = {
                    Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                        preview.sessions.drop(1).forEach { session ->
                            TextButton(onClick = { archive = session }) {
                                Text(targetName(session.target) + " · " + displayTime(session.createdAt))
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { showHistory = false }) { Text("关闭") } },
            )
            newSession -> NewSessionDialog(active != null, hostPackage, onClose = { newSession = false }) { target ->
                newSession = false
                preview.newSession(target)
            }
            addText -> TextDialog(onClose = { addText = false }) { text, provenance ->
                addText = false
                preview.addText(text, provenance)
            }
        }
    }
}

@Composable
private fun ReadScreenCard(
    preview: CapturePreviewApp,
    onAccessibilitySettings: () -> Unit,
    onNotificationSettings: () -> Unit,
    onStartRead: () -> Unit,
) {
    OutlinedCard {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("读取页面", style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            when {
                preview.current?.target?.startsWith("$WECHAT/") == true ->
                    Text("继续采集此小程序时，请开启自动采集。")
                preview.reading -> {
                    val frame = preview.frame
                    if (frame == null) Text("前往所选应用，打开页面或滑动，返回后即可预览。")
                    else {
                        Text(displayTime(frame.capturedAt) + " 的页面预览", fontWeight = FontWeight.SemiBold)
                        Text(frame.summary, maxLines = 5, overflow = TextOverflow.Ellipsis)
                    }
                    Button(onClick = preview::saveFrame, enabled = preview.canSaveFrame) { Text("保存这页原文") }
                    TextButton(onClick = { preview.captureService?.stop("读屏已关闭") }) { Text("停止读屏") }
                }
                preview.captureService == null -> {
                    Text("先在系统设置中允许无障碍服务。启用后仍需手动开启读屏。")
                    OutlinedButton(onClick = onAccessibilitySettings) { Text("打开无障碍设置") }
                }
                else -> {
                    Text("只读取所选应用。返回后可先预览，再保存。")
                    Button(onClick = onStartRead, enabled = !preview.busy) { Text("开启读屏") }
                    if (preview.captureService?.canNotify() == false) {
                        TextButton(onClick = onNotificationSettings) { Text("通知设置") }
                    }
                }
            }
        }
    }
}

@Composable
private fun MaterialRow(material: PreviewMaterial, onClick: () -> Unit) {
    OutlinedCard(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(material.title, style = MaterialTheme.typography.titleMedium)
            Text(
                materialSubtitle(material),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun NewSessionDialog(replace: Boolean, hostPackage: String, onClose: () -> Unit, onSubmit: (String) -> Unit) {
    var target by rememberSaveable { mutableStateOf(TAOBAO) }
    val value = target.trim()
    val valid = isExternalAppPackage(value, hostPackage)
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("新建会话") },
        text = {
            Column(
                Modifier.imePadding().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (replace) Text("新会话会关闭读屏。当前材料可在历史会话中查看。")
                Text("选择要读取的应用")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = target == TAOBAO, onClick = { target = TAOBAO }, label = { Text("淘宝") })
                    FilterChip(selected = target == IDLE_FISH, onClick = { target = IDLE_FISH }, label = { Text("闲鱼") })
                }
                OutlinedTextField(
                    value = target, onValueChange = { if (it.length <= 200) target = it },
                    singleLine = true, label = { Text("应用包名") }, isError = !valid,
                    supportingText = {
                        Text(if (valid) "也可填写其他购物应用的包名" else "请输入有效的外部应用包名")
                    },
                )
            }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("取消") } },
        confirmButton = { Button(enabled = valid, onClick = { onSubmit(value) }) { Text("创建会话") } },
    )
}

@Composable
private fun TextDialog(onClose: () -> Unit, onSubmit: (String, Provenance) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    var provenance by rememberSaveable { mutableStateOf(Provenance.USER_NOTE) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("添加文本") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = provenance == Provenance.USER_NOTE,
                        onClick = { provenance = Provenance.USER_NOTE },
                        label = { Text("我的说明") },
                    )
                    FilterChip(
                        selected = provenance == Provenance.SHARED,
                        onClick = { provenance = Provenance.SHARED },
                        label = { Text("复制的原文") },
                    )
                }
                OutlinedTextField(
                    value = text, onValueChange = { text = it },
                    minLines = 3, maxLines = 8, label = { Text("粘贴或输入文字") },
                )
            }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("取消") } },
        confirmButton = {
            Button(enabled = text.isNotBlank(), onClick = { onSubmit(text, provenance) }) { Text("保存文本") }
        },
    )
}

private sealed interface MaterialContent {
    data class TextValue(val value: String) : MaterialContent
    data class ImageValue(val bitmap: Bitmap) : MaterialContent
    data object Unreadable : MaterialContent
}

@Composable
private fun MaterialDialog(material: PreviewMaterial, close: () -> Unit) {
    var content by remember(material) { mutableStateOf<MaterialContent?>(null) }
    LaunchedEffect(material) {
        content = withContext(Dispatchers.IO) {
            try {
                when (material.kind) {
                    SourceKind.TEXT -> MaterialContent.TextValue(material.file.bufferedReader().use { reader ->
                        val buffer = CharArray(50_000)
                        val size = reader.read(buffer, 0, buffer.size)
                        if (size < 0) "" else String(buffer, 0, size)
                    })
                    SourceKind.A11Y_TREE -> {
                        val root = JSONObject(material.file.readText()).getJSONObject("root")
                        MaterialContent.TextValue(pageText(root).joinToString("\n").take(50_000))
                    }
                    SourceKind.IMAGE -> MaterialContent.ImageValue(
                        ImageDecoder.decodeBitmap(ImageDecoder.createSource(material.file)) { decoder, info, _ ->
                            val ratio = maxOf(info.size.width, info.size.height) / 1200f
                            if (ratio > 1) decoder.setTargetSize(
                                (info.size.width / ratio).toInt().coerceAtLeast(1),
                                (info.size.height / ratio).toInt().coerceAtLeast(1),
                            )
                            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                        },
                    )
                }
            } catch (_: Exception) {
                MaterialContent.Unreadable
            }
        }
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(material.title) },
        text = {
            Column(
                Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(materialSubtitle(material))
                if (material.truncated) Text("这份材料保存了页面可读部分。")
                when (val result = content) {
                    null -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                    MaterialContent.Unreadable -> Text("材料无法预览")
                    is MaterialContent.TextValue -> SelectionContainer { Text(result.value.ifBlank { "暂无可显示文本" }) }
                    is MaterialContent.ImageValue -> Image(
                        result.bitmap.asImageBitmap(), contentDescription = "会话中的原始图片",
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = close) { Text("关闭") } },
    )
}

@Composable
private fun materialSubtitle(material: PreviewMaterial): String {
    val source = if (material.sourceApp == LocalContext.current.packageName) "手动添加" else targetName(material.sourceApp)
    return source + " · " + displayTime(material.capturedAt)
}

private fun displayTime(epoch: Long): String = DateFormat.getDateTimeInstance(
    DateFormat.SHORT, DateFormat.SHORT,
).format(Date(epoch))
