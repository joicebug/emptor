package com.emptor.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.emptor.app.fixture.FixtureEngineApi
import com.emptor.app.ui.components.CardShape
import com.emptor.app.ui.components.LineAction
import com.emptor.app.ui.components.MonoPill
import com.emptor.app.ui.components.PaperCard
import com.emptor.app.ui.theme.Mono

/**
 * 会话生命周期与读屏开关必须由 D/C 的正式能力实现。
 * 本页面不定义第五个 EngineApi，不在 A 假造 session_id 或采集状态。
 */
@Composable
fun SessionControls(
    sessionId: String?,
    onSelectFixture: (String) -> Unit,
) {
    Column(
        modifier = Modifier
            .verticalScroll(rememberScrollState())
            .padding(start = 22.dp, end = 22.dp, top = 20.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(15.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Box(Modifier.size(6.dp).background(Mono.Pine, CircleShape))
            Text("会话", style = MaterialTheme.typography.labelMedium, color = Mono.Pine)
        }
        Text("一笔交易，\n一个清晰的会话。", style = MaterialTheme.typography.headlineLarge, color = Mono.Black)
        Text("你来决定什么时候开始，什么时候开启读屏。", style = MaterialTheme.typography.bodyMedium, color = Mono.Muted)
        Spacer(Modifier.height(2.dp))

        // 当前会话：深松绿渐变卡。
        Box(Modifier.fillMaxWidth()) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .size(120.dp)
                    .background(
                        Brush.radialGradient(listOf(Mono.Mint.copy(alpha = .2f), Color.Transparent)),
                        CircleShape,
                    ),
            )
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(Brush.linearGradient(listOf(Mono.HeroTop, Mono.HeroBottom)), CardShape)
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Box(Modifier.size(6.dp).background(Mono.Mint, CircleShape))
                    Text("当前会话", fontSize = 11.sp, letterSpacing = 2.sp, color = Mono.Mint)
                }
                Text(
                    if (sessionId.isNullOrBlank()) "暂无会话" else "演示会话已载入",
                    color = Mono.White,
                    style = MaterialTheme.typography.titleLarge,
                )
                Text(
                    sessionId ?: "—",
                    color = Mono.Mint.copy(alpha = .85f),
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    "正式会话的建立与切换由 D 处理，当前只显示固定样例。",
                    color = Mono.Mint.copy(alpha = .75f),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        PaperCard(Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("读屏采集", style = MaterialTheme.typography.titleLarge, color = Mono.Black, modifier = Modifier.weight(1f))
                MonoPill("默认关闭")
            }
            Text(
                "仅在你明确开启后进行；10 分钟无操作只关闭读屏，不结束会话。",
                color = Mono.Muted,
                style = MaterialTheme.typography.bodyMedium,
            )
            LineAction("开启读屏 · 待 D/C 接入", {}, enabled = false, modifier = Modifier.fillMaxWidth())
        }

        PaperCard(Modifier.fillMaxWidth()) {
            Text("新建交易会话", style = MaterialTheme.typography.titleLarge, color = Mono.Black)
            Text(
                "用户主动新建时，旧会话才结束。会话不会在 24 小时后自动结束。",
                color = Mono.Muted,
                style = MaterialTheme.typography.bodyMedium,
            )
            LineAction("新建会话 · 待 D 接入", {}, enabled = false, modifier = Modifier.fillMaxWidth())
        }

        Text(
            "开发期样例 · 仅切换固定数据显示状态，不会调用真实后端或新建会话。",
            style = MaterialTheme.typography.bodySmall,
            color = Mono.Muted.copy(alpha = .85f),
            modifier = Modifier.padding(top = 2.dp),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FixtureChoice("正常", sessionId == FixtureEngineApi.READY_SESSION, Modifier.weight(1f)) {
                onSelectFixture(FixtureEngineApi.READY_SESSION)
            }
            FixtureChoice("空态", sessionId == FixtureEngineApi.EMPTY_SESSION, Modifier.weight(1f)) {
                onSelectFixture(FixtureEngineApi.EMPTY_SESSION)
            }
            FixtureChoice("错误", sessionId == FixtureEngineApi.ERROR_SESSION, Modifier.weight(1f)) {
                onSelectFixture(FixtureEngineApi.ERROR_SESSION)
            }
        }
        Spacer(Modifier.height(14.dp))
    }
}

@Composable
private fun FixtureChoice(
    title: String,
    selected: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .clickable(onClick = onClick)
            .background(
                if (selected) Mono.Pine.copy(alpha = .10f) else Mono.White,
                RoundedCornerShape(13.dp),
            )
            .padding(vertical = 13.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            title,
            color = if (selected) Mono.Pine else Mono.Muted,
            style = MaterialTheme.typography.labelLarge,
            textAlign = TextAlign.Center,
        )
    }
}
