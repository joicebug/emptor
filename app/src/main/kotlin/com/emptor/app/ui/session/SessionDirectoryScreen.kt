package com.emptor.app.ui.session

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.emptor.app.EmptorApplication
import com.emptor.app.ui.UiStatus
import com.emptor.app.ui.components.*
import com.emptor.app.ui.dialogue.glass
import com.emptor.app.ui.theme.Mono
import com.emptor.engine.api.EngineResult
import com.emptor.engine.api.MaterialInfo
import com.emptor.engine.api.SessionInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val directoryTimeFormat = DateTimeFormatter.ofPattern("MM-dd HH:mm", Locale.ROOT)
private fun localTime(millis: Long) = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
internal fun directoryTime(millis: Long) = directoryTimeFormat.format(localTime(millis))
private fun dayTitle(day: LocalDate, today: LocalDate): String = when (day) {
    today -> "今天"
    today.minusDays(1) -> "昨天"
    else -> day.toString()
}

internal fun sessionDirectoryStatus(session: SessionInfo, processing: Boolean): String = when {
    session.endedAt != null -> "已结束 · " + directoryTime(requireNotNull(session.endedAt))
    processing -> "核对中…"
    else -> "${session.groupCount} 个商品 · ${session.pendingCount} 件待确认"
}

/** Disambiguate identical displayed titles in the same minute without modifying D's persisted names. */
internal fun sessionDisplayTitles(rows: List<SessionInfo>): Map<String, String> {
    fun base(row: SessionInfo) = row.title.ifBlank { "未命名交易" }
    return rows.groupBy { base(it) to directoryTime(it.createdAt) }.values.flatMap { matches ->
        val ordered = matches.sortedWith(compareBy<SessionInfo> { it.createdAt }.thenBy { it.sessionId })
        ordered.mapIndexed { index, row ->
            row.sessionId to if (ordered.size == 1) base(row) else base(row) + " #" + (index + 1)
        }
    }.toMap()
}

/** Tab 2：按会话分类展示采集材料库（雾松青悬浮玻璃 v2），全部材料与计数均来自引擎真实数据。 */
@Composable
internal fun SessionDirectoryScreen(
    state: SessionUiState,
    onNew: () -> Unit,
    onOpen: (String) -> Unit,
    onRefresh: () -> Unit,
    processingSessionId: String? = null,
    pendingShareCount: Int = 0,
    intakeNotice: String? = null,
    onDelete: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val app = remember(context) { context.applicationContext as? EmptorApplication }
    var pendingDelete by remember { mutableStateOf<SessionInfo?>(null) }
    var searchOpen by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var sessionMaterials by remember { mutableStateOf<Map<String, List<MaterialInfo>>>(emptyMap()) }
    var loadedIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    val sessions = state.history.value.orEmpty()
    val sessionIdsKey = remember(sessions) { sessions.map { "${it.sessionId}:${it.pendingCount}:${it.groupCount}:${it.endedAt}" } }
    LaunchedEffect(app, sessionIdsKey) {
        val engine = app?.engine ?: return@LaunchedEffect
        if (sessions.isEmpty()) {
            sessionMaterials = emptyMap()
            loadedIds = emptySet()
            return@LaunchedEffect
        }
        val ordered = sessions.sortedByDescending { it.createdAt }
        for (s in ordered) {
            val list = withContext(Dispatchers.IO) {
                val res = runCatching { engine.getMaterials(s.sessionId) }.getOrNull()
                if (res is EngineResult.Ok) res.data.filter { it.state != "DELETED" }.sortedByDescending { it.seq }
                else emptyList()
            }
            sessionMaterials = sessionMaterials + (s.sessionId to list)
            loadedIds = loadedIds + s.sessionId
        }
    }

    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除这笔交易？") },
            text = {
                Text(
                    "「" + target.title.ifBlank { "未命名交易" } + "」会从材料库消失；" +
                        "材料原文、核对记录与报告会一起从本机删除，无法恢复。",
                )
            },
            confirmButton = {
                TextButton(enabled = !state.changing, onClick = { pendingDelete = null; onDelete(target.sessionId) }) {
                    Text("删除交易", color = Mono.Clay)
                }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("取消") } },
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(Mono.Canvas),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 92.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("材料", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Mono.Black)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        GlassCircleIcon(
                            mark = Mark.Search,
                            label = "搜索材料会话",
                            color = if (searchOpen) Mono.Pine else Mono.Muted,
                            containerColor = if (searchOpen) Mono.PineTint else Mono.White.copy(alpha = 0.90f),
                            size = 36.dp,
                        ) {
                            searchOpen = !searchOpen
                            if (!searchOpen) query = ""
                        }
                        GlassCircleIcon(
                            mark = Mark.Plus,
                            label = "新建商品会话",
                            color = Mono.Pine,
                            size = 36.dp,
                        ) { if (!state.changing) onNew() }
                        RefreshIcon(onRefresh)
                    }
                }
                if (searchOpen) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .glass(16)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        LineIcon(Mark.Search, Mono.Muted, iconSize = 15.dp)
                        BasicTextField(
                            value = query,
                            onValueChange = { query = it },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = Mono.Black),
                            decorationBox = { inner ->
                                Box {
                                    if (query.isEmpty()) Text("按会话名筛选材料", color = Mono.Hint, fontSize = 13.sp)
                                    inner()
                                }
                            },
                        )
                    }
                }
            }
        }
        if (pendingShareCount > 0) item {
            CalmNote("有 $pendingShareCount 份待提交材料", "点开未结束的会话，或新建会话后确认入库。")
        }
        intakeNotice?.let { item { CalmMeta(it) } }
        when (state.history.status) {
            UiStatus.LOADING -> item {
                Box(Modifier.fillMaxWidth().padding(vertical = 24.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(20.dp), color = Mono.Pine, strokeWidth = 2.dp)
                }
            }
            UiStatus.ERROR -> item {
                CalmNote("无法读取材料会话", state.history.message ?: "请重试")
                EditAction("重新读取", onRefresh, Modifier.fillMaxWidth())
            }
            else -> {
                val displayTitles = sessionDisplayTitles(sessions)
                val filtered = sessions.filter {
                    query.isBlank() || displayTitles.getValue(it.sessionId).contains(query.trim(), ignoreCase = true)
                }
                if (filtered.isEmpty()) item {
                    DirectoryEmpty(
                        if (sessions.isEmpty()) "还没有会话材料" else "未找到匹配会话",
                        if (sessions.isEmpty()) "在聊天页新建商品会话并采集截图，材料会自动按会话归类在这里。" else "换个关键词试试。",
                    )
                }
                val today = LocalDate.now()
                filtered.sortedByDescending { it.createdAt }
                    .groupBy { localTime(it.createdAt).toLocalDate() }
                    .forEach { (day, rows) ->
                        item(key = "day-$day") {
                            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(dayTitle(day, today), fontSize = 12.sp, fontWeight = FontWeight.Medium, color = Mono.Pine)
                                Text("${rows.size} 个会话", fontSize = 11.sp, color = Mono.Hint)
                            }
                        }
                        items(rows, key = { it.sessionId }) { session ->
                            val materials = sessionMaterials[session.sessionId].orEmpty()
                            SessionMaterialGroupCard(
                                title = displayMaterialText(displayTitles.getValue(session.sessionId)),
                                session = session,
                                materials = materials,
                                materialsLoaded = session.sessionId in loadedIds,
                                processing = session.sessionId == processingSessionId,
                                changing = state.changing,
                                onOpen = { if (!state.changing) onOpen(session.sessionId) },
                                onDelete = { pendingDelete = session },
                            )
                        }
                    }
            }
        }
    }
}

