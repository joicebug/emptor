package com.emptor.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.emptor.app.ui.components.CardShape
import com.emptor.app.ui.components.PaperCard
import com.emptor.app.ui.components.SectionTitle
import com.emptor.app.ui.components.SolidAction
import com.emptor.app.ui.components.ToneChip
import com.emptor.app.ui.theme.Mono
import com.emptor.app.ui.theme.riskColor
import com.emptor.app.ui.theme.riskLabel
import com.emptor.app.ui.theme.severityColor
import com.emptor.app.ui.theme.severityLabel
import com.emptor.engine.api.SessionSummary
import com.emptor.engine.api.SummaryItem
import java.util.Locale

/**
 * 只展示 D 给出的确认点列表及顺序，不计算风险或生成建议问法。
 * 多于 10 项时默认展示前三条，列表必须使用 LazyColumn。
 * 颜色仅是 severity/risk 枚举的展示映射，数值与排序全部来自 D。
 */
@Composable
fun HomeScreen(
    summaryState: DataState<SessionSummary>,
    onOpenPoint: (String) -> Unit,
    onRetry: () -> Unit,
    onCopySuggestion: (String) -> Unit,
    onAddMaterial: () -> Unit,
    listState: LazyListState = rememberLazyListState(),
) {
    var expanded by remember(summaryState.value?.sessionId) { mutableStateOf(false) }
    val summary = summaryState.value
    val all = summary?.items.orEmpty()
    val displayed = if (all.size > 10 && !expanded) all.take(3) else all

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxWidth(),
        // 底部留出 Dock 的高度：内容虽然从玻璃下面穿过（折射需要），
        // 但最后一项必须能滚到 Dock 之上，否则会被玻璃永久压住。
        contentPadding = PaddingValues(start = 22.dp, end = 22.dp, top = 20.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Box(Modifier.size(6.dp).background(Mono.Pine, CircleShape))
                    Text("买前核验 · 交易有据", style = MaterialTheme.typography.labelMedium, color = Mono.Pine)
                }
                Text("买之前，\n先问清楚。", style = MaterialTheme.typography.headlineLarge, color = Mono.Black)
                Text("把还没说清的事，变成能直接发给卖家的话。", style = MaterialTheme.typography.bodyMedium, color = Mono.Muted)
            }
        }

        when (summaryState.status) {
            UiStatus.LOADING -> {
                item {
                    StatePanel(
                        accent = Mono.Slate,
                        title = "正在整理待确认事项",
                        detail = "正在向当前会话获取结果。",
                    )
                }
            }
            UiStatus.EMPTY -> {
                item {
                    StatePanel(
                        accent = Mono.Pine,
                        title = "目前没有待确认事项",
                        detail = "本次未发现需要确认的问题。你可以继续补充交易材料。",
                    )
                }
                item { SolidAction("添加交易材料", onAddMaterial, Modifier.fillMaxWidth()) }
            }
            UiStatus.ERROR -> {
                item {
                    StatePanel(
                        accent = Mono.Clay,
                        title = "结果还没加载出来",
                        detail = summaryState.message ?: "请检查后重新获取。已提交的材料不会因展示失败而自动删除。",
                    )
                }
                item { SolidAction("重新获取结果", onRetry, Modifier.fillMaxWidth()) }
            }
            UiStatus.READY -> {
                item { HeroCard(count = summary?.unconfirmedCount ?: 0, onStart = { all.firstOrNull()?.let { onOpenPoint(it.pointId) } }) }
                item {
                    SectionTitle(
                        title = "待确认清单",
                        trailing = "共 ${summary?.unconfirmedCount ?: 0} 项 · 按 D 给出的顺序",
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    )
                }
                itemsIndexed(displayed, key = { _, point -> point.pointId }) { index, point ->
                    PointPreviewCard(
                        point = point,
                        position = index + 1,
                        onOpen = { onOpenPoint(point.pointId) },
                        onCopy = onCopySuggestion,
                    )
                }
                if (all.size > 10) {
                    item {
                        SolidAction(
                            label = if (expanded) "收起 · 仅显示前三条" else "展开全部 ${all.size} 条",
                            onClick = { expanded = !expanded },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                item {
                    TextButton(onClick = onAddMaterial, modifier = Modifier.fillMaxWidth()) {
                        Text("补充更多材料   ＋", color = Mono.Pine, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }

        item {
            Text(
                "界面使用固定演示数据 · 结论与排序由 D 的正式接口提供",
                style = MaterialTheme.typography.bodySmall,
                color = Mono.Muted.copy(alpha = .8f),
            )
        }
    }
}

/** 深松绿渐变的会话卡：一眼回答「还有几件事没确认」。 */
@Composable
private fun HeroCard(count: Int, onStart: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(218.dp),
    ) {
        // 右上角一枚柔和的光晕，避免深色大块显得死板。
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .size(150.dp)
                .background(
                    Brush.radialGradient(listOf(Mono.Mint.copy(alpha = .22f), androidx.compose.ui.graphics.Color.Transparent)),
                    CircleShape,
                ),
        )
        Column(
            Modifier
                .fillMaxWidth()
                .background(Brush.linearGradient(listOf(Mono.HeroTop, Mono.HeroBottom)), CardShape)
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Box(Modifier.size(6.dp).background(Mono.Mint, CircleShape))
                Text("当前会话", fontSize = 11.sp, letterSpacing = 2.sp, color = Mono.Mint)
            }
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    String.format(Locale.US, "%02d", count),
                    fontSize = 66.sp,
                    lineHeight = 70.sp,
                    fontWeight = FontWeight.Bold,
                    color = Mono.White,
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    "件事\n还没确认",
                    modifier = Modifier.padding(bottom = 8.dp),
                    style = MaterialTheme.typography.titleMedium,
                    color = Mono.Mint,
                    lineHeight = 21.sp,
                )
            }
            Spacer(Modifier.height(0.dp))
            Button(
                onClick = onStart,
                colors = ButtonDefaults.buttonColors(
                    containerColor = Mono.White,
                    contentColor = Mono.PineDeep,
                ),
                shape = RoundedCornerShape(14.dp),
                elevation = null,
                modifier = Modifier.fillMaxWidth().height(47.dp),
            ) {
                Text("从第一件事开始", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun StatePanel(accent: androidx.compose.ui.graphics.Color, title: String, detail: String) {
    PaperCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(8.dp).background(accent, CircleShape))
            Text(
                when (accent) {
                    Mono.Clay -> "暂时不可用"
                    Mono.Slate -> "正在准备"
                    else -> "本次会话"
                },
                style = MaterialTheme.typography.labelMedium,
                color = accent,
            )
        }
        Text(title, style = MaterialTheme.typography.titleLarge, color = Mono.Black)
        Text(detail, style = MaterialTheme.typography.bodyMedium, color = Mono.Muted)
    }
}

@Composable
private fun PointPreviewCard(
    point: SummaryItem,
    position: Int,
    onOpen: () -> Unit,
    onCopy: (String) -> Unit,
) {
    val severity = severityColor(point.severity)
    PaperCard(
        modifier = Modifier.fillMaxWidth(),
        onClick = onOpen,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 序号：小而克制，只表示 D 的展示顺序。
            Box(
                Modifier
                    .size(24.dp)
                    .background(Mono.Subtle, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    String.format(Locale.US, "%02d", position),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Mono.Muted,
                )
            }
            ToneChip(severityLabel(point.severity), severity)
            ToneChip(riskLabel(point.risk), riskColor(point.risk))
        }
        Text(
            point.title,
            style = MaterialTheme.typography.titleMedium,
            color = Mono.Black,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        point.suggestion?.takeIf(String::isNotBlank)?.let { suggestion ->
            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    Modifier
                        .padding(top = 4.dp)
                        .width(3.dp)
                        .height(30.dp)
                        .background(Mono.Pine.copy(alpha = .45f), RoundedCornerShape(2.dp)),
                )
                Text(
                    suggestion,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Mono.Muted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("看依据 · 进详情   →", style = MaterialTheme.typography.labelMedium, color = Mono.Pine)
            point.suggestion?.takeIf(String::isNotBlank)?.let { suggestion ->
                Button(
                    onClick = { onCopy(suggestion) },
                    shape = RoundedCornerShape(11.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Mono.Pine, contentColor = Mono.White),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                    elevation = null,
                    modifier = Modifier.height(36.dp),
                ) {
                    Text("复制问法", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}
