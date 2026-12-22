package com.emptor.app.ui.journey

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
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
import com.emptor.app.ui.components.CalmRow
import com.emptor.app.ui.components.CalmSection
import com.emptor.app.ui.components.EditAction
import com.emptor.app.ui.components.EditCard
import com.emptor.app.ui.components.EditPalette
import com.emptor.engine.api.Preference
import com.emptor.engine.api.PreferenceDraft
import com.emptor.engine.api.Purchase

/** ④ 确认已购：把「选定的档位 + 实付事实」登记为一次购买，金额由 D 的快照决定。 */
@Composable
internal fun JourneyCheckoutScreen(
    sessionId: String,
    state: CheckoutUiState,
    model: JourneyViewModel,
    initialOfferId: String?,
    sessionTitle: String?,
    onBack: () -> Unit,
    onSaved: (String) -> Unit,
    onOfferEditor: () -> Unit,
) {
    LaunchedEffect(sessionId, initialOfferId) { model.loadCheckout(sessionId, initialOfferId) }

    val offer = state.offer
    var paidText by rememberSaveable(state.sessionId, state.requestedOfferId) { mutableStateOf("") }
    var paidTouched by remember(state.sessionId, state.requestedOfferId) { mutableStateOf(false) }
    var note by rememberSaveable(state.sessionId, state.requestedOfferId) { mutableStateOf("") }

    LaunchedEffect(offer?.payableMinor) {
        if (offer != null && !paidTouched && paidText.isBlank()) paidText = formatMoneyInput(offer.payableMinor)
    }

    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BackRow(sessionTitle?.let { " · $it" } ?: "", onBack)
        EditCard {
            CalmSection("④ 确认已购", "只登记，不改价")
            if (state.loading) {
                JourneyLoading("正在读取所选档位…")
            } else if (offer == null) {
                CalmNote(
                    "还不能登记已购",
                    state.error ?: "请先在选档页确认所选档位与应付金额。",
                ) {
                    TextButton(onClick = onOfferEditor) { Text("回选档页") }
                }
            } else {
                CalmNote(
                    offerDisplayTitle(offer),
                    "报价快照来自选档页；这里不重新计算任何金额。",
                ) {
                    CalmMeta("商家 " + (offer.merchant?.takeIf { it.isNotBlank() } ?: "未填写"))
                    CalmMeta("应付 " + formatMoney(offer.payableMinor, offer.currency))
                    offer.validity?.takeIf { it.isNotBlank() }?.let { CalmMeta("期限原文：$it") }
                }
                OutlinedTextField(
                    value = paidText,
                    onValueChange = { paidText = it; paidTouched = true },
                    label = { Text("实付金额（元）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("备注（可选）") },
                    modifier = Modifier.fillMaxWidth(),
                )
                val paidMinor = parseMoneyToMinor(paidText)
                if (paidTouched && paidText.isNotBlank() && paidMinor == null) {
                    CalmMeta("金额格式不对：请输入大于等于 0、最多两位小数的数字。")
                }
                EditAction(
                    if (state.saving) "登记中…" else "确认已购",
                    onClick = {
                        val amount = paidMinor ?: offer.payableMinor
                        if (amount == null) return@EditAction
                        model.savePurchase(
                            sessionId,
                            PurchaseInput(
                                offerId = offer.offerId,
                                offerVersion = offer.version,
                                paidMinor = amount,
                                quantityValue = offer.quantityValue,
                                quantityUnit = offer.quantityUnit,
                                quantityCount = offer.quantityCount,
                                comparisonKey = offer.comparisonKey,
                                currency = offer.currency,
                                feeScope = null,
                                note = note.trim().takeIf { it.isNotEmpty() },
                                evidence = offer.sources,
                            ),
                        )
                    },
                    enabled = !state.saving && (!paidTouched || paidMinor != null),
                    modifier = Modifier.fillMaxWidth(),
                )
                state.saveError?.let { CalmMeta(it) }
            }
        }
        state.saved?.let { purchase ->
            CalmNote("已登记这笔购买", purchaseSnapshotSummary(purchase)) {
                EditAction("查看履约与提醒", onClick = { onSaved(purchase.purchaseId) }, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

/** 购买详情：履约追加 + 授权保存偏好；删除入口放在这里，避免误触。 */
@Composable
internal fun JourneyPurchaseDetailScreen(
    purchaseId: String,
    state: PurchaseDetailUiState,
    model: JourneyViewModel,
    onBack: () -> Unit,
    onPreferences: () -> Unit,
    onDeleted: () -> Unit,
    onAnchor: (com.emptor.engine.api.Anchor) -> Unit,
) {
    LaunchedEffect(purchaseId) { model.loadPurchaseDetail(purchaseId) }
    val purchase = state.purchase.value
    var commitment by rememberSaveable(purchaseId) { mutableStateOf("") }
    var actual by rememberSaveable(purchaseId) { mutableStateOf("") }
    var status by rememberSaveable(purchaseId) { mutableStateOf("PENDING") }
    var outcomeNote by rememberSaveable(purchaseId) { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BackRow(" · 履约与提醒", onBack)
        if (state.loading && purchase == null) JourneyLoading("正在读取这笔已购…")
        else if (purchase == null) {
            JourneyErrorCard(
                state.purchase.message ?: "这笔已购读不到，可能已删除。",
                onRetry = { model.loadPurchaseDetail(purchaseId) },
            )
        } else {
            EditCard {
                CalmSection(purchaseDisplayTitle(purchase), "购买快照")
                CalmMeta(purchaseSnapshotSummary(purchase))
                CalmMeta("购买时间 ${journeyTime(purchase.purchasedAt)}")
                purchase.sourceOrderNo?.takeIf { it.isNotBlank() }?.let { CalmMeta("订单号 $it") }
                purchase.note?.takeIf { it.isNotBlank() }?.let { CalmMeta("备注：$it") }
            }

            EditCard {
                CalmSection("履约记录", "对照当初的承诺")
                when {
                    state.outcomes.status == UiStatus.LOADING -> JourneyLoading("正在读取履约…")
                    state.outcomes.status == UiStatus.ERROR -> JourneyErrorCard(
                        state.outcomes.message ?: "履约记录读取失败",
                        onRetry = { model.loadPurchaseDetail(purchaseId) },
                    )
                    state.outcomes.value.isNullOrEmpty() -> CalmMeta("还没有履约记录。承诺兑现情况由你追加，系统不替你判定。")
                    else -> state.outcomes.value.orEmpty().forEach { outcome ->
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(
                                    outcome.commitment,
                                    fontSize = 15.sp, fontWeight = FontWeight.Medium,
                                    color = EditPalette.Ink, modifier = Modifier.weight(1f),
                                )
                                Text(
                                    outcomeStatusLabel(outcome.status),
                                    fontSize = 13.sp, color = EditPalette.Subtext,
                                )
                            }
                            if (outcome.actualResult.isNotBlank()) CalmMeta("实际：${outcome.actualResult}")
                            outcome.refundMinor?.let { CalmMeta("退款 " + formatMoney(it, purchase.currency)) }
                            CalmMeta("${outcomeStatusLabel(outcome.status)} · ${journeyTime(outcome.occurredAt)} · ${provenanceLabel(outcome.provenance)}")
                            outcome.note?.takeIf { it.isNotBlank() }?.let { CalmMeta(it) }
                            outcome.evidence.forEach { anchor ->
                                CalmRow(
                                    "查看依据",
                                    anchor.quote,
                                    onClick = { onAnchor(anchor) },
                                )
                            }
                        }
                    }
                }
                state.outcomeNotice?.let { CalmMeta(it) }
            }

            EditCard {
                CalmSection("追加一条履约", "由你确认实际情况")
                OutlinedTextField(
                    value = commitment, onValueChange = { commitment = it },
                    label = { Text("当初的承诺（必填，≤200 字）") }, modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = actual, onValueChange = { actual = it },
                    label = { Text("实际结果（可选）") }, modifier = Modifier.fillMaxWidth(),
                )
                ChoiceChips(
                    options = OUTCOME_STATUSES.map { it to outcomeStatusLabel(it) },
                    selected = status, onSelect = { status = it },
                    enabled = !state.savingOutcome,
                )
                OutlinedTextField(
                    value = outcomeNote, onValueChange = { outcomeNote = it },
                    label = { Text("备注（可选）") }, modifier = Modifier.fillMaxWidth(),
                )
                EditAction(
                    if (state.savingOutcome) "追加中…" else "追加履约记录",
                    onClick = {
                        model.appendOutcome(
                            purchaseId,
                            OutcomeInput(
                                commitment = commitment.trim(),
                                actualResult = actual.trim(),
                                status = status,
                                note = outcomeNote.trim().takeIf { it.isNotEmpty() },
                            ),
                        )
                    },
                    enabled = !state.savingOutcome && commitment.isNotBlank() && commitment.length <= 200,
                    modifier = Modifier.fillMaxWidth(),
                )
                state.outcomeError?.let { CalmMeta(it) }
            }

            if (state.preferences.isNotEmpty()) {
                EditCard {
                    CalmSection("已授权的下次提醒", "来自这笔购买")
                    state.preferences.forEach { preference ->
                        CalmRow(
                            preference.reminder,
                            "${preferenceScopeLabel(preference.scope)} · ${journeyTime(preference.createdAt)}",
                            onPreferences,
                        )
                    }
                }
            }

            EditCard {
                CalmSection("删除这笔已购", "不可恢复")
                CalmMeta("删除后，这笔订单、履约记录与由它派生的提醒都会删除；原交易材料保留。")
                EditAction(
                    "删除", onClick = { confirmDelete = true },
                    enabled = !state.deleting, modifier = Modifier.fillMaxWidth(), secondary = true,
                )
                state.deleteError?.let { CalmMeta(it) }
            }
        }
    }

    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("删除这笔已购？") },
        text = { Text("订单、履约记录与派生提醒会一并删除；原交易不会删除。") },
        confirmButton = {
            TextButton(onClick = {
                confirmDelete = false
                model.deletePurchase(purchaseId)
                onDeleted()
            }) { Text("删除") }
        },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("取消") } },
    )

    LaunchedEffect(state.deleted) { if (state.deleted) onDeleted() }
}

