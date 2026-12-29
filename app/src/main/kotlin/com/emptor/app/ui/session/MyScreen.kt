package com.emptor.app.ui.session

import android.widget.Toast
import android.content.Intent
import android.app.Activity
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import java.io.File
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.activity.compose.BackHandler
import com.emptor.app.EmptorApplication
import com.emptor.app.ui.UiStatus
import com.emptor.app.ui.components.*
import com.emptor.engine.api.MaterialInfo
import com.emptor.engine.api.SessionInfo
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import androidx.compose.runtime.saveable.rememberSaveable

private sealed interface ArchiveExportSource {
    val name:String
    val mime:String
    data class TextOriginal(val raw:String, override val name:String, override val mime:String="text/plain"):ArchiveExportSource
    data class ImageOriginal(val path:String, override val name:String, override val mime:String):ArchiveExportSource
}

private val archiveTime = DateTimeFormatter.ofPattern("MM-dd HH:mm", Locale.ROOT)
private fun archiveDate(millis: Long): String = archiveTime.format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()))

data class ArchivedMaterial(val session: SessionInfo, val material: MaterialInfo)

@Composable
internal fun MyScreen(state: SessionUiState, onArchive: () -> Unit, onPrivacy: () -> Unit,
    onCapture: () -> Unit, onModel: () -> Unit, onAbout: () -> Unit, onRefresh: () -> Unit,
    onPurchases: () -> Unit, onPreferences: () -> Unit) {
    LazyColumn(contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { EditHeadline("我的", Modifier.weight(1f)); RefreshIcon(onRefresh) } }
        item { EditCard(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Column(Modifier.weight(1f)) {
                    CalmSection("本机用户")
                    CalmMeta(if (state.history.status == UiStatus.READY) "${state.history.value.orEmpty().size} 笔交易记录" else "本机交易记录")
                }
                EvidenceArt(EvidenceMotif.ARCHIVE,Modifier.size(76.dp))
            }
        } }
        item { CalmSection("记录") }
        item { ArtActionCard("我的材料", "浏览已保存的材料", EvidenceMotif.ARCHIVE, onArchive) }
        item { ArtActionCard("购买历史", "已登记的购买、履约与快照依据", EvidenceMotif.ARCHIVE, onPurchases) }
        item { ArtActionCard("个人记忆 · 下次提醒", "已授权提醒与已撤销记录", EvidenceMotif.TRACE, onPreferences) }
        item { CalmSection("设置") }
        item { CalmRow("数据与隐私", "材料保存与模型服务", onPrivacy, leading = "◇") }
        item { CalmRow("采集设置", "自动读取偏好", onCapture, leading = "◎") }
        item { CalmRow("模型设置", "模型服务与密钥", onModel, leading = "⚙") }
        item { CalmRow("关于", "版本与使用说明", onAbout, leading = "ⓘ") }
    }
}

@Composable
internal fun MyInformationScreen(title: String, body: String, onBack: () -> Unit) {
    LazyColumn(contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { BackRow("我的", onBack) }
        item { EditHeadline(title) }
        item { VisualBanner(if(title=="数据与隐私") "本机材料与隐私" else "交易有据",body,if(title=="数据与隐私") EvidenceMotif.PRIVACY else EvidenceMotif.TRACE) }
    }
}

@Composable
internal fun CaptureSettingsScreen(app: EmptorApplication?, onBack: () -> Unit) {
    LazyColumn(contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { BackRow("我的", onBack) }
        item { EditHeadline("采集设置") }
        item { VisualBanner("页面读取偏好","在具体交易中开始监听，由系统权限控制采集范围。回到交易目录会自动暂停，新页面不会写入旧交易。",EvidenceMotif.SCAN) }
        item {
            Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("自动读取")
                    CalmMeta("开启后仅在当前监听的交易里自动读取；回到交易目录自动暂停，进入新交易并开始后只写新交易。")
                }
                Switch(checked = app?.autoCapture?.enabled == true, enabled = app != null,
                    onCheckedChange = { app?.setAutoRead(it) })
            }
        }
    }
}

