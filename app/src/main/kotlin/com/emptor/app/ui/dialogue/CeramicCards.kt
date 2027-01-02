package com.emptor.app.ui.dialogue

import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.emptor.app.EmptorApplication
import com.emptor.app.entry.CardKind
import com.emptor.app.ui.components.*
import com.emptor.app.ui.theme.Mono
import com.emptor.engine.api.BuyerTarget
import com.emptor.engine.api.ChatCard
import com.emptor.engine.api.EngineResult
import com.emptor.engine.api.FactOrigin
import com.emptor.engine.api.MaterialInfo
import com.emptor.engine.api.MemoryHitInfo
import com.emptor.engine.api.SpecPatchEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** 瓷釉次级纯白胶囊按钮（1:1 参考图一：复制问法 / 暂缓 / 查看依据 / 查看记录 / 撤销授权）。 */
@Composable
internal fun CeramicPillButton(
    label: String,
    modifier: Modifier = Modifier,
    icon: Mark? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Row(
        modifier
            .ceramicPill(50)
            .pressBounce(enabled = enabled, pressedScale = 0.955f, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) LineIcon(icon, if (enabled) Mono.Black else Mono.Hint, iconSize = 14.dp)
        Text(
            label,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = if (enabled) Mono.Black else Mono.Hint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 瓷釉主操作极简炭黑实心胶囊（1:1 参考图一：记录已购 / 保存经验 / 生成卡片）。 */
@Composable
internal fun CeramicCtaButton(
    label: String,
    modifier: Modifier = Modifier,
    icon: Mark? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Row(
        modifier
            .then(if (enabled) Modifier.ceramicCta(50) else Modifier.clip(CircleShape).background(Mono.Subtle))
            .pressBounce(enabled = enabled, pressedScale = 0.955f, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) LineIcon(icon, if (enabled) Mono.OnPine else Mono.Hint, iconSize = 14.dp)
        Text(
            label,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (enabled) Mono.OnPine else Mono.Hint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 1:1 复刻图二右屏底部：自动采集开关 + 待发送 N 张 + 可删截图缩略卡片横排 + 生成卡片主钮。 */
@Composable
internal fun AutoCapturePendingStrip(
    app: EmptorApplication?,
    pageRows: List<MaterialInfo>,
    excluded: List<String>,
    pageIndex: Int,
    pageCount: Int,
    loading: Boolean,
    onPrevPage: () -> Unit,
    onNextPage: () -> Unit,
    onToggleExclude: (String) -> Unit,
    onSend: () -> Unit,
) {
    val selectedCount = pageRows.count { it.materialId !in excluded }
    var autoEnabled by remember(app?.autoCapture?.enabled) { mutableStateOf(app?.autoCapture?.enabled == true) }
    val switchColors = SwitchDefaults.colors(
        checkedThumbColor = Mono.OnPine,
        checkedTrackColor = Mono.Pine,
        uncheckedThumbColor = Mono.SwitchKnob,
        uncheckedTrackColor = Mono.SwitchOff,
        uncheckedBorderColor = Mono.SwitchOff,
    )

    Column(
        Modifier.fillMaxWidth().glass(24).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                Modifier.ceramicPill(50).padding(start = 12.dp, end = 6.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text("自动采集", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = Mono.Black)
                Switch(
                    checked = autoEnabled,
                    enabled = app != null,
                    onCheckedChange = { checked ->
                        autoEnabled = checked
                        app?.setAutoRead(checked)
                    },
                    colors = switchColors,
                )
            }
            Box(Modifier.width(1.dp).height(18.dp).background(Mono.Border))
            Text(
                "待发送 $selectedCount 张",
                Modifier.weight(1f),
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = Mono.Muted,
                style = TextStyle(fontFeatureSettings = "tnum"),
            )
            if (pageCount > 1) {
                TextButton(enabled = pageIndex > 0, onClick = onPrevPage, contentPadding = PaddingValues(horizontal = 6.dp)) {
                    Text("较新", fontSize = 12.sp)
                }
                Text("${pageIndex + 1}/$pageCount", fontSize = 11.sp, color = Mono.Muted)
                TextButton(enabled = pageIndex < pageCount - 1, onClick = onNextPage, contentPadding = PaddingValues(horizontal = 6.dp)) {
                    Text("较早", fontSize = 12.sp)
                }
            }
        }

        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(pageRows, key = { it.materialId }) { row ->
                val isExcluded = row.materialId in excluded
                val label = cleanMaterialLabel(row.title, if (row.hasImage) "截图 #${row.seq}" else "文字 #${row.seq}")
                val badge = classifyMaterial(row.title, row.kind, row.hasImage)
                var thumb by remember(row.materialId) { mutableStateOf<android.graphics.Bitmap?>(null) }
                LaunchedEffect(row.materialId, app) {
                    if (row.hasImage && app != null) {
                        thumb = withContext(Dispatchers.IO) {
                            runCatching {
                                val res = app.engine.getAnchorImage(row.materialId, null)
                                val path = (res as? EngineResult.Ok)?.data?.imagePath ?: return@runCatching null
                                val f = File(path)
                                if (!f.exists()) null else {
                                    val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
                                    BitmapFactory.decodeFile(f.absolutePath, opts)
                                }
                            }.getOrNull()
                        }
                    }
                }
                Box(Modifier.width(92.dp).height(76.dp)) {
                    Column(
                        Modifier
                            .matchParentSize()
                            .padding(top = 5.dp, end = 5.dp)
                            .ceramicSubcard(12)
                            .pressBounce { onToggleExclude(row.materialId) }
                            .padding(if (thumb != null) 0.dp else 8.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        val bmp = thumb
                        if (bmp != null) {
                            Box(Modifier.fillMaxSize()) {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = label,
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Crop,
                                    alpha = if (isExcluded) 0.35f else 1f,
                                )
                                Box(
                                    Modifier
                                        .align(Alignment.BottomStart)
                                        .fillMaxWidth()
                                        .background(Mono.White.copy(alpha = 0.88f))
                                        .padding(horizontal = 6.dp, vertical = 3.dp),
                                ) {
                                    Text(label, fontSize = 10.sp, fontWeight = FontWeight.Medium, color = Mono.Black, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        } else {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                LineIcon(badge.mark, if (isExcluded) Mono.Hint else Mono.Black, iconSize = 12.dp)
                                Text("#${row.seq}", fontSize = 10.sp, color = Mono.Muted, fontWeight = FontWeight.Medium)
                            }
                            Text(
                                label,
                                fontSize = 11.sp,
                                lineHeight = 14.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (isExcluded) Mono.Hint else Mono.Black,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    // 右上角极简圆形 × / + 切换钮（1:1 复刻参考图二缩略图右上角小圆钮）
                    Box(
                        Modifier
                            .align(Alignment.TopEnd)
                            .size(20.dp)
                            .ceramicPill(50)
                            .clickable { onToggleExclude(row.materialId) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            if (isExcluded) "+" else "×",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isExcluded) Mono.Black else Mono.Muted,
                        )
                    }
                }
            }
        }

        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                "所选材料与授权记忆将一次打包核对",
                Modifier.weight(1f),
                fontSize = 11.sp,
                color = Mono.Muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            CeramicCtaButton(
                label = if (loading) "整理中…" else "发送 $selectedCount 份生成卡片",
                enabled = selectedCount > 0 && !loading,
                onClick = onSend,
            )
        }
    }
}

/** 1:1 复刻图一「记忆提醒」高定卡片：铃铛/盾牌图标 + 单句提醒 + 底部三联纯白瓷釉胶囊。 */
@Composable
internal fun CeramicMemoryHitCard(
    hits: List<MemoryHitInfo>,
    onViewHistory: () -> Unit,
    onIgnore: (String) -> Unit,
    onRevoke: (String) -> Unit,
) {
    if (hits.isEmpty()) return
    val primary = hits.first()
    Column(
        Modifier.fillMaxWidth().glass(24).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("记忆提醒", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Mono.Black)
        hits.forEach { hit ->
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                LineIcon(Mark.Shield, Mono.Black, iconSize = 18.dp, modifier = Modifier.padding(top = 2.dp))
                Text(hit.reason, Modifier.weight(1f), fontSize = 14.sp, lineHeight = 21.sp, color = Mono.BlackSoft)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CeramicPillButton("查看记录", Modifier.weight(1f), onClick = onViewHistory)
            CeramicPillButton("本次忽略", Modifier.weight(1f), onClick = { onIgnore(primary.chunkId) })
            CeramicPillButton("撤销授权", Modifier.weight(1f), onClick = { onRevoke(primary.chunkId) })
        }
    }
}

/** 6 大白名单会话组件专属路由器（1:1 复刻参考图一「交易有据 · 会话组件」视觉工艺）。 */
@Composable
internal fun CeramicWhitelistCard(
    card: ChatCard,
    info: Map<String, MaterialInfo>,
    buyerTarget: String,
    specLoading: Boolean,
    specPatches: List<SpecPatchEvent>,
    onOpenCitation: (MaterialInfo, List<Double>?, String?) -> Unit,
    onCopyQuestion: (String) -> Unit,
    onAction: (CardKind) -> Unit,
    liveBudgetMinor: Long? = null,
    sessionTitle: String = "",
) {
    when (card.kind) {
        CardKind.requirement_bar -> RequirementSummaryCard(card, buyerTarget, onAction)
        CardKind.comparison_table -> ProductComparisonCard(card, info, specLoading, specPatches, liveBudgetMinor, onOpenCitation, onAction)
        CardKind.confirmation_card -> ConfirmationActionCard(card, onCopyQuestion, onAction)
        CardKind.checkout_verify -> CheckoutVerifyCard(card, info, onOpenCitation, onAction)
        CardKind.delivery_verify -> DeliveryVerifyCard(card, info, sessionTitle, onOpenCitation, onAction)
        CardKind.memory_hint_banner -> MemoryBannerCard(card, onAction)
    }
}

@Composable
private fun RequirementSummaryCard(
    card: ChatCard,
    buyerTarget: String,
    onAction: (CardKind) -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().glass(24).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("需求摘要", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Mono.Black)
            CeramicPillButton(if (buyerTarget == BuyerTarget.OTHER) "替他人买" else "本人", icon = Mark.User) {
                onAction(CardKind.requirement_bar)
            }
        }
        if (card.facts.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                card.facts.chunked(2).forEach { pair ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        pair.forEach { fact ->
                            Row(
                                Modifier.weight(1f).ceramicSubcard(12).padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(fact.label, fontSize = 12.sp, color = Mono.Muted, maxLines = 1)
                                Text(
                                    fact.quote,
                                    Modifier.weight(1f),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Mono.Black,
                                    style = TextStyle(fontFeatureSettings = "tnum"),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
        CeramicPillButton("编辑条件", Modifier.fillMaxWidth(), icon = Mark.Sliders) { onAction(CardKind.requirement_bar) }
    }
}

@Composable
private fun ProductComparisonCard(
    card: ChatCard,
    info: Map<String, MaterialInfo>,
    specLoading: Boolean,
    specPatches: List<SpecPatchEvent>,
    liveBudgetMinor: Long?,
    onOpenCitation: (MaterialInfo, List<Double>?, String?) -> Unit,
    onAction: (CardKind) -> Unit,
) {
    var unitMode by remember { mutableStateOf(false) }
    val allContext = remember(card.facts) { card.facts.joinToString(" ") { "${it.label} ${it.quote}" } }
    Column(
        Modifier.fillMaxWidth().glass(24).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("商品对比", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Mono.Black)
            // 实付总价 / 折合单价同口径胶囊切换
            Row(
                Modifier.clip(CircleShape).background(Mono.Slot).padding(2.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                listOf(false to "实付总价", true to "折合单价").forEach { (isUnit, label) ->
                    val on = unitMode == isUnit
                    Box(
                        Modifier
                            .clip(CircleShape)
                            .background(if (on) Mono.White else Mono.Slot)
                            .clickable { unitMode = isUnit }
                            .padding(horizontal = 9.dp, vertical = 4.dp),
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
        card.facts.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { fact ->
                    val priceMinor = remember(fact.quote) { parsePriceMinorOrNull(fact.quote) }
                    val overBudget = liveBudgetMinor != null && priceMinor != null && priceMinor > liveBudgetMinor
                    val overYuan = if (overBudget) {
                        java.math.BigDecimal.valueOf(priceMinor!! - liveBudgetMinor!!, 2).stripTrailingZeros().toPlainString()
                    } else null
                    val unitText = remember(priceMinor, fact.label, fact.quote, allContext) {
                        computeUnitPriceLabel(priceMinor, "${fact.label} ${fact.quote} $allContext")
                    }
                    val missingHint = fact.quote.contains("未写") || fact.quote.contains("待确认") || fact.quote.contains("未知")
                    Column(
                        Modifier
                            .weight(1f)
                            .alpha(if (overBudget) 0.58f else 1f)
                            .ceramicSubcard(12)
                            .pressBounce { info[fact.materialId]?.let { onOpenCitation(it, fact.box, fact.quote) } }
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                fact.label,
                                Modifier.weight(1f),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = Mono.Black,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val (tagBg, tagFg, tagTxt) = when {
                                overBudget -> Triple(Mono.ClayTint, Mono.Clay, "! 超¥$overYuan")
                                missingHint -> Triple(Mono.ClayTint, Mono.Clay, "! 待确认")
                                liveBudgetMinor != null && priceMinor != null -> Triple(Mono.StatusOkBg, Mono.StatusOkFg, "✓ 预算内")
                                else -> Triple(Mono.StatusOkBg, Mono.StatusOkFg, "✓ 实采")
                            }
                            Box(
                                Modifier.clip(CircleShape).background(tagBg).padding(horizontal = 7.dp, vertical = 2.dp),
                            ) {
                                Text(tagTxt, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = tagFg, style = TextStyle(fontFeatureSettings = "tnum"))
                            }
                        }
                        Text(
                            if (unitMode && unitText != null) unitText else fact.quote,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (overBudget) Mono.Muted else Mono.Black,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (unitMode && unitText == null && priceMinor != null) {
                            Text("未提供规格量，按实付展示", fontSize = 10.sp, color = Mono.Hint)
                        }
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(fact.origin.tag, fontSize = 11.sp, color = Mono.Muted, maxLines = 1)
                            Box(
                                Modifier
                                    .ceramicPill(50)
                                    .padding(horizontal = 9.dp, vertical = 4.dp),
                            ) {
                                Text("查看原图", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = Mono.Black)
                            }
                        }
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        if (specLoading) {
            Text("漏截的公开客观参数联网补查中…", fontSize = 12.sp, color = Mono.Muted)
        }
        if (specPatches.isNotEmpty()) {
            HorizontalDivider(thickness = 0.6.dp, color = Mono.Border)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("异步补齐的公开客观参数（不覆盖商家承诺）", fontSize = 11.sp, color = Mono.Muted)
                specPatches.forEach { patch ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("${patch.modelName} · ${patch.specName}", Modifier.weight(1f), fontSize = 12.sp, color = Mono.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(patch.value, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Mono.Black)
                        Text(
                            "[${patch.origin.tag}]",
                            fontSize = 10.sp,
                            color = if (patch.origin == FactOrigin.EXTERNAL_VERIFIED) Mono.StatusDot else Mono.Muted,
                        )
                    }
                }
            }
        }
        CeramicPillButton("展开完整对比", Modifier.fillMaxWidth()) { onAction(CardKind.comparison_table) }
    }
}

@Composable
private fun ConfirmationActionCard(
    card: ChatCard,
    onCopyQuestion: (String) -> Unit,
    onAction: (CardKind) -> Unit,
) {
    val question = card.question.ifBlank { card.facts.firstOrNull()?.quote.orEmpty() }
    Column(
        Modifier.fillMaxWidth().glass(24).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("待确认", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Mono.Black)
        if (question.isNotBlank()) {
            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LineIcon(Mark.Chat, Mono.Black, iconSize = 19.dp, modifier = Modifier.padding(top = 2.dp))
                Text(question, Modifier.weight(1f), fontSize = 14.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium, color = Mono.Black)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (question.isNotBlank()) {
                CeramicPillButton("复制问法", Modifier.weight(1f), icon = Mark.Copy) { onCopyQuestion(question) }
            }
            CeramicPillButton("补充材料", Modifier.weight(1f), icon = Mark.Link) { onAction(CardKind.confirmation_card) }
        }
    }
}

@Composable
private fun CheckoutVerifyCard(
    card: ChatCard,
    info: Map<String, MaterialInfo>,
    onOpenCitation: (MaterialInfo, List<Double>?, String?) -> Unit,
    onAction: (CardKind) -> Unit,
) {
    val first = card.facts.getOrNull(0)
    val second = card.facts.getOrNull(1)
    Column(
        Modifier.fillMaxWidth().glass(24).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("结算核对", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Mono.Black)
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (first != null) {
                Column(
                    Modifier.weight(1f).pressBounce { info[first.materialId]?.let { onOpenCitation(it, first.box, first.quote) } },
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(first.label, fontSize = 12.sp, color = Mono.Muted)
                    Text(first.quote, fontSize = 21.sp, fontWeight = FontWeight.Bold, color = Mono.Black, style = TextStyle(fontFeatureSettings = "tnum"), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (second != null) {
                Box(Modifier.width(1.dp).height(28.dp).background(Mono.Border))
                Column(
                    Modifier.weight(1f).pressBounce { info[second.materialId]?.let { onOpenCitation(it, second.box, second.quote) } },
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(second.label, fontSize = 12.sp, color = Mono.Muted)
                    Text(second.quote, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Mono.Black, style = TextStyle(fontFeatureSettings = "tnum"), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CeramicPillButton("暂缓", Modifier.weight(1f)) { onAction(CardKind.confirmation_card) }
            CeramicCtaButton("记录已购", Modifier.weight(1f)) { onAction(CardKind.checkout_verify) }
        }
    }
}

@Composable
private fun DeliveryVerifyCard(
    card: ChatCard,
    info: Map<String, MaterialInfo>,
    sessionTitle: String,
    onOpenCitation: (MaterialInfo, List<Double>?, String?) -> Unit,
    onAction: (CardKind) -> Unit,
) {
    val context = LocalContext.current
    val promised = card.facts.getOrNull(0)
    val actual = card.facts.getOrNull(1)
    Column(
        Modifier.fillMaxWidth().glass(24).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text("交付核验", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Mono.Black)
            Box(Modifier.clip(CircleShape).background(Mono.ClayTint).padding(horizontal = 10.dp, vertical = 4.dp)) {
                Text("核对差异", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Mono.Clay)
            }
        }
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (promised != null) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(promised.label.ifBlank { "下单承诺" }, fontSize = 12.sp, color = Mono.Muted)
                    Text(promised.quote, fontSize = 21.sp, fontWeight = FontWeight.Bold, color = Mono.Black, style = TextStyle(fontFeatureSettings = "tnum"), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (actual != null) {
                Box(Modifier.width(1.dp).height(32.dp).background(Mono.Border))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(actual.label.ifBlank { "实际交付" }, fontSize = 12.sp, color = Mono.Muted)
                    Text(actual.quote, fontSize = 21.sp, fontWeight = FontWeight.Bold, color = Mono.Black, style = TextStyle(fontFeatureSettings = "tnum"), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CeramicPillButton("查看依据", Modifier.weight(1f), icon = Mark.Doc) {
                val target = promised ?: actual
                if (target != null) info[target.materialId]?.let { onOpenCitation(it, target.box, target.quote) }
                else onAction(CardKind.delivery_verify)
            }
            CeramicCtaButton("导出核对单", Modifier.weight(1f), icon = Mark.Out) {
                val res = ProofCardExporter.exportToGallery(
                    context = context,
                    title = sessionTitle.ifBlank { "交易交付核验" },
                    promisedLabel = promised?.label.orEmpty().ifBlank { "下单前承诺" },
                    promisedQuote = promised?.quote.orEmpty().ifBlank { "见本会话已保存材料" },
                    actualLabel = actual?.label.orEmpty().ifBlank { "实际交付结果" },
                    actualQuote = actual?.quote.orEmpty().ifBlank { "存在待核对差异" },
                )
                res.onSuccess { path ->
                    Toast.makeText(context, "已导出脱敏核对单长图：$path", Toast.LENGTH_LONG).show()
                }.onFailure { err ->
                    Toast.makeText(context, "导出失败：${err.message ?: "请检查存储权限"}", Toast.LENGTH_SHORT).show()
                }
            }
        }
        CeramicPillButton("保存经验进个人记忆", Modifier.fillMaxWidth(), icon = Mark.Shield) {
            onAction(CardKind.delivery_verify)
        }
    }
}

@Composable
private fun MemoryBannerCard(
    card: ChatCard,
    onAction: (CardKind) -> Unit,
) {
    val summary = card.question.ifBlank { card.facts.joinToString(" · ") { it.quote }.ifBlank { "已命中端侧个人历史经验提醒" } }
    Column(
        Modifier.fillMaxWidth().glass(24).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("记忆提醒", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Mono.Black)
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LineIcon(Mark.Shield, Mono.Black, iconSize = 18.dp, modifier = Modifier.padding(top = 2.dp))
            Text(summary, Modifier.weight(1f), fontSize = 14.sp, lineHeight = 21.sp, color = Mono.BlackSoft)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CeramicPillButton("查看记录", Modifier.weight(1f)) { onAction(CardKind.memory_hint_banner) }
            CeramicPillButton("管理授权", Modifier.weight(1f)) { onAction(CardKind.memory_hint_banner) }
        }
    }
}
