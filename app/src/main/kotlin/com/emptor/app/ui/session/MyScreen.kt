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
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.activity.compose.BackHandler
import com.emptor.app.EmptorApplication
import com.emptor.app.ui.UiStatus
import com.emptor.app.ui.components.*
import com.emptor.app.ui.dialogue.glass
import com.emptor.app.ui.theme.Mono
import com.emptor.engine.api.EngineResult
import com.emptor.engine.api.LocalTelemetryApi
import com.emptor.engine.api.LocalTelemetrySnapshot
import com.emptor.engine.api.MaterialInfo
import com.emptor.engine.api.RagChunkRecord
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
    onPurchases: () -> Unit, onPreferences: () -> Unit, onShowGuide: () -> Unit) {
    val context = LocalContext.current
    val app = remember(context) { context.applicationContext as? EmptorApplication }
    var ragChunks by remember { mutableStateOf<List<RagChunkRecord>>(emptyList()) }
    var modelName by remember { mutableStateOf(app?.engine?.currentModelName().orEmpty()) }

    LaunchedEffect(app, state.history.value?.size) {
        modelName = app?.engine?.currentModelName().orEmpty()
        val engine = app?.engine ?: return@LaunchedEffect
        val loaded = withContext(Dispatchers.IO) {
            when (val res = runCatching { engine.listRagChunks(includeRevoked = true) }.getOrNull()) {
                is EngineResult.Ok -> res.data
                else -> emptyList()
            }
        }
        ragChunks = loaded
    }

    val authorizedCount = remember(ragChunks) {
        ragChunks.count { it.authorized && it.chunkType != com.emptor.engine.api.RagChunkType.MATERIAL_RAW }
    }
    val rawMaterialChunkCount = remember(ragChunks) {
        ragChunks.count { it.authorized && it.chunkType == com.emptor.engine.api.RagChunkType.MATERIAL_RAW }
    }
    val memoryTags = remember(ragChunks) {
        ragChunks.filter { it.authorized && it.chunkType != com.emptor.engine.api.RagChunkType.MATERIAL_RAW }
            .sortedByDescending { it.createdAt }
            .map { cleanMaterialLabel(it.title, "") }
            .filter {
                it.isNotBlank() &&
                    !it.contains("未命名") &&
                    !it.contains("新购物")
            }
            .distinct()
            .take(3)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(Mono.sky),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Row(
                Modifier.fillMaxWidth().padding(bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("我的", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = Mono.Black, letterSpacing = (-0.5).sp)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .clip(CircleShape)
                            .background(Mono.PineTint)
                            .padding(horizontal = 11.dp, vertical = 5.dp),
                    ) {
                        Text("端侧本机", fontSize = 11.sp, color = Mono.Pine, fontWeight = FontWeight.Medium)
                    }
                    RefreshIcon(onRefresh)
                }
            }
        }
        // 核心区：用户专属个性化 RAG 记忆悬浮大卡（无硬线，大气留白）
        item {
            Column(
                Modifier
                    .fillMaxWidth()
                    .glass(24)
                    .pressBounce(onClick = onPreferences)
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Box(
                        Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Mono.PineTint),
                        contentAlignment = Alignment.Center,
                    ) {
                        LineIcon(Mark.Shield, Mono.Pine, iconSize = 20.dp)
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("个人记忆 RAG", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Mono.Black)
                        Text(
                            when {
                                authorizedCount > 0 && rawMaterialChunkCount > 0 ->
                                    "$authorizedCount 条个人经验 · 另 $rawMaterialChunkCount 份会话原材"
                                authorizedCount > 0 -> "$authorizedCount 条端侧已授权 · 随时可撤权"
                                rawMaterialChunkCount > 0 -> "已收录 $rawMaterialChunkCount 份会话原材 · 经验可沉淀"
                                else -> "${state.history.value.orEmpty().size} 笔本机记录 · 点击管理偏好"
                            },
                            fontSize = 12.sp,
                            color = Mono.Muted,
                        )
                    }
                    LineIcon(Mark.Next, Mono.Hint, iconSize = 16.dp)
                }
                if (memoryTags.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        memoryTags.forEach { tag ->
                            Box(
                                Modifier
                                    .clip(CircleShape)
                                    .background(Mono.Slot)
                                    .padding(horizontal = 11.dp, vertical = 5.dp),
                            ) {
                                Text(tag, fontSize = 11.sp, color = Mono.PineDeep, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                } else {
                    Text("买前条件与履约反馈自动沉淀为端侧记忆，替他人买时可一键隔离。", fontSize = 12.sp, color = Mono.Muted, lineHeight = 18.sp)
                }
            }
        }
        // 分组 1：个性化资产与履约（带柔雾图标底座，大气高定功能表）
        item {
            Column(Modifier.fillMaxWidth().glass(24).padding(vertical = 4.dp)) {
                ProfileRow(Mark.Order, "已购与履约核验", null, onPurchases, tint = Mono.Pine, iconBg = Mono.PineTint)
                HorizontalDivider(Modifier.padding(start = 64.dp, end = 18.dp), thickness = 0.5.dp, color = Mono.Border)
                ProfileRow(Mark.Shield, "个人记忆 · 下次提醒", if (authorizedCount > 0) "$authorizedCount" else null, onPreferences, tint = Mono.Pine, iconBg = Mono.PineTint)
                HorizontalDivider(Modifier.padding(start = 64.dp, end = 18.dp), thickness = 0.5.dp, color = Mono.Border)
                ProfileRow(Mark.Folder, "全部材料归档", null, onArchive, tint = Mono.Pine, iconBg = Mono.PineTint)
            }
        }
        // 分组 2：模型、采集、黑曜深色开关与新手指南（专属矢量图标，彻底去撞车）
        item {
            val switchColors = SwitchDefaults.colors(
                checkedThumbColor = Mono.OnPine,
                checkedTrackColor = Mono.Pine,
                uncheckedThumbColor = Mono.SwitchKnob,
                uncheckedTrackColor = Mono.SwitchOff,
                uncheckedBorderColor = Mono.SwitchOff,
            )
            Column(Modifier.fillMaxWidth().glass(24).padding(vertical = 4.dp)) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .pressBounce(onClick = onModel)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Box(
                        Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(Mono.Slot),
                        contentAlignment = Alignment.Center,
                    ) { LineIcon(Mark.Sliders, Mono.Black, iconSize = 16.dp) }
                    Text("模型配置", Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.Medium, color = Mono.Black)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (modelName.isNotBlank()) {
                            Box(Modifier.size(7.dp).clip(CircleShape).background(Mono.StatusDot))
                            Text(modelName.take(16), fontSize = 12.sp, color = Mono.BlackSoft, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        } else {
                            Text("未配置", fontSize = 12.sp, color = Mono.Hint)
                        }
                        LineIcon(Mark.Next, Mono.Hint, iconSize = 14.dp)
                    }
                }
                HorizontalDivider(Modifier.padding(start = 64.dp, end = 18.dp), thickness = 0.5.dp, color = Mono.Border)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .pressBounce(onClick = onCapture)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Box(
                        Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(Mono.Slot),
                        contentAlignment = Alignment.Center,
                    ) { LineIcon(Mark.Scan, Mono.Black, iconSize = 16.dp) }
                    Text("自动读屏采集", Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.Medium, color = Mono.Black)
                    Switch(
                        checked = app?.autoCapture?.enabled == true,
                        enabled = app != null,
                        onCheckedChange = { app?.setAutoRead(it) },
                        colors = switchColors,
                    )
                }
                HorizontalDivider(Modifier.padding(start = 64.dp, end = 18.dp), thickness = 0.5.dp, color = Mono.Border)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .pressBounce {
                            val dark = !Mono.night
                            context.getSharedPreferences("appearance", 0).edit().putBoolean("night", dark).apply()
                            Mono.night = dark
                        }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Box(
                        Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(Mono.PineTint),
                        contentAlignment = Alignment.Center,
                    ) { LineIcon(if (Mono.night) Mark.Sun else Mark.Moon, Mono.Pine, iconSize = 16.dp) }
                    Text("深色黑曜模式", Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.Medium, color = Mono.Black)
                    Switch(
                        checked = Mono.night,
                        onCheckedChange = { dark ->
                            context.getSharedPreferences("appearance", 0).edit().putBoolean("night", dark).apply()
                            Mono.night = dark
                        },
                        colors = switchColors,
                    )
                }
                HorizontalDivider(Modifier.padding(start = 64.dp, end = 18.dp), thickness = 0.5.dp, color = Mono.Border)
                ProfileRow(Mark.Book, "新手使用指南", null, onShowGuide, tint = Mono.Black, iconBg = Mono.Slot)
                HorizontalDivider(Modifier.padding(start = 64.dp, end = 18.dp), thickness = 0.5.dp, color = Mono.Border)
                ProfileRow(Mark.Lock, "数据与隐私", null, onPrivacy, tint = Mono.Black, iconBg = Mono.Slot)
                HorizontalDivider(Modifier.padding(start = 64.dp, end = 18.dp), thickness = 0.5.dp, color = Mono.Border)
                ProfileRow(Mark.Doc, "关于交易有据", null, onAbout, tint = Mono.Black, iconBg = Mono.Slot)
            }
        }
    }
}