@Composable
internal fun ArchiveScreen(model: SessionViewModel, onBack: () -> Unit, onRefresh: () -> Unit) {
    val data by model.archive.collectAsState()
    val text by model.archiveText.collectAsState()
    val image by model.archiveImage.collectAsState()
    var selected by remember { mutableStateOf<ArchivedMaterial?>(null) }
    var bySession by rememberSaveable { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val material = selected
    val scope=rememberCoroutineScope()
    var exportSource by remember { mutableStateOf<ArchiveExportSource?>(null) }
    var exporting by remember { mutableStateOf(false) }
    var exportNotice by remember { mutableStateOf<String?>(null) }
    val exporter=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val source=exportSource
        exportSource=null
        val destination=result.data?.data
        if(result.resultCode!=Activity.RESULT_OK || destination==null || source==null) {
            exporting=false
        } else scope.launch {
            val success=withContext(Dispatchers.IO) {
                runCatching {
                    requireNotNull(context.contentResolver.openOutputStream(destination,"w")).use { output ->
                        when(source) {
                            is ArchiveExportSource.TextOriginal -> output.write(source.raw.toByteArray(Charsets.UTF_8))
                            is ArchiveExportSource.ImageOriginal -> File(source.path).inputStream().use { it.copyTo(output) }
                        }
                    }
                }.isSuccess
            }
            exporting=false
            exportNotice=if(success) "原始材料已导出到所选位置。" else "导出失败，请检查目标位置与存储权限。"
        }
    }
    fun requestExport(source:ArchiveExportSource) {
        if(exporting) return
        exporting=true
        exportSource=source
        exportNotice=null
        try {
            exporter.launch(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type=source.mime
                putExtra(Intent.EXTRA_TITLE,source.name)
            })
        } catch(_:RuntimeException) {
            exportSource=null;exporting=false;exportNotice="无法打开系统文件选择器。"
        }
    }
    val closePreview = { model.clearArchivePreview(); selected = null; exportNotice=null }
    DisposableEffect(model) { onDispose { model.clearArchivePreview() } }
    BackHandler(enabled = material != null, onBack = closePreview)
    LazyColumn(contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (material != null) {
            item { Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.weight(1f)) { BackRow("材料归档", closePreview) }; RefreshIcon(onRefresh) } }
            item { EditHeadline("材料原文") }
            item { CalmMeta(material.session.title.ifBlank { "未命名交易" }) }
            if (material.material.kind == "IMAGE") item { OriginalImageState(image) }
            else item {
                when (text.status) {
                    UiStatus.LOADING -> CircularProgressIndicator(Modifier.size(20.dp), color=EditPalette.Forest, strokeWidth=2.dp)
                    UiStatus.READY -> androidx.compose.foundation.text.selection.SelectionContainer {
                        Text(if (material.material.kind == "A11Y_TREE") readableMaterialText(text.value.orEmpty()) else text.value.orEmpty())
                    }
                    else -> CalmMeta(text.message ?: "原文暂不可用")
                }
            }
            if (material.material.kind != "IMAGE" && text.status == UiStatus.READY) item {
                TextButton(onClick = {
                    clipboard.setText(AnnotatedString(if (material.material.kind == "A11Y_TREE") readableMaterialText(text.value.orEmpty()) else text.value.orEmpty()))
                    Toast.makeText(context, "已复制原文", Toast.LENGTH_SHORT).show()
                }, modifier = Modifier.heightIn(min = 48.dp)) { Text("复制原文") }
            }
            if (material.material.kind == "A11Y_TREE" && image.status == UiStatus.READY) item { OriginalImageState(image) }
            item {
                CalmSection("导出原始材料")
                CalmMeta("仅在你选择的位置保存原始副本；不包含模型密钥或其他交易。")
                if(material.material.kind!="IMAGE" && text.status==UiStatus.READY && text.value!=null) {
                    TextButton(enabled=!exporting,onClick={
                        val tree=material.material.kind=="A11Y_TREE"
                        requestExport(ArchiveExportSource.TextOriginal(text.value.orEmpty(),
                            "emptor-material-${material.material.seq}." + if(tree) "json" else "txt",
                            if(tree) "application/json" else "text/plain"))
                    }) { Text(if(material.material.kind=="A11Y_TREE") "导出原始页面记录" else "导出原文") }
                }
                val sourceImage=image.value
                if(image.status==UiStatus.READY && sourceImage!=null) {
                    TextButton(enabled=!exporting,onClick={
                        exporting=true
                        scope.launch {
                            val info=withContext(Dispatchers.IO) {
                                runCatching {
                                    val opts=BitmapFactory.Options().apply{inJustDecodeBounds=true}
                                    BitmapFactory.decodeFile(sourceImage.imagePath,opts)
                                    opts.outMimeType
                                }.getOrNull()
                            }
                            exporting=false
                            val extension=when(info) {
                                "image/png" -> "png"
                                "image/jpeg" -> "jpg"
                                "image/webp" -> "webp"
                                "image/gif" -> "gif"
                                "image/heif","image/heic" -> "heic"
                                else -> null
                            }
                            if(extension==null || info==null) exportNotice="无法确认原图格式，未导出。"
                            else requestExport(ArchiveExportSource.ImageOriginal(sourceImage.imagePath,
                                "emptor-material-${material.material.seq}.$extension",info))
                        }
                    }) { Text("导出原图") }
                }
                if(exporting) CalmMeta("正在导出或等待选择位置…")
                exportNotice?.let { CalmMeta(it) }
            }
        } else {
            item { BackRow("我的", onBack) }
            item { Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { EditHeadline("我的材料", Modifier.weight(1f)); RefreshIcon(onRefresh) } }
            when (data.status) {
                UiStatus.LOADING -> item { CircularProgressIndicator(Modifier.size(20.dp), color=EditPalette.Forest, strokeWidth=2.dp) }
                UiStatus.ERROR -> item {
                    CalmNote("读取失败", data.message ?: "请重试")
                    EditAction("重新读取", model::refreshArchive, Modifier.fillMaxWidth())
                }
                else -> {
                    val rows = data.value.orEmpty()
                    if (rows.isEmpty()) item { DirectoryEmpty("暂无已保存材料", "交易中保存的截图与文字会出现在这里。") }
                    if (rows.isNotEmpty()) item {
                        LocalTaskTabs(listOf(false, true), bySession, { if (it) "按交易" else "按时间" }, { bySession = it })
                    }
                    val sections = if (bySession) rows.groupBy { it.session.sessionId }.values.toList() else listOf(rows)
                    sections.forEach { section ->
                        if (bySession && section.isNotEmpty()) item(key = "header-" + section.first().session.sessionId) {
                            CalmSection(section.first().session.title.ifBlank { "未命名交易" }, "${section.size} 份")
                        }
                        items(section, key = { it.session.sessionId + ":" + it.material.materialId }) { row ->
                            val name = when (row.material.kind) { "IMAGE" -> "截图 / 图片"; "A11Y_TREE" -> "读屏记录"; else -> "文字" }
                            val title = row.session.title.ifBlank { "未命名交易" }
                            CalmRow(materialCardTitle(row.material), (if (bySession) "" else "$title · ") + archiveDate(row.material.capturedAt),
                                { model.loadArchiveMaterial(row); selected = row }, leading = "▧")
                        }
                    }
                }
            }
        }
    }
}
