package com.emptor.app.ui.journey

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.emptor.app.ui.DataState
import com.emptor.app.ui.UiStatus
import com.emptor.app.ui.components.BackRow
import com.emptor.app.ui.components.CalmMeta
import com.emptor.app.ui.components.CalmNote
import com.emptor.app.ui.components.CalmSection
import com.emptor.app.ui.components.EditAction
import com.emptor.app.ui.components.EditCard
import com.emptor.app.ui.components.EditHeadline
import com.emptor.app.ui.components.EditPalette
import com.emptor.engine.api.Anchor
import com.emptor.engine.api.PriceComparison

internal fun isUngroupedJourneyGroup(groupKey: String): Boolean = groupKey == "UNGROUPED"

internal fun canConfirmOfferForGroup(group: JourneyGroup): Boolean =
    !isUngroupedJourneyGroup(group.groupKey) && group.materialCount > 0

/** Home of the purchase journey inside one trade: intent → tier → decision → checkout → history. */
@Composable
internal fun JourneyHomeScreen(
    sessionId: String,
    sessionTitle: String,
    model: JourneyViewModel,
    onBack: () -> Unit,
    onOpenIntent: () -> Unit,
    onOpenOffer: (String, String) -> Unit,
    onOpenDecision: (String, String?) -> Unit,
    onOpenCheckout: (String?) -> Unit,
    onOpenPurchase: (String) -> Unit,
    onAnchor: (Anchor) -> Unit,
    onOpenGroupEditor: () -> Unit,
    historical: Boolean = false,
) {
    val state by model.decision.collectAsState()
    val purchaseState by model.purchases.collectAsState()
    val intent = model.knownIntent(sessionId)

    LaunchedEffect(sessionId) {
        model.loadDecision(sessionId)
        model.loadPurchases(sessionId)
    }

    val sessionPurchases = purchaseState.purchases.value.orEmpty()
        .filter { it.sessionId == sessionId }

    LazyColumn(
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(Modifier.fillMaxWidth()) {
                BackRow("交易详情", onBack)
                TextButton(
                    onClick = { model.refreshDecision(); model.loadPurchases(sessionId) },
                    enabled = !state.loading,
                ) { Text("刷新") }
            }
            EditHeadline("选档与对照")
            CalmMeta("交易：${state.sessionTitle.takeIf { it.isNotBlank() } ?: sessionTitle}")
            CalmNote(
                "先说本次要什么，再确认选哪一档",
                "需求、档位、已购和提醒分别保存；确认档位不会付款，登记已购也不会改动原报价。",
            )
        }

        state.loadWarning?.let { warning ->
            item {
                JourneyErrorCard(warning, onRetry = {
                    model.refreshDecision()
                    model.loadPurchases(sessionId)
                })
            }
        }

        state.error?.let { error ->
            item {
                JourneyErrorCard(error, onRetry = {
                    model.refreshDecision()
                    model.loadPurchases(sessionId)
                })
            }
        }

        item {
            EditCard {
                CalmSection("① 本次需求", if (intent == null) "未填" else "已填")
                if (intent == null) {
                    CalmMeta("还没写用途、预算和必需条件。")
                } else {
                    intentSummary(intent).take(3).forEach { (label, value) ->
                        CalmMeta("$label：$value")
                    }
                    if (intent.requiredConditions.size > 2) {
                        CalmMeta("必需条件共 ${intent.requiredConditions.size} 条，进入需求页看全部。")
                    }
                    CalmMeta(
                        if (intent.usePersonalHistory) "本次参考个人历史已开。"
                        else "本次已关闭个人历史，不带入长期提醒。",
                    )
                }
                EditAction(
                    if (intent == null) "填写本次需求" else "修改本次需求",
                    onClick = onOpenIntent,
                    modifier = Modifier.fillMaxWidth(),
                    secondary = intent != null,
                )
            }
        }

        item {
            EditCard {
                CalmSection("② 商品组与档位", "${state.offers.size} 档已确认")
                when {
                    state.loading && !state.offersLoaded -> JourneyLoading("正在读取商品组与档位…")
                    else -> {
                        if (state.groups.isEmpty()) {
                            if (state.loadWarning == null && state.error == null) {
                                CalmMeta("这个交易还没有商品组。请先在材料核对里把材料归到商品。")
                            }
                        } else {
                            if (state.offers.isEmpty() && state.error == null) {
                                CalmMeta("还没有确认任何档位。点下面商品组的「确认档位」开始，先确认档位才能看对照。")
                            }
                            state.groups.forEach { group ->
                                val offer = state.offers.firstOrNull { it.groupKey == group.groupKey }
                                val ungrouped = isUngroupedJourneyGroup(group.groupKey)
                                val emptyGroup = !ungrouped && group.materialCount <= 0
                                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(group.title, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                                        CalmMeta(
                                            when {
                                                ungrouped -> "${group.materialCount} 份未归类材料 · 请先归入商品组或拆组，再确认档位"
                                                emptyGroup -> "0 份材料 · 空组：旧组保留，不能报价或下单"
                                                offer != null -> "${group.materialCount} 份材料 · 商家 " +
                                                    (offer.merchant?.takeIf { it.isNotBlank() } ?: "未填写") +
                                                    " · 已确认 ${offerDisplayTitle(offer)}"
                                                else -> "${group.materialCount} 份材料 · 尚未确认档位"
                                            },
                                        )
                                    }
                                    if (canConfirmOfferForGroup(group)) {
                                        EditAction(
                                            if (offer == null) "确认档位" else "改档位",
                                            onClick = { onOpenOffer(group.groupKey, group.title) },
                                            secondary = offer != null,
                                        )
                                    }
                                }
                            }
                        }
                        if (historical) {
                            CalmMeta("历史交易 · 只读，不能拆组或修改商品归属。")
                        } else {
                            EditAction(
                                "拆组 / 撤销",
                                onClick = onOpenGroupEditor,
                                secondary = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        }

        item {
            EditCard {
                CalmSection("③ 对照与提醒", if (state.selectedOfferId == null) "未选档位" else "已选")
                CalmMeta("选一个已确认档位，看本次条件冲突、已授权偏好、关键差异和缺项。")
                if (state.offers.isEmpty()) {
                    CalmMeta("确认至少一个档位后，这里会列出该档位的对照。")
                } else {
                    ChoiceChips(
                        options = state.offers.map { it.offerId to offerDisplayTitle(it) },
                        selected = state.selectedOfferId.orEmpty(),
                        onSelect = model::selectDecisionOffer,
                        enabled = !state.loading,
                    )
                    state.decision?.let { decision ->
                        // P1-03：待办与资料缺失分开计数；0 件待办不等于信息完整。
                        val split = splitDecisionReminders(decision.items.map { it.kind })
                        CalmMeta(
                            "本次待办 ${split.todos} 件" +
                                if (decision.hasMore) "（完整对照里可展开）" else "",
                        )
                        CalmMeta(
                            when {
                                split.materialIssues > 0 ->
                                    "另有 ${split.materialIssues} 项材料未写明或读不清；待办为 0 也不代表资料完整，缺失项在完整对照里可查。"
                                split.todos == 0 ->
                                    "没有待办；资料覆盖情况仍可在完整对照与横向对照里核对，不代表条件都已满足。"
                                else -> "没有发现材料缺失；仍以原文为准。"
                            },
                        )
                    }
                    EditAction(
                        "查看完整对照",
                        onClick = { onOpenDecision(state.groupKey.orEmpty(), state.selectedOfferId) },
                        enabled = state.selectedOfferId != null,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        item {
            EditCard {
                CalmSection("④ 确认已购", "需用户明说已付款")
                CalmMeta("只有用户明确说已付款才登记订单；登记后用于履约核对与同口径历史对照。")
                if (state.offers.isEmpty()) {
                    CalmMeta("先确认档位，再在这里登记实际付款。")
                } else {
                    EditAction(
                        "登记已购订单",
                        onClick = { onOpenCheckout(state.selectedOfferId) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        item {
            EditCard {
                CalmSection("⑤ 本交易已购", "共 ${sessionPurchases.size} 笔")
                when {
                    purchaseState.loading -> JourneyLoading("正在读取已购…")
                    purchaseState.error != null -> purchaseState.error?.let {
                        JourneyErrorCard(it, onRetry = { model.loadPurchases(sessionId) })
                    }
                    sessionPurchases.isEmpty() -> CalmMeta("这个交易还没有登记已购。")
                    else -> sessionPurchases.forEach { purchase ->
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                purchaseDisplayTitle(purchase),
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Medium,
                            )
                            CalmMeta(purchaseSnapshotSummary(purchase))
                            CalmMeta("实付 ${formatMoney(purchase.paidMinor, purchase.currency)} · 购买时间 ${journeyTime(purchase.purchasedAt)}")
                            EditAction(
                                "履约与提醒",
                                onClick = { onOpenPurchase(purchase.purchaseId) },
                                modifier = Modifier.fillMaxWidth(),
                                secondary = true,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 同口径单位价对照：可比时只读引擎算好的单位价与差额，不可比时只列原因，不显示零差价。 */
@Composable
internal fun PriceComparisonCard(state: DataState<PriceComparison>) {
    when (state.status) {
        UiStatus.LOADING -> JourneyLoading("正在做同口径对照…")
        UiStatus.ERROR -> CalmNote("对照暂不可用", state.message ?: "请稍后重试。")
        UiStatus.EMPTY -> CalmNote("还没有可比较的历史实付", "确认档位后，若有同口径已购会自动对照；也可手动选择订单。")
        UiStatus.READY -> {
            val data = state.value ?: return
            if (!data.comparable) {
                CalmNote("不能算单位价差", "下面只列引擎给出的原因，不显示零差价。")
                data.reasons.forEach { CalmMeta("· $it") }
            } else {
                CalmNote("同口径单位价对照", data.unitLabel?.let { "单位：$it" } ?: "单位由引擎给出。")
                ComparisonReadout("本次单位价", data.currentUnitPrice)
                ComparisonReadout("上次单位价", data.previousUnitPrice)
                ComparisonReadout("单位价差", data.deltaUnitPrice)
                ComparisonReadout("总价差", data.totalDeltaMinor?.let { formatMoney(it, data.currency) })
                data.deltaPercent?.let { CalmMeta("涨跌 $it") }
                data.formula?.let { CalmMeta(it) }
                CalmMeta("依据见档位与订单原文；此处不替代支付。")
            }
        }
    }
}

/** 一行对照读数：引擎没给值就写“未给出”，不自己算、不写 0。 */
@Composable
private fun ComparisonReadout(label: String, value: String?) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        CalmMeta(label)
        Text(
            value ?: "未给出",
            fontSize = 13.sp,
            lineHeight = 19.sp,
            fontWeight = if (value == null) FontWeight.Normal else FontWeight.SemiBold,
            color = if (value == null) EditPalette.Subtext else EditPalette.Ink,
        )
    }
}