@Composable
private fun ProfileRow(
    mark: Mark,
    title: String,
    badge: String?,
    onClick: () -> Unit,
    tint: androidx.compose.ui.graphics.Color,
    iconBg: androidx.compose.ui.graphics.Color = Mono.Slot,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .pressBounce(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(iconBg),
            contentAlignment = Alignment.Center,
        ) { LineIcon(mark, tint, iconSize = 16.dp) }
        Text(title, Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.Medium, color = Mono.Black)
        if (!badge.isNullOrBlank()) {
            Box(
                Modifier.clip(CircleShape).background(Mono.PineTint).padding(horizontal = 8.dp, vertical = 2.dp),
            ) { Text(badge, fontSize = 11.sp, color = Mono.Pine, fontWeight = FontWeight.Medium) }
        }
        LineIcon(Mark.Next, Mono.Hint, iconSize = 14.dp)
    }
}

@Composable
internal fun MyInformationScreen(title: String, body: String, onBack: () -> Unit) {
    if (title == "数据与隐私") {
        PrivacyTransparencyScreen(body = body, onBack = onBack)
        return
    }
    LazyColumn(
        Modifier.fillMaxSize().background(Mono.sky),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GlassCircleIcon(Mark.Back, "返回我的", Mono.Black, size = 40.dp, click = onBack)
                EditHeadline(title)
            }
        }
        item { VisualBanner("交易有据", body, EvidenceMotif.TRACE) }
    }
}

