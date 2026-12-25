package com.emptor.app.ui.journey

import com.emptor.engine.api.Intent
import com.emptor.engine.api.Offer
import com.emptor.engine.api.Purchase
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal val DELIVERY_KINDS = listOf(
    "COURSE", "PHYSICAL", "SUBSCRIPTION", "RECHARGE", "SERVICE", "COMBO", "UNKNOWN",
)
internal val PREFERENCE_SCOPES = listOf("ANY") + DELIVERY_KINDS
internal val OUTCOME_STATUSES = listOf("PENDING", "FULFILLED", "DIFFERENT", "SUPPLEMENTED")

internal fun deliveryKindLabel(kind: String?): String = when (kind?.uppercase(Locale.ROOT)) {
    "PHYSICAL" -> "实物"
    "COURSE" -> "网课 / 课程"
    "SUBSCRIPTION" -> "会员 / 订阅"
    "RECHARGE" -> "充值"
    "SERVICE" -> "服务"
    "COMBO" -> "组合"
    "UNKNOWN" -> "未指定"
    null, "" -> "未指定"
    else -> kind
}

internal fun preferenceScopeLabel(scope: String?): String =
    if (scope.isNullOrBlank() || scope == "ANY") "所有类型" else deliveryKindLabel(scope)

internal fun decisionKindLabel(kind: String?): String = when (kind) {
    "INTENT_CONFLICT" -> "本次条件冲突"
    "PREFERENCE" -> "已授权偏好"
    "DIFFERENCE" -> "关键差异"
    "MISSING" -> "材料未写明"
    "ISSUE" -> "材料问题"
    "REQUIREMENT" -> "用途参考要求"
    // 2026-12-24 T3/T4/M1 专项条目（contracts/README §13）：充值、重复与权益提示分开命名。
    "RECHARGE_CREDIT" -> "充值基础到账"
    "RECHARGE_BONUS_PENDING" -> "首充赠送待核"
    "REPEAT_PURCHASE" -> "疑似重复已购"
    "ACTIVE_BENEFIT" -> "已有同类有效权益"
    else -> kind ?: "提醒"
}

/**
 * P1-03：把本次提醒拆成「待办」与「资料问题」两堆分开计数。
 * 0 件待办不代表信息完整：MISSING / ISSUE 仍可能缺保修、发票这类关键资料。
 */
internal data class DecisionReminderSplit(
    /** 需要用户处理的条目（冲突、差异、偏好、要求、充值与历史专项）。 */
    val todos: Int,
    /** 材料本身没写清或有问题（MISSING / ISSUE），不等于已完整。 */
    val materialIssues: Int,
)

private val MATERIAL_ISSUE_KINDS = setOf("MISSING", "ISSUE")

internal fun splitDecisionReminders(kinds: List<String>): DecisionReminderSplit {
    var materialIssues = 0
    var todos = 0
    kinds.forEach { kind ->
        if (kind in MATERIAL_ISSUE_KINDS) materialIssues += 1 else todos += 1
    }
    return DecisionReminderSplit(todos = todos, materialIssues = materialIssues)
}

/** P1-08：识别/材料类提示按原因给可执行动作；与交易待办分开计数。 */
internal fun decisionItemActionHint(kind: String?): String = when (kind) {
    "MISSING" -> "材料里没写这一项：可回到原页面补一张截图，或在问卖家时直接询问。"
    "ISSUE" -> "这份材料本身读不清或有矛盾：建议定位到对应页面补图后重新核对。"
    "REPEAT_PURCHASE" -> "先核对旧单是否同一笔：确属误重录再删除，系统不会自动合并。"
    "ACTIVE_BENEFIT" -> "已有同类权益在用：本次下单前先确认是否真的需要再买。"
    "RECHARGE_BONUS_PENDING" -> "赠送资格材料未写明：按待核处理，不当作已到账，也不据此认定少发。"
    else -> ""
}

internal fun outcomeStatusLabel(status: String?): String = when (status) {
    "PENDING" -> "待核对"
    "FULFILLED" -> "已按承诺"
    "DIFFERENT" -> "与承诺不同"
    "SUPPLEMENTED" -> "已补交付"
    else -> status ?: "待核对"
}

internal fun provenanceLabel(provenance: String?): String = when (provenance) {
    "USER_NOTE" -> "用户自述"
    "OBSERVED" -> "材料事实"
    "SHARED" -> "分享内容"
    else -> provenance ?: "用户自述"
}

private val timeFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT)
internal fun journeyTime(millis: Long?): String =
    if (millis == null || millis <= 0L) "时间未记录"
    else timeFormat.format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()))