/** 本交易已购列表：按交易过滤；删除后联动刷新。 */
@Composable
internal fun JourneyPurchasesScreen(
    state: PurchasesUiState,
    globalState: DataState<List<Purchase>>,
    model: JourneyViewModel,
    onBack: () -> Unit,
    onOpen: (String) -> Unit,
) {
    val all = globalState.value.orEmpty()
    val scoped = state.purchases.value?.takeIf { state.sessionFilter != null } ?: all
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BackRow(" · 已购", onBack)
        EditCard {
            CalmSection("已购记录", "共 ${scoped.size} 笔")
            when {
                state.loading && scoped.isEmpty() -> JourneyLoading("正在读取已购…")
                state.error != null && scoped.isEmpty() -> state.error?.let {
                    JourneyErrorCard(it, onRetry = { model.loadPurchases(state.sessionFilter) })
                }
                scoped.isEmpty() -> CalmMeta("还没有登记已购。在选档页确认档位后，回到这里登记实付。")
                else -> scoped.forEach { purchase ->
                    CalmRow(
                        purchaseDisplayTitle(purchase),
                        "${purchaseSnapshotSummary(purchase)} · ${journeyTime(purchase.purchasedAt)}",
                        onClick = { onOpen(purchase.purchaseId) },
                        leading = "✓",
                    )
                }
            }
            state.notice?.let { CalmMeta(it) }
        }
    }
}

