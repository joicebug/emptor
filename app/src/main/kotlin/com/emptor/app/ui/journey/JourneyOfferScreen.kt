package com.emptor.app.ui.journey

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.emptor.app.ui.UiStatus
import com.emptor.app.ui.components.BackRow
import com.emptor.app.ui.components.CalmMeta
import com.emptor.app.ui.components.CalmNote
import com.emptor.app.ui.components.CalmSection
import com.emptor.app.ui.components.EditAction
import com.emptor.app.ui.components.EditHeadline
import com.emptor.engine.api.Anchor
import com.emptor.engine.api.Offer
import com.emptor.engine.api.OfferDraft

@Composable
internal fun JourneyOfferScreen(
    sessionId: String,
    sessionTitle: String,
    groupKey: String,
    groupTitle: String,
    model: JourneyViewModel,
    onAnchor: (Anchor) -> Unit,
    onBack: () -> Unit,
    onSaved: (Offer) -> Unit,
) {
    val state by model.offerEditor.collectAsState()
    LaunchedEffect(sessionId, groupKey) { model.loadOfferEditor(sessionId, groupKey) }

    var selectedSpec by rememberSaveable(sessionId, groupKey) { mutableStateOf("") }
    var title by rememberSaveable(sessionId, groupKey) { mutableStateOf("") }
    var deliveryKind by rememberSaveable(sessionId, groupKey) { mutableStateOf("UNKNOWN") }
    var merchant by rememberSaveable(sessionId, groupKey) { mutableStateOf("") }
    var channel by rememberSaveable(sessionId, groupKey) { mutableStateOf("") }
    var region by rememberSaveable(sessionId, groupKey) { mutableStateOf("") }
    var validity by rememberSaveable(sessionId, groupKey) { mutableStateOf("") }
    var payableRaw by rememberSaveable(sessionId, groupKey) { mutableStateOf("") }
    var currency by rememberSaveable(sessionId, groupKey) { mutableStateOf("CNY") }
    var quantityValue by rememberSaveable(sessionId, groupKey) { mutableStateOf("") }
    var quantityUnit by rememberSaveable(sessionId, groupKey) { mutableStateOf("") }
    var quantityCountRaw by rememberSaveable(sessionId, groupKey) { mutableStateOf("1") }
    var comparisonKey by rememberSaveable(sessionId, groupKey) { mutableStateOf("") }
    var sources by remember(sessionId, groupKey) { mutableStateOf<List<Anchor>>(emptyList()) }
    // T4 次卡周频次的最小输入；只读估算由引擎 getDecision 给，这里不自算。
    var passRemainingUses by rememberSaveable(sessionId, groupKey) { mutableStateOf("") }
    var passRemainingWeeks by rememberSaveable(sessionId, groupKey) { mutableStateOf("") }
    var passPlannedPerWeek by rememberSaveable(sessionId, groupKey) { mutableStateOf("") }
    var passStartedAt by rememberSaveable(sessionId, groupKey) { mutableStateOf("") }
    var passValidUntil by rememberSaveable(sessionId, groupKey) { mutableStateOf("") }
    // T3 充值：基础到账与首充赠送分开记，不合并。
    var rechargeBase by rememberSaveable(sessionId, groupKey) { mutableStateOf("") }
    var rechargeBonus by rememberSaveable(sessionId, groupKey) { mutableStateOf("") }
    var rechargeCondition by rememberSaveable(sessionId, groupKey) { mutableStateOf("") }
    var seededKey by rememberSaveable(sessionId, groupKey) { mutableStateOf<String?>(null) }
    var edited by rememberSaveable(sessionId, groupKey) { mutableStateOf(false) }
    var localError by rememberSaveable(sessionId, groupKey) { mutableStateOf<String?>(null) }
    var localNotice by rememberSaveable(sessionId, groupKey) { mutableStateOf<String?>(null) }

    LaunchedEffect(state.loading, state.existing?.offerId, state.existing?.version) {
        if (!state.loading && seededKey == null && !edited) {
            val existing = state.existing
            if (existing != null) {
                selectedSpec = existing.selectedSpec
                title = existing.title.orEmpty()
                deliveryKind = existing.deliveryKind
                merchant = existing.merchant.orEmpty()
                channel = existing.channel.orEmpty()
                region = existing.region.orEmpty()
                validity = existing.validity.orEmpty()
                payableRaw = formatMoneyInput(existing.payableMinor)
                currency = existing.currency.orEmpty()
                quantityValue = existing.quantityValue.orEmpty()
                quantityUnit = existing.quantityUnit.orEmpty()
                quantityCountRaw = existing.quantityCount.toString()
                comparisonKey = existing.comparisonKey.orEmpty()
                sources = existing.sources
                existing.passPlan?.let { plan ->
                    passRemainingUses = plan.remainingUses?.toString().orEmpty()
                    passRemainingWeeks = plan.remainingWeeks.orEmpty()
                    passPlannedPerWeek = plan.plannedPerWeek.orEmpty()
                    passStartedAt = formatMillisToDay(plan.startedAt)
                    passValidUntil = formatMillisToDay(plan.validUntil)
                }
                existing.recharge?.let { recharge ->
                    rechargeBase = recharge.baseCredit.orEmpty()
                    rechargeBonus = recharge.firstTopUpBonus.orEmpty()
                    rechargeCondition = recharge.bonusCondition.orEmpty()
                }
            }
            seededKey = existing?.let { "${it.offerId}:${it.version}" } ?: "NEW"
        }
    }

    val specValid = selectedSpec.trim().isNotEmpty() && selectedSpec.trim().length <= 120
    val payableValid = payableRaw.isBlank() || parseMoneyToMinor(payableRaw) != null
    val currencyValid = currency.isBlank() || Regex("^[A-Za-z]{3}$").matches(currency.trim())
    val quantityValueValid = quantityValue.isBlank() || Regex("^\\d+(\\.\\d+)?$").matches(quantityValue.trim())
    val count = parseOptionalInt(quantityCountRaw)
    val countValid = count != null && count >= 1
    val passUsesValid = passRemainingUses.isBlank() || parseOptionalInt(passRemainingUses)?.let { it >= 1 } == true
    val passWeeksValid = isOptionalNonNegativeDecimal(passRemainingWeeks)
    val passPlannedValid = isOptionalNonNegativeDecimal(passPlannedPerWeek)
    val passPlanValid = passUsesValid && passWeeksValid && passPlannedValid &&
        (passStartedAt.isBlank() || parseDayToMillis(passStartedAt) != null) &&
        (passValidUntil.isBlank() || parseDayToMillis(passValidUntil) != null)
    val passInputsPresent = passRemainingUses.isNotBlank() || passRemainingWeeks.isNotBlank() ||
        passPlannedPerWeek.isNotBlank() || passStartedAt.isNotBlank() || passValidUntil.isNotBlank()
    val shortFieldsValid = validity.trim().length <= 200 && comparisonKey.trim().length <= 200 &&
        title.trim().length <= 120 && merchant.trim().length <= 120 &&
        channel.trim().length <= 120 && region.trim().length <= 120 &&
        quantityUnit.trim().length <= 20 && quantityValue.trim().length <= 40 &&
        rechargeBase.trim().length <= 120 && rechargeBonus.trim().length <= 120 &&
        rechargeCondition.trim().length <= 120
    val inputValid = specValid && payableValid && currencyValid && quantityValueValid &&
        countValid && shortFieldsValid && passPlanValid
    val scopeMatch = state.sessionId == sessionId && state.groupKey == groupKey && !state.loading

    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BackRow("交易详情", onBack)
        EditHeadline("确认所选档位")
        CalmMeta("交易：$sessionTitle · 商品组：$groupTitle")
        CalmNote(
            "同款多档要分开确认",
            "同一商品组再次确认有变化时会生成新版本并保留旧版本；要让不同档位并列对照，请回选档页点「拆组 / 撤销」（或在商品目录材料卡片选「修改归属」→「新建商品组」）拆开，再各自确认档位。",
        )

        val groupHasMaterials = state.materials.value.orEmpty()
            .any { it.state != "DELETED" && it.groupKey == groupKey }
        if (!scopeMatch || state.loading) {
            JourneyLoading("正在读取该商品组的档位…")
        } else if (state.error != null && state.existing == null && state.saved == null) {
            state.error?.let { JourneyErrorCard(it, onRetry = { model.loadOfferEditor(sessionId, groupKey) }) }
        } else if (isUngroupedJourneyGroup(groupKey)) {
            CalmNote(
                "未归类材料不能直接确认档位",
                "请先回选档页点「拆组 / 撤销」（或在商品目录修改归属），把材料归入商品组后再确认档位。",
            )
        } else if (state.materials.status == UiStatus.READY && !groupHasMaterials) {
            CalmNote(
                "该商品组已迁空",
                "空组旧记录仍保留，但不能确认报价或下单；请回选档页把档位确认到仍有材料的商品组。",
            )
        } else {
            state.existing?.let { existing ->
                CalmNote(
                    "已确认档位 v${existing.version}",
                    listOfNotNull(
                        offerDisplayTitle(existing),
                        existing.payableMinor?.let { formatMoney(it, existing.currency) },
                        existing.validity?.let { "期限：$it" },
                    ).joinToString(" · "),
                ) { }
                CalmMeta("再次保存如有改动，会生成下一个版本；旧版本仍保留。")
            }

            CalmSection("档位与价格", "只填所选档位的事实")
            OutlinedTextField(
                value = selectedSpec,
                onValueChange = { next ->
                    // 一份 offer 的期限、原文依据和同口径条件只属于那个档位；换档不能沿用到新档位。
                    val existing = state.existing
                    if (tierScopedFieldsNeedReset(existing?.selectedSpec, next)) {
                        val hadTierFields = validity.isNotBlank() || sources.isNotEmpty() || comparisonKey.isNotBlank()
                        validity = ""
                        sources = emptyList()
                        comparisonKey = ""
                        if (hadTierFields) {
                            localNotice = "已更换所选档位：旧档位的期限、原文依据和同口径条件已清空，请按新档位重新填写。"
                        }
                    }
                    selectedSpec = next
                    edited = true
                    localError = null
                },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("所选档位 / 规格（必填）") },
                placeholder = { Text("例如：周末写作基础班 · 回放 90 天") },
                supportingText = { Text("${selectedSpec.trim().length}/120 字") },
                isError = !specValid,
                singleLine = true,
                enabled = !state.saving,
            )
            OutlinedTextField(
                value = title,
                onValueChange = { title = it; edited = true },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("商品标题（选填）") },
                singleLine = true,
                enabled = !state.saving,
            )
            CalmMeta("交付方式")
            ChoiceChips(
                options = DELIVERY_KINDS.map { it to deliveryKindLabel(it) },
                selected = deliveryKind,
                onSelect = { deliveryKind = it; edited = true },
                enabled = !state.saving,
            )
            OutlinedTextField(
                value = payableRaw,
                onValueChange = { payableRaw = it; edited = true; localError = null },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("本档位应付金额（元，未知可留空）") },
                placeholder = { Text("例如：199") },
                supportingText = { Text(if (payableValid) "只填当前档位实付的应付；页面同时有原价、补贴价、以旧换新价时，这里填本次真要付的那个数，价格类型与适用条件写进档位或期限原文，不默认享受补贴、不取最低数字。" else "请输入非负金额，最多两位小数。") },
                isError = !payableValid,
                singleLine = true,
                enabled = !state.saving,
            )
            OutlinedTextField(
                value = currency,
                onValueChange = { currency = it.uppercase(); edited = true },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("币种（选填）") },
                supportingText = { Text(if (currencyValid) "3 位字母，例如 CNY" else "请输入 3 位币种字母。") },
                isError = !currencyValid,
                singleLine = true,
                enabled = !state.saving,
            )
            OutlinedTextField(
                value = validity,
                onValueChange = { validity = it; edited = true },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("所选档位的期限原文（选填）") },
                placeholder = { Text("例如：回放 90 天") },
                supportingText = { Text("没有写明就留空，不要续写其他档位的期限。") },
                isError = validity.trim().length > 200,
                minLines = 2,
                maxLines = 3,
                enabled = !state.saving,
            )

            CalmSection("商家与数量", "同口径复算按这里的事实")
            OutlinedTextField(
                value = merchant,
                onValueChange = { merchant = it; edited = true },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("商家（选填）") },
                singleLine = true,
                enabled = !state.saving,
            )
            OutlinedTextField(
                value = channel,
                onValueChange = { channel = it; edited = true },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("渠道（选填）") },
                singleLine = true,
                enabled = !state.saving,
            )
            OutlinedTextField(
                value = region,
                onValueChange = { region = it; edited = true },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("地区（选填）") },
                singleLine = true,
                enabled = !state.saving,
            )
            OutlinedTextField(
                value = quantityValue,
                onValueChange = { quantityValue = it; edited = true },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("数量数值（选填，如 800）") },
                supportingText = { Text(if (quantityValueValid) "只填数字，单位另填；用于同口径单位价复算。" else "数量必须是非负数字，例如 800 或 0.5。") },
                isError = !quantityValueValid,
                singleLine = true,
                enabled = !state.saving,
            )
            OutlinedTextField(
                value = quantityUnit,
                onValueChange = { quantityUnit = it; edited = true },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("数量单位（选填，如 g、课时）") },
                singleLine = true,
                enabled = !state.saving,
            )
            OutlinedTextField(
                value = quantityCountRaw,
                onValueChange = { quantityCountRaw = it; edited = true },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("数量份数") },
                supportingText = { Text(if (countValid) "至少 1 份；默认 1。" else "请输入大于 0 的整数。") },
                isError = !countValid,
                singleLine = true,
                enabled = !state.saving,
            )
            OutlinedTextField(
                value = comparisonKey,
                onValueChange = { comparisonKey = it; edited = true },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("同口径条件（选填）") },
                placeholder = { Text("例如：回放90天+含资料") },
                supportingText = { Text("写清同属性、同权益与费用范围；留空表示暂不能比较。") },
                isError = comparisonKey.trim().length > 200,
                minLines = 2,
                maxLines = 3,
                enabled = !state.saving,
            )

            if (deliveryKind != "RECHARGE" && (passInputsPresent || deliveryKind in listOf("COURSE", "SUBSCRIPTION", "SERVICE"))) {
                CalmSection("T4 次卡周频次", "只填材料写明的事实；缺起算日或到期日引擎一律拒算")
                OutlinedTextField(
                    value = passRemainingUses,
                    onValueChange = { passRemainingUses = it; edited = true },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("剩余可用次数（≥1 的整数）") },
                    supportingText = { Text(if (passUsesValid) "材料写明还剩多少次；没写留空。" else "请输入大于等于 1 的整数。") },
                    isError = !passUsesValid,
                    singleLine = true,
                    enabled = !state.saving,
                )
                OutlinedTextField(
                    value = passRemainingWeeks,
                    onValueChange = { passRemainingWeeks = it; edited = true },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("剩余有效周数（如 4 或 4.5）") },
                    supportingText = { Text(if (passWeeksValid) "材料写明的剩余期限换算成周；没写留空。" else "周数只能是非负数字，可带一位小数。") },
                    isError = !passWeeksValid,
                    singleLine = true,
                    enabled = !state.saving,
                )
                OutlinedTextField(
                    value = passPlannedPerWeek,
                    onValueChange = { passPlannedPerWeek = it; edited = true },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("计划每周使用次数（选填）") },
                    supportingText = { Text(if (passPlannedValid) "你自己的使用计划，不是材料事实；不填则只算平均每周需用次数。" else "请输入非负数字（如 1 或 1.5）。") },
                    isError = !passPlannedValid,
                    singleLine = true,
                    enabled = !state.saving,
                )
                OutlinedTextField(
                    value = passStartedAt,
                    onValueChange = { passStartedAt = it; edited = true },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("起算日（yyyy-MM-dd，可算必填）") },
                    supportingText = { Text(if (passStartedAt.isBlank() || parseDayToMillis(passStartedAt) != null) "材料写明的生效/起算日期；没写留空，引擎会拒算。" else "日期格式应为 yyyy-MM-dd。") },
                    isError = passStartedAt.isNotBlank() && parseDayToMillis(passStartedAt) == null,
                    singleLine = true,
                    enabled = !state.saving,
                )
                OutlinedTextField(
                    value = passValidUntil,
                    onValueChange = { passValidUntil = it; edited = true },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("到期日（yyyy-MM-dd，可算必填）") },
                    supportingText = { Text("剩余期限的截止日；必须晚于起算日，否则引擎拒算。") },
                    isError = passValidUntil.isNotBlank() && parseDayToMillis(passValidUntil) == null,
                    singleLine = true,
                    enabled = !state.saving,
                )
                CalmMeta("保存后到完整对照页看引擎返回的每周需用频次与按计划余次；缺字段时只列拒算原因，不自己估。")
            }

            if (deliveryKind == "RECHARGE") {
                CalmSection("T3 充值口径", "基础到账与首充赠送分开记，不合并")
                OutlinedTextField(
                    value = rechargeBase,
                    onValueChange = { rechargeBase = it; edited = true },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("付费基础到账原文（如 600 点券）") },
                    supportingText = { Text("逐字摘录材料写明的基础到账；没写留空。") },
                    singleLine = true,
                    enabled = !state.saving,
                )
                OutlinedTextField(
                    value = rechargeBonus,
                    onValueChange = { rechargeBonus = it; edited = true },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("首充 / 新用户赠送原文（无赠送留空）") },
                    supportingText = { Text("赠送是否到账待核；不据此认定少发。") },
                    singleLine = true,
                    enabled = !state.saving,
                )
                OutlinedTextField(
                    value = rechargeCondition,
                    onValueChange = { rechargeCondition = it; edited = true },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("赠送资格条件原文（未写明留空）") },
                    supportingText = { Text("如「仅新用户」；未写明保持待核，不推定已满足。") },
                    singleLine = true,
                    enabled = !state.saving,
                )
            }

            AnchorEditor(
                materials = state.materials,
                anchors = sources,
                onAnchorsChange = { sources = it; edited = true },
                enabled = !state.saving,
                title = "报价原文依据（选填）",
            )
            if (state.materials.status == UiStatus.READY) {
                sources.forEach { anchor ->
                    TextButton(onClick = { onAnchor(anchor) }) { Text("在原文中查看这条依据") }
                }
            }

            localNotice?.let { CalmNote("旧档位字段已清理", it) }
            localError?.let { CalmNote("请先核对输入", it) }
            state.error?.let { CalmNote("档位保存失败", it) }

            EditAction(
                text = if (state.saving) "正在确认…" else "保存所选档位",
                onClick = {
                    if (!inputValid) {
                        localError = "请先修正标红的字段。"
                        return@EditAction
                    }
                    localError = null
                    model.saveOffer(
                        sessionId, groupKey,
                        OfferDraft(
                            selectedSpec = selectedSpec.trim(),
                            deliveryKind = deliveryKind,
                            title = title.trim().takeIf { it.isNotEmpty() },
                            merchant = merchant.trim().takeIf { it.isNotEmpty() },
                            channel = channel.trim().takeIf { it.isNotEmpty() },
                            region = region.trim().takeIf { it.isNotEmpty() },
                            validity = validity.trim().takeIf { it.isNotEmpty() },
                            payableMinor = payableRaw.takeIf { it.isNotBlank() }?.let(::parseMoneyToMinor),
                            currency = currency.trim().takeIf { it.isNotEmpty() }?.uppercase(),
                            quantityValue = quantityValue.trim().takeIf { it.isNotEmpty() },
                            quantityUnit = quantityUnit.trim().takeIf { it.isNotEmpty() },
                            quantityCount = count ?: 1,
                            comparisonKey = comparisonKey.trim().takeIf { it.isNotEmpty() },
                            sources = sources,
                            passPlan = if (passInputsPresent) com.emptor.engine.api.PassPlan(
                                remainingUses = parseOptionalInt(passRemainingUses),
                                remainingWeeks = passRemainingWeeks.trim().takeIf { it.isNotEmpty() },
                                plannedPerWeek = passPlannedPerWeek.trim().takeIf { it.isNotEmpty() },
                                startedAt = parseDayToMillis(passStartedAt),
                                validUntil = parseDayToMillis(passValidUntil),
                            ) else null,
                            recharge = if (deliveryKind == "RECHARGE" &&
                                (rechargeBase.isNotBlank() || rechargeBonus.isNotBlank() || rechargeCondition.isNotBlank())
                            ) com.emptor.engine.api.RechargeInfo(
                                baseCredit = rechargeBase.trim().takeIf { it.isNotEmpty() },
                                firstTopUpBonus = rechargeBonus.trim().takeIf { it.isNotEmpty() },
                                bonusCondition = rechargeCondition.trim().takeIf { it.isNotEmpty() },
                            ) else null,
                        ),
                    )
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = !state.saving && inputValid,
            )
            state.saved?.let { saved ->
                CalmNote(
                    "档位已确认",
                    "${offerDisplayTitle(saved)} · v${saved.version} · 应付 ${formatMoney(saved.payableMinor, saved.currency)}",
                ) {
                    EditAction(
                        "查看对照与提醒",
                        onClick = { onSaved(saved) },
                        modifier = Modifier.fillMaxWidth(),
                        secondary = true,
                    )
                }
            }
        }
    }
}
