package com.emptor.app.ui.session

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import com.emptor.app.ui.products.InterestStore
import com.emptor.app.ui.products.readParameters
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

/** 展示层友好会话名：历史未命名会话自动从首个干净材料标题推导，不改写 D 底层存储。 */
private fun friendlySessionTitle(baseTitle: String, materials: List<MaterialInfo>, createdAt: Long): String {
    val cleanBase = displayMaterialText(baseTitle).trim()
    val isUnnamed = cleanBase.isBlank() || cleanBase.startsWith("未命名")
    if (!isUnnamed) return cleanBase
    val inferred = materials.firstNotNullOfOrNull { m ->
        val candidate = cleanMaterialLabel(m.title, "")
        candidate.takeIf { it.length >= 2 }
    }
    return inferred ?: "购物会话 · ${directoryTime(createdAt).take(5)}"
}

/** Tab 2：按会话分类展示采集材料库（待确认优先，历史折叠）。 */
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
    onOpenProduct: (String,String) -> Unit = { _,_ -> },
) {
    val context = LocalContext.current
    val app = remember(context) { context.applicationContext as? EmptorApplication }
    var pendingDelete by remember { mutableStateOf<SessionInfo?>(null) }
    var searchOpen by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val store = remember(context) { InterestStore(context) }
    var showEnded by remember { mutableStateOf(false) }
    var summaries by remember { mutableStateOf<Map<String, DirectorySummary>>(emptyMap()) }
    var sessionMaterials by remember { mutableStateOf<Map<String, List<MaterialInfo>>>(emptyMap()) }
    var loadedIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    val sessions = state.history.value.orEmpty()
    val sessionIdsKey = remember(sessions) { sessions.map { "${it.sessionId}:${it.pendingCount}:${it.groupCount}:${it.endedAt}" } }
    LaunchedEffect(app, sessionIdsKey, state.history.status) {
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
            val summary = withContext(Dispatchers.IO) {
                val id = s.sessionId
                val interests = store.read(id)
                val points = (engine.listPoints(id) as? EngineResult.Ok)?.data.orEmpty()
                    .filter { it.status == "PENDING" }.sortedByDescending { it.severity }
                val groups = (engine.listGroups(id) as? EngineResult.Ok)?.data.orEmpty()
                    .filter { it.groupKey != "UNGROUPED" && it.materialCount > 0 }
                val missing = if (interests.required.isEmpty() || s.endedAt != null) emptyList()
                    else readParameters(engine,id,s.title).missing(interests)
                val top = points.firstOrNull()
                DirectorySummary(groups.map { it.groupKey to it.title },top?.severity ?: 0,
                    top?.title ?: missing.firstOrNull(),missing.size,
                    maxOf(s.createdAt,interests.updated,list.maxOfOrNull { it.capturedAt } ?: 0))
            }
            summaries = summaries + (s.sessionId to summary)
            sessionMaterials = sessionMaterials + (s.sessionId to list)
            loadedIds = loadedIds + s.sessionId
        }
    }

    pendingDelete?.let { target ->
        val friendly = friendlySessionTitle(target.title, sessionMaterials[target.sessionId].orEmpty(), target.createdAt)
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除这笔交易？") },
            text = {
                Text("「$friendly」会从材料库消失；材料原文、核对记录与报告会一起从本机删除，无法恢复。")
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
        modifier = Modifier.fillMaxSize().background(Mono.sky),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("材料", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = Mono.Black, letterSpacing = (-0.5).sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        GlassCircleIcon(
                            mark = Mark.Search,
                            label = "搜索材料会话",
                            color = if (searchOpen) Mono.Pine else Mono.Black,
                            containerColor = if (searchOpen) Mono.PineTint else Mono.White.copy(alpha = 0.94f),
                            size = 38.dp,
                        ) {
                            searchOpen = !searchOpen
                            if (!searchOpen) query = ""
                        }
                        GlassCircleIcon(
                            mark = Mark.Plus,
                            label = "新建商品会话",
                            color = Mono.Pine,
                            size = 38.dp,
                        ) { if (!state.changing) onNew() }
                        RefreshIcon(onRefresh)
                    }
                }
                if (searchOpen) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .glass(18)
                            .padding(horizontal = 14.dp, vertical = 11.dp),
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
                                    if (query.isEmpty()) Text("按商品名或会话名筛选", color = Mono.Hint, fontSize = 13.sp)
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
                Box(Modifier.fillMaxWidth().padding(vertical = 28.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(20.dp), color = Mono.Pine, strokeWidth = 2.dp)
                }
            }
            UiStatus.ERROR -> item {
                CalmNote("无法读取材料会话", state.history.message ?: "请重试")
                EditAction("重新读取", onRefresh, Modifier.fillMaxWidth())
            }
            else -> {
                val baseTitles = sessionDisplayTitles(sessions)
                val enriched = sessions.map { s ->
                    val mats = sessionMaterials[s.sessionId].orEmpty()
                    val loaded = s.sessionId in loadedIds
                    val title = friendlySessionTitle(baseTitles.getValue(s.sessionId), mats, s.createdAt)
                    Triple(s, mats, Pair(loaded, title))
                }.filter { (s, mats, meta) ->
                    val (_, title) = meta
                    val matchesQuery = query.isBlank() ||
                        title.contains(query.trim(), ignoreCase = true) ||
                        mats.any { it.title.orEmpty().contains(query.trim(), ignoreCase = true) }
                    matchesQuery || summaries[s.sessionId]?.groups.orEmpty().any { it.second.contains(query.trim(),true) }
                }.sortedWith(
                    compareByDescending<Triple<SessionInfo,List<MaterialInfo>,Pair<Boolean,String>>> {
                        val summary = summaries[it.first.sessionId]
                        when {
                            it.first.endedAt != null -> -1
                            it.first.pendingCount > 0 || (summary?.missing ?: 0)>0 -> 3 + (summary?.severity ?: 0)
                            it.first.sessionId == processingSessionId -> 2
                            it.second.isNotEmpty() || it.first.groupCount>0 -> 1
                            else -> 0
                        }
                    }.thenByDescending { it.first.pendingCount + (summaries[it.first.sessionId]?.missing ?: 0) }
                        .thenByDescending { summaries[it.first.sessionId]?.updated ?: it.first.createdAt },
                )

                if (enriched.isEmpty()) item {
                    DirectoryEmpty(
                        if (sessions.isEmpty()) "还没有会话材料" else "没有匹配的会话",
                        if (sessions.isEmpty()) "在聊天页新建商品会话并采集截图，材料会自动按会话归类在这里。" else "换个关键词试试。",
                    )
                }
                val past = enriched.filter { it.first.endedAt != null }
                val visible = enriched.filter { it.first.endedAt == null } +
                    if (showEnded || query.isNotBlank()) past else emptyList()
                visible.forEach { (session, materials, meta) ->
                    if (session.sessionId == past.firstOrNull()?.first?.sessionId && query.isBlank()) item {
                        TextButton(onClick={showEnded=false}) { Text("收起已结束的会话") }
                    }
                    item(key=session.sessionId) {
                        val (loaded, title) = meta
                        SessionMaterialGroupCard(
                            title = title,
                            summary = summaries[session.sessionId],
                            onProduct = { key -> onOpenProduct(session.sessionId,key) },
                            session = session,
                            materials = materials,
                            materialsLoaded = loaded,
                            processing = session.sessionId == processingSessionId,
                            changing = state.changing,
                            onOpen = { if (!state.changing) onOpen(session.sessionId) },
                            onDelete = { pendingDelete = session },
                        )
                    }
                }
                if (past.isNotEmpty() && !showEnded && query.isBlank()) item {
                    TextButton(onClick={showEnded=true}) { Text("已结束的会话（"+past.size+"）  〉") }
                }
            }
        }
    }
}

