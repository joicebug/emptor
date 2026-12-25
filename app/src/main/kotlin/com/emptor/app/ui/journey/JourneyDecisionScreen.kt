package com.emptor.app.ui.journey

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.emptor.app.ui.UiStatus
import com.emptor.app.ui.components.BackRow
import com.emptor.app.ui.components.CalmMeta
import com.emptor.app.ui.components.CalmNote
import com.emptor.app.ui.components.CalmSection
import com.emptor.app.ui.components.EditAction
import com.emptor.app.ui.components.EditCard
import com.emptor.app.ui.components.EditPalette
import com.emptor.engine.api.Anchor
import com.emptor.engine.api.DecisionItem
import com.emptor.engine.api.PassEstimate

/**
 * 完整对照页：本次条件冲突、已授权偏好、关键差异与缺项逐条展开，
 * 每条都带原文依据入口；下面选一笔历史实付做同口径单位价对照。
 * 结论与金额全部来自引擎，这里只组织呈现。
 */
@Composable
internal fun JourneyDecisionScreen(
    sessionId: String,
    groupKey: String? = null,
    offerId: String? = null,
    model: JourneyViewModel,
    onBack: () -> Unit,
    onCheckout: (String?) -> Unit,
    onOpenPurchase: (String) -> Unit,
    onAnchor: (Anchor) -> Unit,
) {
    val state by model.decision.collectAsState()
    val context = LocalContext.current
    val copySuggestion: (String) -> Unit = { suggestion ->
        context.getSystemService(ClipboardManager::class.java)
            ?.setPrimaryClip(ClipData.newPlainText("交易确认问法", suggestion))
        Toast.makeText(context, "已复制 · 可以发给卖家", Toast.LENGTH_SHORT).show()
    }

    LaunchedEffect(sessionId, groupKey, offerId) {
        model.loadDecision(sessionId, groupKey, offerId)
    }

    LazyColumn(
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            BackRow(" · 完整对照", onBack)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("选档与对照", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = EditPalette.Ink)
                CalmMeta(
                    state.sessionTitle.takeIf { it.isNotBlank() }
                        ?: "交易 ${if (sessionId.isBlank()) "未记录" else sessionId}",
                )
            }
        }

        state.loadWarning?.let { warning ->
            item { JourneyErrorCard(warning, onRetry = { model.refreshDecision() }) }
        }

        item {
            EditCard {
                CalmSection("对照哪个档位", "${state.offers.size} 档可选")
                if (state.offers.isEmpty()) {
                    CalmMeta("还没有确认任何档位，先回上一页确认所选档位与应付金额。")
                } else {
                    ChoiceChips(
                        options = state.offers.map { it.offerId to offerDisplayTitle(it) },
                        selected = state.selectedOfferId.orEmpty(),
                        onSelect = model::selectDecisionOffer,
                        enabled = !state.loading,
                    )
                    state.selectedOfferId?.let { selectedId ->
                        state.offers.firstOrNull { it.offerId == selectedId }?.let { offer ->
                            CalmMeta(
                                listOfNotNull(
                                    "v${offer.version}",
                                    offer.payableMinor?.let { formatMoney(it, offer.currency) },
                                    offer.merchant,
                                    offer.validity?.takeIf { it.isNotBlank() },
                                ).joinToString(" · "),
                            )
                            // P1-05：只展示已确认的这一口应付；其他价格类型要看原文条件，不默认享受。
                            CalmMeta(
                                "这里只展示本档已确认的应付；页面若同时有原价、补贴价、以旧换新价，"
                                    + "以原文写明的价格类型与适用条件为准，不默认享受补贴、不取最低数字。",
                            )
                            // P1-06：档位名是确认时的选档原文；颜色/规格对不上时要人工核对，不能把候选当已选。
                            CalmMeta("所选档位：${offer.selectedSpec}；颜色与规格请对照原文自行确认，未选中的候选不算已选。")
                            if (offer.sources.isNotEmpty()) {
                                AnchorLinks(offer.sources, onAnchor = onAnchor, label = "档位原文依据（价格与条件以此为准）")
                            }
                            offer.passPlan?.let { plan ->
                                CalmMeta(
                                    "次卡输入：剩余 ${plan.remainingUses ?: "未填"} 次 · 剩余周数 ${plan.remainingWeeks ?: "未填"}"
                                        + " · 计划每周 ${plan.plannedPerWeek ?: "未填"} 次",
                                )
                            }
                            offer.recharge?.let { recharge ->
                                CalmMeta(
                                    "充值口径：基础到账 ${recharge.baseCredit ?: "未填"}"
                                        + " · 首充赠送 ${recharge.firstTopUpBonus ?: "无"}"
                                        + (recharge.bonusCondition?.let { "（条件：$it，待核）" } ?: "（条件未写明，待核）"),
                                )
                            }
                        }
                    }
                }
            }
        }

        when {
            state.loading && state.decision == null -> item { JourneyLoading("正在读取对照…") }
            state.error != null && state.decision == null -> item {
                state.error?.let { JourneyErrorCard(it, onRetry = { model.refreshDecision() }) }
            }
            state.selectedOfferId == null -> item {
                CalmNote("还没有选中档位", "选中一个档位后，这里会列出本次条件冲突、已授权偏好、关键差异和缺项。")
            }
            else -> {
                val visibleItems = state.decision?.items.orEmpty()
                    .filter { it.preferenceId == null || it.preferenceId !in state.ignoredPreferenceIds }
                    .sortedBy { it.priority }
                val collapsed = !state.expanded && visibleItems.size > DecisionPreviewLimit
                val shownItems = if (collapsed) visibleItems.take(DecisionPreviewLimit) else visibleItems
                item {
                    EditCard {
                        CalmSection("本次提醒", "${visibleItems.size} 条")
                        if (visibleItems.isEmpty()) {
                            CalmMeta("引擎没有给出需要处理的条目；这不代表条件都已满足，仍以原文为准。")
                        } else {
                            shownItems.forEach { item ->
                                DecisionItemCard(
                                    item,
                                    onAnchor = onAnchor,
                                    onCopy = copySuggestion,
                                    onOpenPurchase = onOpenPurchase,
                                    onIgnorePreference = { model.ignorePreferenceForSession(it) },
                                )
                            }
                            if (collapsed) {
                                EditAction(
                                    "展开全部 ${visibleItems.size} 条",
                                    onClick = model::toggleDecisionExpanded,
                                    modifier = Modifier.fillMaxWidth(),
                                    secondary = true,
                                )
                            } else if (state.expanded && visibleItems.size > DecisionPreviewLimit) {
                                EditAction(
                                    "收起，只看前 ${DecisionPreviewLimit} 条",
                                    onClick = model::toggleDecisionExpanded,
                                    modifier = Modifier.fillMaxWidth(),
                                    secondary = true,
                                )
                            }
                        }
                    }
                }
                state.decision?.passEstimate?.let { estimate ->
                    item { PassEstimateCard(estimate) }
                }

                val historyEnabled = state.decision?.intent?.usePersonalHistory != false
                val activePreferences = state.preferences
                    .filter { it.active && it.authorized }
                    .filter { it.preferenceId !in state.ignoredPreferenceIds }
                if (historyEnabled && activePreferences.isNotEmpty()) {
                    item {
                        EditCard {
                            CalmSection("已生效的下次提醒", "${activePreferences.size} 条")
                            activePreferences.forEach { preference ->
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    CalmMeta(
                                        "· ${preference.reminder}（${preferenceScopeLabel(preference.scope)}）",
                                    )
                                    EditAction(
                                        "仅本次忽略",
                                        onClick = { model.ignorePreferenceForSession(preference.preferenceId) },
                                        secondary = true,
                                    )
                                }
                            }
                            CalmMeta("「仅本次忽略」只在当前对照视图隐藏，不改引擎存储，也不影响「我的 → 下次提醒」。")
                        }
                    }
                }

                if (historyEnabled) {
                    item {
                        EditCard {
                            CalmSection("对照哪笔历史实付", if (state.selectedPurchaseId == null) "自动挑同口径" else "已指定")
                            CalmMeta("单位价只有同口径才可比；口径不同时引擎会给出原因，不显示零差价。")
                            if (state.purchases.isEmpty()) {
                                CalmMeta("还没有可选的已购订单。登记过已购后会自动尝试同口径匹配。")
                            } else {
                                ChoiceChips(
                                    options = state.purchases.map { it.purchaseId to purchaseDisplayTitle(it) },
                                    selected = state.selectedPurchaseId.orEmpty(),
                                    onSelect = model::selectDecisionPurchase,
                                    enabled = !state.loading,
                                )
                                if (state.selectedPurchaseId != null) {
                                    EditAction(
                                        "改为不指定，由引擎判断同口径",
                                        onClick = { model.selectDecisionPurchase(null) },
                                        modifier = Modifier.fillMaxWidth(),
                                        secondary = true,
                                    )
                                }
                            }
                            state.purchases.firstOrNull { it.purchaseId == state.selectedPurchaseId }?.let { purchase ->
                                EditAction(
                                    "查看这笔履约与提醒",
                                    onClick = { onOpenPurchase(purchase.purchaseId) },
                                    modifier = Modifier.fillMaxWidth(),
                                    secondary = true,
                                )
                            }
                        }
                    }

                    item { PriceComparisonCard(state.comparison) }
                } else {
                    item {
                        CalmNote(
                            "本次已关闭个人历史",
                            "不展示跨交易的历史订单、长期提醒和历史比价；可在「本次需求」里重新开启。",
                        )
                    }
                }

                item {
                    EditAction(
                        if (state.selectedOfferId == null) "先选档位再登记已购" else "去登记这笔已购",
                        onClick = { onCheckout(state.selectedOfferId) },
                        enabled = state.selectedOfferId != null,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

/** 一条对照提醒：类型徽章 + 标题 + 说明 + 建议 + 原文依据 + 按类型给的可执行动作。 */
@Composable
private fun DecisionItemCard(
    item: DecisionItem,
    onAnchor: (Anchor) -> Unit,
    onCopy: (String) -> Unit,
    onOpenPurchase: (String) -> Unit,
    onIgnorePreference: (String) -> Unit,
) {
    Column(
        Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        CalmMeta(decisionKindLabel(item.kind))
        Text(
            item.title,
            fontSize = 16.sp,
            lineHeight = 22.sp,
            fontWeight = FontWeight.Medium,
            color = EditPalette.Ink,
        )
        if (item.detail.isNotBlank()) CalmMeta(item.detail)
        item.suggestion?.takeIf { it.isNotBlank() }?.let { CalmMeta("建议：$it") }
        decisionItemActionHint(item.kind).takeIf { it.isNotEmpty() }?.let { CalmMeta(it) }
        AnchorLinks(item.anchors, onAnchor = onAnchor)
        // M1：重复已购 / 有效权益提示可跳旧单核对；系统不自动合并。
        item.relatedPurchaseId?.let { purchaseId ->
            EditAction(
                "查看对应旧单",
                onClick = { onOpenPurchase(purchaseId) },
                modifier = Modifier.fillMaxWidth(),
                secondary = true,
            )
        }
        // A1：每条提醒一键复制问法；没给建议问法时退而复制标题，不自己编问法。
        EditAction(
            "复制问法",
            onClick = { onCopy(item.suggestion?.takeIf { it.isNotBlank() } ?: item.title) },
            secondary = true,
        )
        item.preferenceId?.let { preferenceId ->
            EditAction(
                "仅本次忽略",
                onClick = { onIgnorePreference(preferenceId) },
                secondary = true,
            )
        }
    }
}

/** A1 默认展示条数：与引擎 hasMore 的前 3 条口径一致。 */
internal const val DecisionPreviewLimit = 3

/** T4 次卡周频次只读估算：可算时展示引擎算好的数字与公式，不可算只列原因，不自算。 */
@Composable
private fun PassEstimateCard(estimate: PassEstimate) {
    EditCard {
        CalmSection("次卡周频次估算", if (estimate.computable) "只读，引擎计算" else "暂不可算")
        if (estimate.computable) {
            estimate.weeklyRequired?.let { CalmMeta("平均每周需用 $it 次（剩余 ${estimate.remainingUses ?: "?"} 次 ÷ ${estimate.remainingWeeks ?: "?"} 周）") }
            estimate.plannedUses?.let { CalmMeta("按计划每周 ${estimate.plannedPerWeek ?: "?"} 次，周期内会用 $it 次") }
            estimate.plannedRemaining?.let { remaining ->
                CalmMeta(
                    "按计划约余 $remaining 次" + if (remaining.startsWith("-")) "；按计划不够用，续费前先核对" else "",
                )
            }
            estimate.formula?.let { CalmMeta(it) }
        } else {
            estimate.reasons.forEach { CalmMeta("· $it") }
            CalmMeta("缺起算日或到期日一律拒算；补齐输入后重新确认档位即可，这里不自己估算。")
        }
    }
}
