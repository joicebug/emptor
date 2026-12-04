package com.emptor.app.ui.session

import android.widget.Toast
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

private val archiveTime = DateTimeFormatter.ofPattern("MM-dd HH:mm", Locale.ROOT)
private fun archiveDate(millis: Long): String = archiveTime.format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()))

data class ArchivedMaterial(val session: SessionInfo, val material: MaterialInfo)

@Composable
internal fun MyScreen(state: SessionUiState, onArchive: () -> Unit, onPrivacy: () -> Unit,
    onCapture: () -> Unit, onModel: () -> Unit, onAbout: () -> Unit, onRefresh: () -> Unit) {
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
        item { VisualBanner("页面读取偏好","在具体交易中开始监听，由系统权限控制采集范围。",EvidenceMotif.SCAN) }
        item {
            Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("自动读取")
                    CalmMeta("开启后切到目标应用自动读取；监听仍需在具体交易中开始。")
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
    val closePreview = { model.clearArchivePreview(); selected = null }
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
                    UiStatus.LOADING -> CircularProgressIndicator(Modifier.size(24.dp))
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
        } else {
            item { BackRow("我的", onBack) }
            item { Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { EditHeadline("我的材料", Modifier.weight(1f)); RefreshIcon(onRefresh) } }
            when (data.status) {
                UiStatus.LOADING -> item { CircularProgressIndicator(Modifier.size(24.dp)) }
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
