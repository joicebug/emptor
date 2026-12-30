package com.emptor.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.emptor.app.ui.components.BrandMark
import com.emptor.app.ui.components.LineIcon
import com.emptor.app.ui.components.Mark
import com.emptor.app.ui.components.insetSlot
import com.emptor.app.ui.theme.Mono
import kotlinx.coroutines.launch

private data class GuideStep(
    val mark: Mark,
    val title: String,
    val instruction: String,
    val label: String,
    val example: String,
)

private val guideSteps = listOf(
    GuideStep(Mark.Chat, "先说说你想买什么",
        "在「聊天」里输入用途、预算和必需条件。发送后，点「进入聊天会话」继续。",
        "试着这样说", "想买人体工学椅，预算 1500 元，久坐办公，需要独立腰托。"),
    GuideStep(Mark.Plus, "把报价放进同一会话",
        "点输入框左侧的「＋」，选择截图或粘贴原文。在「待提交记录」确认归属，再勾选材料发送。",
        "添加材料", "商品页截图  ＋  商家回复\n也可以从购物应用分享进来。"),
    GuideStep(Mark.Folder, "对照差异，回看原文",
        "从底部「材料」打开会话。有两个已归类商品后，点「横向对照」，逐项查看价格、运费与退换条件。",
        "比如，运费怎么算？", "甲店  1299 元 · 包邮\n乙店  1259 元 · 运费未写明"),
    GuideStep(Mark.Order, "买完也能核对交付",
        "在「选档与对照」确认规格和应付金额。实际购买后再登记实付，到「我的」查看已购与履约记录。",
        "别把报价当成实付", "登记已购只保存记录，不会发起付款。"),
    GuideStep(Mark.Shield, "自己决定记住什么",
        "在「我的」管理个人记忆和下次提醒。替别人买时，点聊天页顶部的「本人」切换到隔离模式。",
        "随时回来复习", "我的  ›  新手使用指南\n跳过或完成后，不再自动弹出。"),
)

@Composable
internal fun UserGuideDialog(onDone: () -> Unit) {
    val pager = rememberPagerState(pageCount = { guideSteps.size })
    val scope = rememberCoroutineScope()
    val index = pager.currentPage
    val ink = Mono.Black
    val accent = Mono.Pine
    fun move(to: Int) {
        scope.launch { pager.animateScrollToPage(to) }
    }
    Dialog(
        onDismissRequest = { if (index == 0) onDone() else move(index - 1) },
        properties = DialogProperties(dismissOnClickOutside = false, usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.padding(18.dp).widthIn(max = 420.dp).fillMaxWidth(),
            shape = RoundedCornerShape(28.dp),
            color = Mono.SheetBg,
            contentColor = ink,
            tonalElevation = 0.dp,
            shadowElevation = 20.dp,
        ) {
            Column(
                Modifier
                    .background(
                        Brush.verticalGradient(
                            if (Mono.night) listOf(Color(0xFF1A2521), Mono.SheetBg)
                            else listOf(Color(0xFFEBF2EE), Mono.SheetBg),
                        ),
                    )
                    .padding(vertical = 20.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    BrandMark(Modifier.size(38.dp))
                    Text("新手使用指南", Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = ink)
                    TextButton(onClick = onDone) { Text("跳过", color = accent, fontWeight = FontWeight.Medium) }
                }
                Row(
                    Modifier.padding(horizontal = 22.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    guideSteps.indices.forEach { step ->
                        val color by animateColorAsState(
                            if (step <= index) accent else Mono.Border, label = "Guide progress",
                        )
                        Box(Modifier.weight(1f).height(4.dp).background(color, RoundedCornerShape(4.dp)))
                    }
                }
                HorizontalPager(
                    state = pager,
                    modifier = Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(min = 264.dp),
                    verticalAlignment = Alignment.Top,
                ) { page ->
                    val step = guideSteps[page]
                    Column(
                        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text("第 ${page + 1} 步 / 共 ${guideSteps.size} 步", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = accent)
                        Text(step.title, Modifier.semantics { heading() }, fontSize = 22.sp,
                            lineHeight = 30.sp, fontWeight = FontWeight.Bold, color = ink)
                        Text(step.instruction, fontSize = 14.sp, lineHeight = 22.sp, color = Mono.Muted)
                        Column(
                            Modifier.fillMaxWidth().insetSlot(18).padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                LineIcon(step.mark, accent, iconSize = 18.dp)
                                Text(step.label, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = Mono.PineDeep)
                            }
                            Text(step.example, fontSize = 13.sp, lineHeight = 21.sp, color = Mono.BlackSoft)
                        }
                        Spacer(Modifier.height(4.dp))
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 22.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (index > 0) {
                        TextButton(onClick = { move(index - 1) }) { Text("上一步", color = accent) }
                    }
                    Button(
                        onClick = {
                            if (!pager.isScrollInProgress) {
                                if (index == guideSteps.lastIndex) onDone() else move(index + 1)
                            }
                        },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Mono.OnPine),
                    ) {
                        Text(if (index == guideSteps.lastIndex) "完成" else "下一步", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}
