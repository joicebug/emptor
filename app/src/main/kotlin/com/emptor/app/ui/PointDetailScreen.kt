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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.emptor.app.data.PointAction
import com.emptor.app.ui.components.CardShape
import com.emptor.app.ui.components.PaperCard
import com.emptor.app.ui.components.ToneChip
import com.emptor.app.ui.theme.Mono
import com.emptor.app.ui.theme.dimLabel
import com.emptor.app.ui.theme.riskColor
import com.emptor.app.ui.theme.riskLabel
import com.emptor.app.ui.theme.severityColor
import com.emptor.app.ui.theme.severityLabel
import com.emptor.engine.api.Anchor
import com.emptor.engine.api.ConfirmPoint

/** 只展示 D 的完整 ConfirmPoint，不在前端推断结论或调整风险权重。 */
@Composable
fun PointDetailScreen(
    detail: DataState<ConfirmPoint>,
    action: PointAction?,
    onOpenAnchor: (Anchor) -> Unit,
    onCopySuggestion: (String) -> Unit,
    onRecordAction: (PointAction) -> Unit,
) {
    when (detail.status) {
        UiStatus.LOADING -> DetailMessage("正在获取确认点…", "正在读取本条结论和出处。")
        UiStatus.EMPTY -> DetailMessage("没有确认点", "此条内容暂不可用。")
        UiStatus.ERROR -> DetailMessage("详情暂不可用", detail.message ?: "请稍后重试。")
        UiStatus.READY -> {
            val point = detail.value ?: return
            LazyColumn(
                contentPadding = PaddingValues(start = 22.dp, end = 22.dp, top = 10.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(15.dp),
            ) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            Box(Modifier.size(6.dp).background(Mono.Pine, CircleShape))
                            Text("确认点 · ${dimLabel(point.dim)}", style = MaterialTheme.typography.labelMedium, color = Mono.Pine)
                        }
                        Text(point.title, style = MaterialTheme.typography.headlineMedium, color = Mono.Black)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ToneChip(severityLabel(point.severity), severityColor(point.severity))
                            ToneChip(riskLabel(point.risk), riskColor(point.risk))
                        }
                    }
                }
                item {
                    // 建议话术：深松绿渐变卡，是整页的视觉主角。
                    Box(Modifier.fillMaxWidth()) {
                        Box(
                            Modifier
                                .align(Alignment.TopEnd)
                                .size(120.dp)
                                .background(
                                    Brush.radialGradient(
                                        listOf(Mono.Mint.copy(alpha = .2f), androidx.compose.ui.graphics.Color.Transparent),
                                    ),
                                    CircleShape,
                                ),
                        )
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .background(
                                    Brush.linearGradient(listOf(Mono.HeroTop, Mono.HeroBottom)),
                                    CardShape,
                                )
                                .padding(22.dp),
                            verticalArrangement = Arrangement.spacedBy(13.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                Box(Modifier.size(6.dp).background(Mono.Mint, CircleShape))
                                Text("建议这样问卖家", fontSize = 11.sp, letterSpacing = 2.sp, color = Mono.Mint)
                            }
                            Text(point.suggestion, color = Mono.White, style = MaterialTheme.typography.titleLarge)
                            Button(
                                onClick = { onCopySuggestion(point.suggestion) },
                                modifier = Modifier.fillMaxWidth().height(47.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Mono.White, contentColor = Mono.PineDeep),
                                shape = RoundedCornerShape(14.dp),
                                elevation = null,
                            ) { Text("复制这句话", style = MaterialTheme.typography.labelLarge) }
                        }
                    }
                }
                item { FeedbackRow(action = action, onRecord = onRecordAction) }
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(Modifier.size(width = 18.dp, height = 3.dp).background(Mono.Pine.copy(alpha = .8f), CircleShape))
                            Text("原文依据", style = MaterialTheme.typography.titleLarge, color = Mono.Black)
                        }
                        Text("最多展示 3 条", style = MaterialTheme.typography.bodySmall, color = Mono.Muted)
                    }
                }
                itemsIndexed(point.anchors.take(3)) { index, anchor ->
                    val isText = anchor.box == null
                    PaperCard(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { onOpenAnchor(anchor) },
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier
                                    .size(24.dp)
                                    .background(if (isText) Mono.Slate.copy(alpha = .12f) else Mono.Pine.copy(alpha = .12f), CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    "0${index + 1}",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isText) Mono.Slate else Mono.Pine,
                                )
                            }
                            Text(
                                if (isText) "文字材料" else "截图材料",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isText) Mono.Slate else Mono.Pine,
                            )
                        }
                        Text("“${anchor.quote}”", style = MaterialTheme.typography.titleMedium, color = Mono.Black)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("材料 ${anchor.materialId}", color = Mono.Muted, style = MaterialTheme.typography.bodySmall)
                            Text(
                                if (isText) "按原文定位   →" else "看圈出位置   →",
                                style = MaterialTheme.typography.labelMedium,
                                color = Mono.Pine,
                            )
                        }
                    }
                }
                item {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "依据均由 D 的数据接口提供，前端不自行识别或生成结论。",
                        style = MaterialTheme.typography.bodySmall,
                        color = Mono.Muted.copy(alpha = .8f),
                    )
                }
            }
        }
    }
}

/**
 * S13 处置行：确认 / 跳过 / 误报。这是给画像的行为信号（跳过也是信号），
 * 不构成任何结论；点选只追加行为记录，证据链仍由 D 维护。
 */
@Composable
private fun FeedbackRow(action: PointAction?, onRecord: (PointAction) -> Unit) {
    PaperCard(modifier = Modifier.fillMaxWidth(), contentPadding = 16.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Box(Modifier.size(6.dp).background(Mono.Pine, CircleShape))
            Text("这一条对你有用吗", style = MaterialTheme.typography.labelMedium, color = Mono.Pine)
        }
        Text(
            action?.let {
                when (it) {
                    PointAction.CONFIRMED -> "已标记为「就这么回事」，之后同类问题会少打扰你。"
                    PointAction.SKIPPED -> "已跳过。跳过也会被记下来，用于调整以后的展示。"
                    PointAction.REJECTED -> "已标记为误报。该条只作排除，不会当作结论使用。"
                }
            } ?: "选一个就好，只影响你以后看到什么，不改变任何结论。",
            style = MaterialTheme.typography.bodySmall,
            color = Mono.Muted,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FeedbackButton("就这么回事", PointAction.CONFIRMED, action, onRecord)
            FeedbackButton("跳过", PointAction.SKIPPED, action, onRecord)
            FeedbackButton("误报", PointAction.REJECTED, action, onRecord)
        }
    }
}

@Composable
private fun FeedbackButton(
    label: String,
    value: PointAction,
    selected: PointAction?,
    onRecord: (PointAction) -> Unit,
) {
    val active = selected == value
    TextButton(
        onClick = { onRecord(value) },
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.textButtonColors(
            containerColor = if (active) Mono.Pine.copy(alpha = .10f) else Mono.Subtle,
            contentColor = if (active) Mono.Pine else Mono.Muted,
        ),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
    }
}

@Composable
private fun DetailMessage(title: String, subtitle: String) {
    Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge, color = Mono.Black)
        Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = Mono.Muted)
    }
}
