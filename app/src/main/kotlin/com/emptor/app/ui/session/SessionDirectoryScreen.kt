package com.emptor.app.ui.session

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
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
private fun directoryTime(millis: Long) = directoryTimeFormat.format(localTime(millis))
private fun dayTitle(day: LocalDate, today: LocalDate): String = when (day) {
    today -> "今天"
    today.minusDays(1) -> "昨天"
    else -> day.toString()
}

/** First layer: only real sessions returned by D; no invented product counts. */
@Composable
internal fun SessionDirectoryScreen(
    state: SessionUiState,
    onNew: () -> Unit,
    onOpen: (String) -> Unit,
    onRefresh: () -> Unit,
) {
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
                        if (state.history.status == UiStatus.READY) CalmMeta("${state.history.value.orEmpty().size} 笔交易")
                    }
                    EditAction("+ 新建交易", onNew, enabled = !state.changing)
                }
            }
        }
        when (state.history.status) {
            UiStatus.LOADING -> item { CircularProgressIndicator(Modifier.size(24.dp)) }
            UiStatus.ERROR -> item {
                CalmNote("无法读取交易", state.history.message ?: "请重试")
                EditAction("重新读取", onRefresh, Modifier.fillMaxWidth())
            }
            else -> {
                val sessions = state.history.value.orEmpty()
                if (sessions.isEmpty()) item { DirectoryEmpty("还没有开始的交易", "新建交易后，即可添加材料并核对。") }
                val today = LocalDate.now()
                sessions.sortedByDescending { it.createdAt }.groupBy { localTime(it.createdAt).toLocalDate() }
                    .forEach { (day, rows) ->
                        item(key = "day-" + day) { CalmSection(dayTitle(day, today), "${rows.size} 笔") }
                        items(rows, key = { it.sessionId }) { session ->
                            val date = directoryTime(session.createdAt)
                            CalmRow(session.title.ifBlank { "未命名交易 · " + date },
                                (if (session.endedAt != null) "已结束" else "进行中") + " · " + date,
                                onClick = { if (!state.changing) onOpen(session.sessionId) }, leading = "▤")
                        }
                    }
            }
        }
    }
}

/** D v1.6 group queries are not yet exposed. Never fabricate a product or group count. */
@Composable
internal fun SessionDirectoryDetail(
    session: SessionInfo?,
    analysis: DataState<AnalysisStatus>,
    onBack: () -> Unit,
    onMaterials: () -> Unit,
    onCapture: () -> Unit,
    onReview: () -> Unit,
    onDialogue: () -> Unit,
    onEnd: () -> Unit,
    changing: Boolean = false,
    notice: String? = null,
    historyStatus: UiStatus = UiStatus.READY,
    onRefresh: () -> Unit = {},
) {
    var confirmEnd by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    if (confirmEnd) AlertDialog(
        onDismissRequest = { confirmEnd = false },
        title = { Text("结束本次交易？") },
        text = { Text("结束后保留材料与记录，不再接收新材料。") },
        confirmButton = { TextButton(onClick = { confirmEnd = false; onEnd() }) { Text("结束交易") } },
        dismissButton = { TextButton(onClick = { confirmEnd = false }) { Text("取消") } },
    )
    LazyColumn(contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.weight(1f)) { BackRow("交易目录", onBack) }; RefreshIcon(onRefresh) } }
        item { EditHeadline(session?.let { it.title.ifBlank { "未命名交易 · " + directoryTime(it.createdAt) } } ?: "交易详情") }
        val ended = session?.endedAt != null || analysis.value?.ended == true
        val info = analysis.value
        item {
            CalmMeta(if (ended) "历史交易 · 只读" else when {
                analysis.status == UiStatus.ERROR -> "核对状态暂不可用"
                analysis.status == UiStatus.LOADING -> "读取中…"
                info?.phase == AnalysisPhase.PROCESSING -> "核对中…"
                info != null -> "${info.materialCount} 份材料"
                else -> "交易记录"
            })
        }
        item { CalmMeta("商品分组暂不可用 · 当前按交易核对") }
        notice?.let { item { CalmMeta(it) } }
        if (session == null) {
            item { CalmMeta(if (historyStatus == UiStatus.ERROR) "读取交易失败" else "正在读取交易…") }
            item { TextButton(onClick = onRefresh) { Text("重新读取") } }
        } else {
            item { ArtActionCard("核对对话","材料、处理进度与确认点",EvidenceMotif.DIALOG,onDialogue) }
            item { CalmRow(if (ended) "查看材料" else "添加或查看材料", "本会话的真实材料", onMaterials, leading = "▧") }
            if (!ended) item { CalmRow("开始监听", "读取目标应用页面", onCapture, leading = "◎") }
            item {
                CalmRow("旧版会话核对", "未按商品分组，仅供查看已有会话结果", onReview, leading = "✓")
            }
            if (!ended) item { TextButton(onClick = { confirmEnd = true }, enabled = !changing) { Text("结束交易") } }
        }
    }
}