/** Display only: D owns every amount calculation; this just formats a Long of minor units. */
internal fun formatMoney(minor: Long?, currency: String? = "CNY"): String {
    if (minor == null) return "未填"
    val plain = BigDecimal(minor).movePointLeft(2).setScale(2, RoundingMode.UNNECESSARY).toPlainString()
    val code = currency?.trim()?.uppercase(Locale.ROOT).orEmpty()
    val negative = plain.startsWith("-")
    val unsigned = plain.removePrefix("-")
    val body = when (code) {
        "", "CNY" -> "¥$unsigned"
        else -> "$code $unsigned"
    }
    return if (negative) "-$body" else body
}

internal fun formatMoneyInput(minor: Long?): String =
    if (minor == null) "" else BigDecimal(minor).movePointLeft(2).setScale(2, RoundingMode.UNNECESSARY).toPlainString()

/** Parses a user-entered yuan amount to minor units; never invents a value. */
internal fun parseMoneyToMinor(raw: String): Long? {
    val text = raw.trim()
    if (!Regex("^(0|[1-9]\\d{0,9})(\\.\\d{1,2})?$").matches(text)) return null
    return runCatching {
        BigDecimal(text).movePointRight(2).setScale(0, RoundingMode.UNNECESSARY).longValueExact()
    }.getOrNull()
}

internal fun parseConditions(raw: String): List<String> =
    raw.split('\n', '，', ',', '；', ';', '、')
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()

internal fun parseOptionalInt(raw: String): Int? =
    raw.trim().takeIf { it.isNotEmpty() }?.toIntOrNull()

/** 非负十进制数校验（供次卡剩余周数、计划每周次数共用；空串视为有效选填）。 */
internal fun isOptionalNonNegativeDecimal(raw: String): Boolean =
    raw.isBlank() || Regex("^\\d+(\\.\\d+)?$").matches(raw.trim())

/** 仅用于决定履约表单是否常显「退款已结清」开关（纯 UI 显隐，不参与业务比价结论）。 */
internal fun hasUnsettledRefundOutcome(outcomes: List<com.emptor.engine.api.OutcomeEvent>): Boolean {
    val last = outcomes.lastOrNull { (it.refundMinor ?: 0L) > 0L || it.refundSettled } ?: return false
    return (last.refundMinor ?: 0L) > 0L && !last.refundSettled
}

private val dayFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.ROOT)

/** T4 次卡日期输入：只认 yyyy-MM-dd；解析不了返回 null，不自作主张补日期。 */
internal fun parseDayToMillis(raw: String): Long? {
    val text = raw.trim()
    if (!Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(text)) return null
    return runCatching {
        java.time.LocalDate.parse(text, dayFormat)
            .atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }.getOrNull()
}

/** 毫秒时间戳回显成日期输入框文本；无值时返回空串。 */
internal fun formatMillisToDay(millis: Long?): String =
    if (millis == null || millis <= 0L) "" else java.time.Instant.ofEpochMilli(millis)
        .atZone(ZoneId.systemDefault()).toLocalDate().format(dayFormat)

/** 已有报价改选/改写档位后，旧档位的期限、来源与同口径条件必须清空，不能沿用到新档位。 */
internal fun tierScopedFieldsNeedReset(existingSpec: String?, nextSpec: String): Boolean =
    existingSpec != null && existingSpec.trim() != nextSpec.trim()

internal fun offerDisplayTitle(offer: Offer): String =
    listOfNotNull(
        offer.title?.takeIf { it.isNotBlank() },
        offer.selectedSpec.takeIf { it.isNotBlank() },
    ).distinct().joinToString(" · ").ifBlank { offer.offerId }

internal fun purchaseDisplayTitle(purchase: Purchase): String =
    offerDisplayTitle(purchase.offerSnapshot)

internal fun purchaseSnapshotSummary(purchase: Purchase): String = listOfNotNull(
    purchase.offerSnapshot.merchant?.takeIf { it.isNotBlank() },
    purchase.offerSnapshot.selectedSpec.takeIf { it.isNotBlank() },
    purchase.offerSnapshot.validity?.takeIf { it.isNotBlank() }?.let { "期限 $it" },
    "实付 " + formatMoney(purchase.paidMinor, purchase.currency),
).joinToString(" · ")

internal fun intentSummary(intent: Intent): List<Pair<String, String>> = buildList {
    add("本次用途" to intent.purpose.ifBlank { "未填写" })
    add("本次预算" to if (intent.budgetMinor == null) "未填写" else formatMoney(intent.budgetMinor, intent.currency))
    add("必需条件" to if (intent.requiredConditions.isEmpty()) "未填写" else intent.requiredConditions.joinToString("、"))
    add("个人历史" to if (intent.usePersonalHistory) "允许本次对照与提醒" else "本次已关闭")
}
