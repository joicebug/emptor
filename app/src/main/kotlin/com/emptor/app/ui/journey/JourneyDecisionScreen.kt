package com.emptor.app.ui.journey

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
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
                val items = state.decision?.items.orEmpty()
                item {
                    EditCard {
                        CalmSection("本次提醒", "${items.size} 条")
                        if (items.isEmpty()) {
                            CalmMeta("引擎没有给出需要处理的条目；这不代表条件都已满足，仍以原文为准。")
                        } else {
                            items.sortedBy { it.priority }.forEach { item ->
                                DecisionItemCard(item, onAnchor = onAnchor)
                            }
                            if (state.decision?.hasMore == true) {
                                CalmMeta("条目较多，这里只显示引擎返回的前几条；完整清单以引擎返回为准。")
                            }
                        }
                    }
                }

                val historyEnabled = state.decision?.intent?.usePersonalHistory != false
                val activePreferences = state.preferences.filter { it.active && it.authorized }
                if (historyEnabled && activePreferences.isNotEmpty()) {
                    item {
                        EditCard {
                            CalmSection("已生效的下次提醒", "${activePreferences.size} 条")
                            activePreferences.forEach { preference ->
                                CalmMeta(
                                    "· ${preference.reminder}（${preferenceScopeLabel(preference.scope)}）",
                                )
                            }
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

/** 一条对照提醒：类型徽章 + 标题 + 说明 + 建议 + 原文依据。 */
@Composable
private fun DecisionItemCard(item: DecisionItem, onAnchor: (Anchor) -> Unit) {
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
        AnchorLinks(item.anchors, onAnchor = onAnchor)
    }
}
