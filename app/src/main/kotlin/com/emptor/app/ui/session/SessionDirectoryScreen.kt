package com.emptor.app.ui.session

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.emptor.app.ui.DataState
import com.emptor.app.ui.UiStatus
import com.emptor.app.ui.components.*
import com.emptor.engine.api.SessionInfo
import com.emptor.engine.api.AnalysisStatus
import com.emptor.engine.api.AnalysisPhase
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
internal fun sessionDisplayTitles(rows: List<SessionInfo>): Map<String,String> {
    fun base(row:SessionInfo)=row.title.ifBlank{"未命名交易"}
    return rows.groupBy { base(it) to directoryTime(it.createdAt) }.values.flatMap { matches ->
        val ordered=matches.sortedWith(compareBy<SessionInfo>{it.createdAt}.thenBy{it.sessionId})
        ordered.mapIndexed { index,row ->
            row.sessionId to if(ordered.size==1) base(row) else base(row)+" #"+(index+1)
        }
    }.toMap()
}

/** First layer: only real sessions returned by D; no invented product counts. */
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
    var pendingDelete by remember { mutableStateOf<SessionInfo?>(null) }
    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除这笔交易？") },
            text = {
                Text(
                    "「" + target.title.ifBlank { "未命名交易" } + "」会从交易目录消失；" +
                        "材料原文、核对记录与报告会一起从本机删除，无法恢复。",
                )
            },
            confirmButton = {
                TextButton(enabled = !state.changing, onClick = { pendingDelete = null; onDelete(target.sessionId) }) {
                    Text("删除交易")
                }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("取消") } },
        )
    }
    LazyColumn(
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        EditHeadline("交易有据")
                        CalmMeta("买前核对 · 留存原文")
                    }
                    EvidenceArt(EvidenceMotif.TRACE, Modifier.size(64.dp))
                    RefreshIcon(onRefresh)
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        CalmSection("交易目录")
                    }
                    EditAction("新建交易", onNew, enabled = !state.changing)
                }
            }
        }
        if (pendingShareCount > 0) item { CalmNote("有 ${pendingShareCount} 份待提交材料", "选择未结束的交易，或新建交易后确认提交。") }
        intakeNotice?.let { item { CalmMeta(it) } }
        when (state.history.status) {
            UiStatus.LOADING -> item { CircularProgressIndicator(Modifier.size(20.dp), color=EditPalette.Forest, strokeWidth=2.dp) }
            UiStatus.ERROR -> item {
                CalmNote("无法读取交易", state.history.message ?: "请重试")
                EditAction("重新读取", onRefresh, Modifier.fillMaxWidth())
            }
            else -> {
                val sessions = state.history.value.orEmpty()
                val displayTitles=sessionDisplayTitles(sessions)
                if (sessions.isEmpty()) item { DirectoryEmpty("还没有开始的交易", "新建交易后，即可添加材料并核对。") }
                val today = LocalDate.now()
                sessions.sortedByDescending { it.createdAt }.groupBy { localTime(it.createdAt).toLocalDate() }
                    .forEach { (day, rows) ->
                        item(key = "day-" + day) { CalmSection(dayTitle(day, today), "${rows.size} 笔") }
                        items(rows, key = { it.sessionId }) { session ->
                            val date = directoryTime(session.createdAt)
                            CalmRow(displayTitles.getValue(session.sessionId),
                                sessionDirectoryStatus(session, session.sessionId == processingSessionId) + (if (session.endedAt == null) " · " + date else ""),
                                onClick = { if (!state.changing) onOpen(session.sessionId) }, leading = "▤",
                                trailing = {
                                    var menuOpen by remember(session.sessionId) { mutableStateOf(false) }
                                    Box {
                                        IconButton(onClick = { menuOpen = true }, enabled = !state.changing) {
                                            LineIcon(Mark.More, modifier=Modifier.semantics { contentDescription = "会话操作" })
                                        }
                                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                            DropdownMenuItem(
                                                text = { Text("删除交易") },
                                                onClick = { menuOpen = false; pendingDelete = session },
                                            )
                                        }
                                    }
                                },
                            )
                        }
                    }
            }
        }
    }
}