/** 端侧隐私脱敏透明仪 + 实时性能看板（全部读自本机 EngineApi.getLocalTelemetry，零虚构数据）。 */
@Composable
private fun PrivacyTransparencyScreen(body: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val app = remember(context) { context.applicationContext as? EmptorApplication }
    var snapshot by remember { mutableStateOf<LocalTelemetrySnapshot?>(null) }
    var showRaw by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(app) {
        snapshot = withContext(Dispatchers.IO) {
            ((app?.engine as? LocalTelemetryApi)?.getLocalTelemetry() as? EngineResult.Ok)?.data
        } ?: LocalTelemetrySnapshot()
    }

    val data = snapshot ?: LocalTelemetrySnapshot()
    val latencyLabel = when {
        data.lastRagSearchMs > 0.0 -> String.format(Locale.ROOT, "%.1f ms", data.lastRagSearchMs)
        data.avgRagSearchMs > 0.0 -> String.format(Locale.ROOT, "%.1f ms", data.avgRagSearchMs)
        else -> "待检索"
    }
    val sizeLabel = if (data.localDbSizeKb >= 1024L) {
        String.format(Locale.ROOT, "%.1f MB", data.localDbSizeKb / 1024.0)
    } else {
        "${data.localDbSizeKb} KB"
    }

    LazyColumn(
        Modifier.fillMaxSize().background(Mono.sky),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                GlassCircleIcon(Mark.Back, "返回我的", Mono.Black, size = 40.dp, click = onBack)
                Text("数据与隐私透明仪", Modifier.weight(1f), fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Mono.Black)
                Box(
                    Modifier.clip(CircleShape).background(Mono.StatusOkBg).padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text("100% 端侧", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Mono.StatusOkFg)
                }
            }
        }

        // 2x2 本机实时运行 KPI 卡片（严格 24 = 12 + 12 同心圆角）
        item {
            Column(Modifier.fillMaxWidth().glass(24).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "本机实时运行指标",
                    Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = Mono.Black,
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TelemetryKpiTile(
                        value = "${data.maskedFieldCount} 次",
                        label = "已拦截出站敏感词",
                        modifier = Modifier.weight(1f),
                    )
                    TelemetryKpiTile(
                        value = latencyLabel,
                        label = "端侧 RAG 召回耗时",
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TelemetryKpiTile(
                        value = "${data.cloudUploadedImages} 张",
                        label = "云端留存原始截图",
                        modifier = Modifier.weight(1f),
                    )
                    TelemetryKpiTile(
                        value = sizeLabel,
                        label = "本机记忆库（${data.ragAuthorizedCount} 条）",
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        // 出站脱敏前后实时对照窗
        item {
            Column(Modifier.fillMaxWidth().glass(24).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("出站脱敏对照预览", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Mono.Black)
                        Text(
                            if (data.maskSampleIsReal) "来自本机最近一次真实脱敏记录" else "示例演示 · 本机 Redactor 实时脱敏",
                            fontSize = 11.sp,
                            color = Mono.Muted,
                        )
                    }
                    Row(
                        Modifier.clip(CircleShape).background(Mono.Slot).padding(2.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        listOf(false to "发出前", true to "本机原文").forEach { (rawFlag, label) ->
                            val on = showRaw == rawFlag
                            Box(
                                Modifier
                                    .clip(CircleShape)
                                    .background(if (on) Mono.White else Mono.Slot)
                                    .clickable { showRaw = rawFlag }
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                            ) {
                                Text(
                                    label,
                                    fontSize = 11.sp,
                                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (on) Mono.Black else Mono.Muted,
                                )
                            }
                        }
                    }
                }
                Column(
                    Modifier.fillMaxWidth().insetSlot(12).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        Modifier
                            .clip(CircleShape)
                            .background(if (showRaw) Mono.ClayTint else Mono.StatusOkBg)
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(
                            if (showRaw) "仅存本机沙盒 · 不上传" else "已自动等长遮盖 · 允许出站",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (showRaw) Mono.Clay else Mono.StatusOkFg,
                        )
                    }
                    val displaySample = if (showRaw) data.maskSampleRaw.ifBlank { "暂无样本" } else data.maskSampleMasked.ifBlank { "暂无样本" }
                    val styledSample = remember(displaySample, showRaw, Mono.night) {
                        buildAnnotatedString {
                            if (showRaw) {
                                append(displaySample)
                            } else {
                                var idx = 0
                                while (idx < displaySample.length) {
                                    if (displaySample[idx] == '█') {
                                        val start = idx
                                        while (idx < displaySample.length && displaySample[idx] == '█') idx++
                                        pushStyle(
                                            SpanStyle(
                                                color = Mono.StatusOkFg,
                                                background = Mono.StatusOkBg,
                                                fontWeight = FontWeight.SemiBold,
                                            ),
                                        )
                                        append("已遮盖(${idx - start}位)")
                                        pop()
                                    } else {
                                        append(displaySample[idx])
                                        idx++
                                    }
                                }
                            }
                        }
                    }
                    Text(
                        text = styledSample,
                        fontSize = 13.sp,
                        lineHeight = 22.sp,
                        color = Mono.Black,
                    )
                }
                Text(
                    "每次请求云端模型前必经本机 OutboundMasker 拦截手机号、身份证、银行卡、邮箱与长订单号，原始截图始终保留在本机。",
                    Modifier.padding(horizontal = 4.dp),
                    fontSize = 11.sp,
                    lineHeight = 17.sp,
                    color = Mono.Muted,
                )
            }
        }

        // 本机防脏文本治理与隐私承诺
        item {
            Column(Modifier.fillMaxWidth().glass(24).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "本机数据洁净度与留存原则",
                    Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = Mono.Black,
                )
                Row(
                    Modifier.fillMaxWidth().ceramicSubcard(12).padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("四层防脏文本管道", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Mono.Black)
                        Text(
                            "本轮已自动拦截 ${data.blockedNoiseCount} 条低质导航/追踪噪声片段",
                            fontSize = 11.sp,
                            color = Mono.Muted,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                        )
                    }
                    Box(Modifier.clip(CircleShape).background(Mono.StatusOkBg).padding(horizontal = 9.dp, vertical = 4.dp)) {
                        Text("运行中", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Mono.StatusOkFg)
                    }
                }
                Text(body, Modifier.padding(horizontal = 4.dp, vertical = 4.dp), fontSize = 12.sp, lineHeight = 19.sp, color = Mono.Muted)
            }
        }
    }
}

@Composable
private fun TelemetryKpiTile(value: String, label: String, modifier: Modifier = Modifier) {
    Column(
        modifier.insetSlot(12).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            value,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            color = Mono.Black,
            style = TextStyle(fontFeatureSettings = "tnum"),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(label, fontSize = 11.sp, color = Mono.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