@Composable
private fun SessionMaterialGroupCard(
    title: String,
    session: SessionInfo,
    materials: List<MaterialInfo>,
    materialsLoaded: Boolean,
    processing: Boolean,
    changing: Boolean,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
) {
    var menuOpen by remember(session.sessionId) { mutableStateOf(false) }
    Column(
        Modifier
            .fillMaxWidth()
            .glass(20)
            .clickable(onClick = onOpen)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Mono.Black, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val countPrefix = if (materialsLoaded) "${materials.size} 份材料 · " else ""
                val statusText = when {
                    session.endedAt != null -> "${countPrefix}已结束 · ${directoryTime(session.endedAt!!)}"
                    processing -> "${countPrefix}核对中…"
                    else -> "$countPrefix${session.groupCount} 商品 · ${directoryTime(session.createdAt)}"
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(statusText, fontSize = 12.sp, color = Mono.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (session.pendingCount > 0 && session.endedAt == null) {
                        Box(
                            Modifier
                                .clip(CircleShape)
                                .background(Mono.ClayTint)
                                .padding(horizontal = 6.dp, vertical = 1.dp),
                        ) {
                            Text("${session.pendingCount} 待问", fontSize = 11.sp, color = Mono.Clay, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
            Box {
                Box(
                    Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(Mono.Subtle)
                        .semantics { contentDescription = "会话操作" }
                        .clickable(enabled = !changing) { menuOpen = true },
                    contentAlignment = Alignment.Center,
                ) {
                    LineIcon(Mark.More, Mono.Muted, iconSize = 15.dp)
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(text = { Text("查看材料与对比") }, onClick = { menuOpen = false; onOpen() })
                    DropdownMenuItem(text = { Text("删除交易", color = Mono.Clay) }, onClick = { menuOpen = false; onDelete() })
                }
            }
        }
        if (materials.isNotEmpty()) {
            val preview = materials.take(3)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                preview.forEachIndexed { idx, mat ->
                    val highlight = idx == preview.lastIndex && mat.hasImage
                    Column(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (highlight) Mono.PineTint else Mono.Canvas)
                            .border(0.75.dp, if (highlight) Mono.Mint else Mono.Border, RoundedCornerShape(12.dp))
                            .padding(horizontal = 9.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        LineIcon(
                            mark = if (mat.hasImage) Mark.Scan else Mark.Doc,
                            color = if (highlight) Mono.Pine else Mono.Muted,
                            iconSize = 14.dp,
                        )
                        val label = displayMaterialText(
                            mat.title?.takeIf { it.isNotBlank() }
                                ?: if (mat.hasImage) "截图 #${mat.seq}" else "原文 #${mat.seq}",
                        )
                        Text(
                            label,
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (highlight) Mono.Pine else Mono.Black,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (preview.size < 3) {
                    repeat(3 - preview.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        } else if (!materialsLoaded) {
            Text("正在读取材料…", fontSize = 12.sp, color = Mono.Hint)
        } else {
            Text("暂无已保存材料 · 点进会话开启自动采集", fontSize = 12.sp, color = Mono.Hint)
        }
    }
}