/** 偏好列表：展示全部（含已撤销），撤销后原购买与履约保留。 */
@Composable
internal fun JourneyPreferencesScreen(
    purchaseId: String?,
    state: PreferencesUiState,
    model: JourneyViewModel,
    onBack: () -> Unit,
    onOpenPurchase: (String) -> Unit,
) {
    LaunchedEffect(purchaseId) { model.loadPreferences() }
    val rows = state.preferences.value.orEmpty()
        .filter { purchaseId == null || it.sourcePurchaseId == purchaseId }
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BackRow(" · 下次提醒", onBack)
        EditCard {
            CalmSection("下次提醒", "由你授权，可随时撤销")
            when {
                state.loading && rows.isEmpty() -> JourneyLoading("正在读取提醒…")
                state.error != null && rows.isEmpty() -> state.error?.let {
                    JourneyErrorCard(it, onRetry = { model.loadPreferences() })
                }
                rows.isEmpty() -> CalmMeta("还没有授权的提醒。在购买详情的履约记录旁，明确选择「以后提醒」才会保存。")
                else -> rows.forEach { preference ->
                    PreferenceRow(
                        preference = preference,
                        revoking = state.revokingId == preference.preferenceId,
                        purchaseTitle = state.purchases.firstOrNull { it.purchaseId == preference.sourcePurchaseId }
                            ?.let(::purchaseDisplayTitle),
                        onOpenPurchase = { preference.sourcePurchaseId?.let(onOpenPurchase) },
                        onRevoke = { model.revokePreference(preference.preferenceId) },
                    )
                }
            }
            state.notice?.let { CalmMeta(it) }
        }
    }
}

@Composable
private fun PreferenceRow(
    preference: Preference,
    revoking: Boolean,
    purchaseTitle: String?,
    onOpenPurchase: () -> Unit,
    onRevoke: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                preference.reminder,
                fontSize = 16.sp, fontWeight = FontWeight.Medium, color = EditPalette.Ink,
                modifier = Modifier.weight(1f),
            )
            Text(
                if (preference.active) "生效中" else "已撤销",
                fontSize = 13.sp, color = EditPalette.Subtext,
            )
        }
        CalmMeta("关注条件：${preference.condition} · 范围：${preferenceScopeLabel(preference.scope)}")
        CalmMeta("来源 ${journeyTime(preference.createdAt)}" + (purchaseTitle?.let { " · $it" } ?: ""))
        preference.revokedAt?.let { CalmMeta("撤销于 ${journeyTime(it)}") }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (preference.active) {
                EditAction(
                    if (revoking) "撤销中…" else "撤销提醒",
                    onClick = onRevoke, enabled = !revoking, secondary = true,
                )
            }
            if (preference.sourcePurchaseId != null) {
                EditAction("查看订单", onClick = onOpenPurchase, secondary = true)
            }
        }
    }
}