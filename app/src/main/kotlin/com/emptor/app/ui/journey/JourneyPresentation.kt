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
    else -> kind ?: "提醒"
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
