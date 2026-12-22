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
import com.emptor.app.ui.components.EditChip
import com.emptor.app.ui.components.EditHeadline
import com.emptor.app.ui.components.EditPalette
import com.emptor.engine.api.Anchor
import com.emptor.engine.api.Offer
import com.emptor.engine.api.PriceComparison
import com.emptor.engine.api.Purchase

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
) {
    val state by model.decision.collectAsState()
    val offersState by model.decisionOffers.collectAsState()
    val intent = model.knownIntent(sessionId)

    LaunchedEffect(sessionId) {
        model.loadDecision(sessionId)
        model.loadPurchases(sessionId)
    }

    val sessionPurchases = (model.purchases.collectAsState().value.purchases.value.orEmpty())
        .filter { it.sessionId == sessionId }
    val purchaseListState = model.purchases.collectAsState().value

    LazyColumn(
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(Modifier.fillMaxWidth()) {
                BackRow("交易详情", onBack)
                TextButton(onClick = { model.refreshDecision() }, enabled = !state.loading) { Text("刷新") }
            }
            EditHeadline("选档与对照")
            CalmMeta("交易：${state.sessionTitle.takeIf { it.isNotBlank() } ?: sessionTitle}")
            CalmNote(
                "先说本次要什么，再确认选哪一档",
                "需求、档位、已购和提醒分别保存；确认档位不会付款，登记已购也不会改动原报价。",
            )
        }

        item {
            EditCard {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("① 本次需求", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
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
                    }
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
                Text("② 商品组与档位", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                when {
                    state.loading && !state.offersLoaded -> JourneyLoading("正在读取商品组与档位…")
                    state.error != null && !state.offersLoaded ->
                        JourneyErrorCard(state.error!!, onRetry = { model.loadDecision(sessionId) })
                    offersState.status == UiStatus.READY && offersState.value.orEmpty().isEmpty() ->
                        CalmMeta("还没有确认任何档位。到商品目录把材料归好组后，回来确认所选档位。")
                    else -> {
                        if (state.groups.isEmpty()) {
                            CalmMeta("这个交易还没有商品组。请先在材料核对里把材料归到商品。")
                        } else {
                            state.groups.forEach { group ->
                                val offer = state.offers.firstOrNull { it.groupKey == group.groupKey }
                                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(group.title, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                                        CalmMeta(
                                            "${group.materialCount} 份材料" +
                                                (if (offer != null) " · 已确认 ${offerDisplayTitle(offer)}"
                                                 else " · 尚未确认档位"),
                                        )
                                    }
                                    EditAction(
                                        if (offer == null) "确认档位" else "改档位",
                                        onClick = { onOpenOffer(group.groupKey, group.title) },
                                        secondary = offer != null,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            EditCard {
                Text("③ 对照与提醒", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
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
                Text("④ 确认已购", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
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
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("⑤ 本交易已购", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    TextButton(onClick = { model.loadPurchases(sessionId) }) { Text("刷新") }
                }
                when {
                    purchaseListState.loading -> JourneyLoading("正在读取已购…")
                    purchaseListState.error != null -> JourneyErrorCard(
                        purchaseListState.error!!, onRetry = { model.loadPurchases(sessionId) },
                    )
                    sessionPurchases.isEmpty() -> CalmMeta("这个交易还没有登记已购。")
                    else -> sessionPurchases.forEach { purchase ->
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                purchaseDisplayTitle(purchase),
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Medium,
                            )
                            CalmMeta(purchaseSnapshotSummary(purchase))
                            CalmMeta("购买时间 ${journeyTime(purchase.purchasedAt)}")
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

@Composable
internal fun OfferPickerSection(
    offers: List<Offer>,
    selectedOfferId: String?,
    purchases: List<Purchase>,
    comparison: DataState<PriceComparison>,
    onSelectOffer: (String) -> Unit,
    onSelectPurchase: (String?) -> Unit,
    onCheckout: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        CalmSection("对照哪个档位", "点一下切换")
        offers.forEach { offer ->
            val active = offer.offerId == selectedOfferId
            EditCard(
                background = if (active) EditPalette.Mint else EditPalette.Cream,
                onClick = { onSelectOffer(offer.offerId) },
            ) {
                Text(offerDisplayTitle(offer), fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
                CalmMeta(
                    listOfNotNull(
                        "v${offer.version}",
                        offer.payableMinor?.let { formatMoney(it, offer.currency) },
                        offer.merchant,
                        offer.validity,
                    ).joinToString(" · "),
                )
            }
        }
        CalmSection("对照哪笔历史实付", "可关闭")
        TextButton(onClick = { onSelectPurchase(null) }) {
            Text(if (selectedOfferId == null) "自动挑同口径" else "不用历史订单对照")
        }
        purchases.forEach { purchase ->
            val active = purchase.purchaseId == selectedOfferId
            EditCard(
                background = if (active) EditPalette.Mint else EditPalette.Cream,
                onClick = { onSelectPurchase(purchase.purchaseId) },
            ) {
                Text(purchaseDisplayTitle(purchase))
                CalmMeta(purchaseSnapshotSummary(purchase))
                CalmMeta("来源订单 ${purchase.sourceOrderNo ?: "未填"} · ${journeyTime(purchase.purchasedAt)}")
            }
        }
        PriceComparisonCard(comparison)
        EditAction(
            "去登记这笔已购",
            onClick = { selectedOfferId?.let(onCheckout) },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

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
                CalmNote(
                    "同口径单位价对照",
                    buildString {
                        append("本次 ")
                        append(data.currentUnitPrice ?: "?")
                        append(" / 上次 ")
                        append(data.previousUnitPrice ?: "?")
                        append(" · ")
                        append(data.unitLabel.orEmpty())
                        data.deltaPercent?.let { append(" · 涨跌 $it") }
                    },
                ) {
                    data.formula?.let { CalmMeta(it) }
                    if (data.previousAnchors.isNotEmpty() || data.currentAnchors.isNotEmpty()) {
                        CalmMeta("依据见档位与订单原文；此处不替代支付。")
                    }
                }
            }
        }
    }
}