private data class DirectorySummary(
    val groups: List<Pair<String,String>>, val severity: Int, val issue: String?, val missing: Int, val updated: Long,
)

@Composable
private fun SessionMaterialGroupCard(
    summary: DirectorySummary?,
    onProduct: (String) -> Unit,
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
            .glass(24)
            .pressBounce(onClick = onOpen)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Mono.Black, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val countText = if (materialsLoaded) "${materials.size} 份材料" else "读取中…"
                val subText = when {
                    session.endedAt != null -> "$countText · 已结束"
                    processing -> "$countText · 核对中"
                    else -> "$countText · ${directoryTime(session.createdAt)}"
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(subText, fontSize = 12.sp, color = Mono.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (session.pendingCount > 0 && session.endedAt == null) {
                        Box(
                            Modifier
                                .clip(CircleShape)
                                .background(Mono.ClayTint)
                                .padding(horizontal = 8.dp, vertical = 2.dp),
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
                        .background(Mono.Slot)
                        .semantics { contentDescription = "会话操作" }
                        .pressBounce(enabled = !changing, pressedScale = 0.90f) { menuOpen = true },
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
        if (session.endedAt == null) {
            summary?.issue?.let { issue ->
                val remaining = session.pendingCount + summary.missing - 1
                val severe = summary.severity >= 3
                val toneBg = if (severe) Mono.ClayTint else Mono.PineTint
                val toneFg = if (severe) Mono.Clay else Mono.PineDeep
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(toneBg)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LineIcon(Mark.Warn, toneFg, iconSize = 14.dp)
                    Text(
                        issue,
                        Modifier.weight(1f),
                        color = toneFg,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (remaining > 0) {
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(7.dp))
                                .background(Mono.BadgeBg)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            Text("+$remaining", color = toneFg, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
            val shownGroups = summary?.groups?.take(2).orEmpty()
            if (shownGroups.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    shownGroups.forEachIndexed { idx, (key, name) ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .ceramicSubcard(12)
                                .pressBounce(enabled = !changing) { onProduct(key) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                Modifier
                                    .size(28.dp)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(Mono.Slot),
                                contentAlignment = Alignment.Center,
                            ) {
                                LineIcon(if (idx == 0) Mark.Sliders else Mark.Doc, Mono.Black, iconSize = 14.dp)
                            }
                            Text(
                                name,
                                Modifier.weight(1f),
                                fontSize = 13.sp,
                                color = Mono.Black,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontWeight = FontWeight.Medium,
                            )
                            Text("查看参数 ›", color = Mono.Muted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
        }
        if (materials.isNotEmpty() && summary?.groups.isNullOrEmpty() && session.endedAt == null) {
            // 严格等高（90dp）、等宽（3列）的 Bento 带清晰小图标材料格，对齐网页样板质感
            val preview = materials.take(3)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                preview.forEachIndexed { idx, mat ->
                    val badge = classifyMaterial(mat.title, mat.kind, mat.hasImage)
                    val highlight = badge.accent || (idx == 2 && mat.hasImage)
                    val cleanSummary = cleanMaterialLabel(mat.title, "#${mat.seq} ${badge.tag}")
                    Column(
                        Modifier
                            .weight(1f)
                            .height(90.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (highlight) Mono.PineTint else Mono.Slot)
                            .padding(10.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Box(
                            Modifier
                                .size(26.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Mono.BadgeBg),
                            contentAlignment = Alignment.Center,
                        ) {
                            LineIcon(
                                mark = badge.mark,
                                color = if (highlight) Mono.Pine else Mono.Black,
                                iconSize = 14.dp,
                            )
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                badge.tag,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (highlight) Mono.PineDeep else Mono.Black,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                cleanSummary,
                                fontSize = 11.sp,
                                color = if (highlight) Mono.PineDeep.copy(alpha = 0.78f) else Mono.Muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                if (preview.size < 3) {
                    repeat(3 - preview.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        } else if (session.endedAt != null || !summary?.groups.isNullOrEmpty()) {
            HorizontalDivider(thickness = 0.5.dp, color = Mono.Border)
            Row(
                Modifier.fillMaxWidth().padding(top = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val totalGroups = summary?.groups?.size ?: 0
                Text(
                    when {
                        session.endedAt != null -> "已归档会话"
                        totalGroups > 2 -> "全部 $totalGroups 件商品"
                        else -> "$totalGroups 件已归类"
                    },
                    fontSize = 12.sp,
                    color = Mono.Muted,
                )
                Text(
                    if (session.endedAt != null) "查看历史材料 ›" else "进入会话与对比 ›",
                    color = Mono.Pine,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        } else if (!materialsLoaded) {
            Text("正在整理本会话材料…", fontSize = 12.sp, color = Mono.Hint)
        } else {
            Row(
                Modifier
                    .fillMaxWidth()
                    .insetSlot(12)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LineIcon(Mark.Scan, Mono.Pine, iconSize = 15.dp)
                Text("暂无材料 · 点进会话开启自动采集", fontSize = 12.sp, color = Mono.Muted)
            }
        }
    }
}
