package com.emptor.app.entry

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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.emptor.app.ui.DataState
import com.emptor.app.ui.UiStatus
import com.emptor.app.ui.components.CardShape
import com.emptor.app.ui.components.PaperCard
import com.emptor.app.ui.theme.Mono

/** A 只接收用户主动提供的 URI；处理与分析由 D 的 submitMaterials 完成。 */
@Composable
fun MaterialInputSection(
    submission: DataState<String>?,
    onChooseImages: () -> Unit,
    onPaste: () -> Unit,
) {
    Column(
        modifier = Modifier
            .verticalScroll(rememberScrollState())
            .padding(start = 22.dp, end = 22.dp, top = 20.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(15.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Box(Modifier.size(6.dp).background(Mono.Pine, CircleShape))
            Text("交易材料", style = MaterialTheme.typography.labelMedium, color = Mono.Pine)
        }
        Text("从一份材料，\n开始确认。", style = MaterialTheme.typography.headlineLarge, color = Mono.Black)
        Text("支持商品页、聊天截图和报价图片。只处理你主动提交的内容。", style = MaterialTheme.typography.bodyMedium, color = Mono.Muted)

        when (submission?.status) {
            null -> Unit
            UiStatus.LOADING -> SubmissionNotice("正在提交", "正在向 D 传递材料 URI…", Mono.Slate)
            UiStatus.EMPTY -> SubmissionNotice("没有材料", "请先选择图片或粘贴文字。", Mono.Amber)
            UiStatus.ERROR -> SubmissionNotice(
                "暂时无法提交",
                submission.message ?: "材料提交失败，请检查后重试。",
                Mono.Clay,
            )
            UiStatus.READY -> SubmissionNotice(
                "已受理",
                "D 已返回任务号：${submission.value.orEmpty()}",
                Mono.Pine,
            )
        }

        Spacer(Modifier.height(2.dp))

        // 主入口：深松绿渐变卡。
        Box(Modifier.fillMaxWidth().clickable(onClick = onChooseImages)) {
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
                    .padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("拍照 · 相册 · 文件", fontSize = 11.sp, letterSpacing = 2.sp, color = Mono.Mint)
                    Text("↗", color = Mono.White, fontSize = 24.sp)
                }
                Text("选几张交易截图", style = MaterialTheme.typography.titleLarge, color = Mono.White)
                Text("商品介绍、聊天记录、报价单，一次选一张或多张。", style = MaterialTheme.typography.bodyMedium, color = Mono.Mint.copy(alpha = .9f))
            }
        }

        PaperCard(
            modifier = Modifier.fillMaxWidth(),
            onClick = onPaste,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("粘贴文本", fontSize = 11.sp, letterSpacing = 2.sp, color = Mono.Slate)
                Text("＋", color = Mono.Pine, fontSize = 22.sp)
            }
            Text("粘贴聊天 / 商品文本", style = MaterialTheme.typography.titleLarge, color = Mono.Black)
            Text("点击后读取剪贴板，转换为待提交材料。", style = MaterialTheme.typography.bodyMedium, color = Mono.Muted)
        }

        PaperCard(
            modifier = Modifier.fillMaxWidth(),
            containerColor = Mono.Subtle,
        ) {
            Text("从其他 App 分享", style = MaterialTheme.typography.titleMedium, color = Mono.Black)
            Text(
                "在其他应用中选中图片或文字 → 系统分享 → 选择「交易有据」。",
                style = MaterialTheme.typography.bodyMedium,
                color = Mono.Muted,
            )
        }

        Text(
            "当前为接口演示模式，D 尚未提供正式提交实现；不会伪造材料、结论或任务号。",
            style = MaterialTheme.typography.bodySmall,
            color = Mono.Muted.copy(alpha = .8f),
        )
        Spacer(Modifier.height(18.dp))
    }
}

@Composable
private fun SubmissionNotice(title: String, detail: String, tone: Color) {
    PaperCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(8.dp).background(tone, CircleShape))
            Text(title, style = MaterialTheme.typography.titleMedium, color = tone)
        }
        Text(detail, style = MaterialTheme.typography.bodyMedium, color = Mono.Muted)
    }
}
