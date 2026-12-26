package com.emptor.engine.journey

import com.emptor.engine.api.Anchor
import com.emptor.engine.api.Decision
import com.emptor.engine.api.DecisionItem
import com.emptor.engine.api.Intent
import com.emptor.engine.api.IntentDraft
import com.emptor.engine.api.ManualPurchaseDraft
import com.emptor.engine.api.Offer
import com.emptor.engine.api.OfferDraft
import com.emptor.engine.api.OutcomeDraft
import com.emptor.engine.api.OutcomeEvent
import com.emptor.engine.api.PassPlan
import com.emptor.engine.api.Precaution
import com.emptor.engine.api.Preference
import com.emptor.engine.api.PreferenceDraft
import com.emptor.engine.api.PriceComparison
import com.emptor.engine.api.Purchase
import com.emptor.engine.api.PurchaseDraft
import com.emptor.engine.api.RechargeInfo
import com.emptor.engine.analyze.PointsDoc
import com.emptor.engine.group.GroupStore
import com.emptor.engine.store.EngineFailure
import com.emptor.engine.store.ErrorCode
import com.emptor.engine.store.Material
import com.emptor.engine.store.MaterialStore
import com.emptor.engine.verify.CitationValidator
import org.json.JSONObject
import java.io.File
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

/**
 * D 侧省赛 M1—M5 的规则与持久化入口。
 *
 * 不调用模型、不写材料、不依赖 A 的文件：只收 EngineApi 的 DTO，走 [JourneyStore] 的单快照。
 * 金额用分、数量用十进制除以单位；引用校验复用 [CitationValidator] 的严格子串规则。
 * 所有公开方法 `@Synchronized`，省赛规模小，先以单写者保证幂等与顺序。
 */
internal class JourneyService(
    private val rootDir: File,
    private val materials: MaterialStore,
    private val groups: GroupStore,
    private val loadPrecaution: (String) -> Precaution? = { null },
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val store = JourneyStore(rootDir)
    private val citations = CitationValidator()

    // ------------------------------------------------------------------ M1

    @Synchronized
    fun getSessionIntent(sessionId: String): Intent? =
        store.load().intents.firstOrNull { it.sessionId == sessionId }

    /** 模型等待期间可能已撤销授权。只有显式编辑需求才能重新启用历史。 */
    @Synchronized
    fun saveChatIntent(sessionId: String, draft: IntentDraft): Intent {
        val allowed = draft.usePersonalHistory && getSessionIntent(sessionId)?.usePersonalHistory != false
        return saveIntent(sessionId, draft.copy(usePersonalHistory = allowed))
    }

    @Synchronized
    fun saveIntent(sessionId: String, draft: IntentDraft): Intent {
        val purpose = draft.purpose.trim()
        if (purpose.length > MAX_PURPOSE) invalid("本次用途最多 $MAX_PURPOSE 字")
        val currency = draft.currency.trim().uppercase(Locale.ROOT)
        if (!CURRENCY.matches(currency)) invalid("币种要是 3 位大写字母，例如 CNY")
        val budget = draft.budgetMinor
        if (budget != null && budget < 0) invalid("预算不能为负")
        val conditions = draft.requiredConditions.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (conditions.size > MAX_CONDITIONS) invalid("必需条件最多 $MAX_CONDITIONS 条")
        if (conditions.any { it.length > MAX_CONDITION_LEN }) invalid("一条必需条件最多 $MAX_CONDITION_LEN 字")

        val snapshot = store.load()
        val now = clock()
        val intent = Intent(
            sessionId = sessionId,
            purpose = purpose,
            budgetMinor = budget,
            currency = currency,
            requiredConditions = conditions,
            usePersonalHistory = draft.usePersonalHistory,
            updatedAt = now,
        )
        store.save(snapshot.copy(intents = snapshot.intents.filterNot { it.sessionId == sessionId } + intent))
        return intent
    }

    // ------------------------------------------------------------------ M2

    @Synchronized
    fun confirmOffer(sessionId: String, groupKey: String, draft: OfferDraft): Offer {
        val spec = clean(draft.selectedSpec, "所选档位", 120)
            ?: throw EngineFailure(ErrorCode.OFFER_TIER_REQUIRED, "请先选择具体档位")
        if (groupKey.isBlank() || groupKey == GroupStore.UNGROUPED || !groupExists(sessionId, groupKey)) {
            throw EngineFailure(ErrorCode.NOT_FOUND, "商品组不存在：$groupKey")
        }
        val deliveryKind = draft.deliveryKind.trim().uppercase(Locale.ROOT).ifEmpty { "UNKNOWN" }
        if (deliveryKind !in DELIVERY_KINDS) invalid("不认识的交付方式：$deliveryKind")
        val currency = draft.currency?.trim()?.uppercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }
        if (currency != null && !CURRENCY.matches(currency)) invalid("币种要是 3 位大写字母，例如 CNY")
        val payable = draft.payableMinor
        if (payable != null && payable < 0) invalid("应付金额不能为负")
        val qtyValue = cleanOptional(draft.quantityValue, "数量", 40)
        if (qtyValue != null && !QUANTITY.matches(qtyValue)) invalid("数量格式必须是非负十进制数，例如 800 或 0.5")
        val count = draft.quantityCount
        if (count < 1) invalid("数量份数必须大于 0")
        if (draft.capturedAt != null && draft.capturedAt < 0) invalid("报价时间不能为负")
        val anchors = validatedAnchors(sessionId, draft.sources, "报价来源")
        val passPlan = draft.passPlan?.let(::normalizedPassPlan)
        val recharge = draft.recharge?.let(::normalizedRecharge)

        val snapshot = store.load()
        val now = clock()
        val earlier = snapshot.offers
            .filter { it.sessionId == sessionId && it.groupKey == groupKey }
            .sortedBy { it.version }
            .lastOrNull()
        val usedOfferIds = snapshot.offers.map { it.offerId } +
            snapshot.purchases.map { it.offerSnapshot.offerId }
        val candidate = Offer(
            offerId = earlier?.offerId ?: nextId("of_", usedOfferIds),
            sessionId = sessionId,
            groupKey = groupKey,
            version = (earlier?.version ?: 0) + 1,
            selectedSpec = spec,
            deliveryKind = deliveryKind,
            title = cleanOptional(draft.title, "商品标题", 120),
            merchant = cleanOptional(draft.merchant, "商家", 120),
            channel = cleanOptional(draft.channel, "渠道", 120),
            region = cleanOptional(draft.region, "地区", 120),
            validity = cleanOptional(draft.validity, "期限", 200),
            payableMinor = payable,
            currency = currency,
            quantityValue = qtyValue,
            quantityUnit = cleanOptional(draft.quantityUnit, "数量单位", 20),
            quantityCount = count,
            comparisonKey = cleanOptional(draft.comparisonKey, "同口径条件", 200),
            sources = anchors,
            capturedAt = draft.capturedAt ?: earlier?.capturedAt ?: now,
            createdAt = now,
            updatedAt = now,
            current = true,
            passPlan = passPlan,
            recharge = recharge,
        )
        if (earlier != null) {
            val unchanged = candidate.copy(
                offerId = earlier.offerId, version = earlier.version,
                createdAt = earlier.createdAt, updatedAt = earlier.updatedAt, current = earlier.current,
            ) == earlier
            if (unchanged) return earlier
        }
        val updated = if (earlier == null) {
            snapshot.offers + candidate
        } else {
            snapshot.offers.map { if (it.offerId == earlier.offerId) it.copy(current = false) else it } + candidate
        }
        store.save(snapshot.copy(offers = updated))
        return candidate
    }

    @Synchronized
    fun listOffers(sessionId: String): List<Offer> =
        store.load().offers
            .filter { it.sessionId == sessionId && it.current && it.groupKey in activeGroupKeys(sessionId) }
            .sortedWith(compareBy<Offer> { it.groupKey }.thenBy { it.offerId })

    // ------------------------------------------------------------------ M4

    @Synchronized
    fun savePurchase(sessionId: String, draft: PurchaseDraft): Purchase {
        val requestId = draft.requestId.trim()
        if (requestId.isEmpty() || requestId.length > MAX_REQUEST_ID) invalid("requestId 不能为空且最多 $MAX_REQUEST_ID 字")
        val snapshot = store.load()
        val existing = snapshot.purchases.firstOrNull { it.requestId == requestId }
        if (existing != null) {
            if (existing.sessionId != sessionId ||
                existing.paidMinor != draft.paidMinor ||
                existing.offerSnapshot.offerId != draft.offerId ||
                existing.offerSnapshot.version != draft.offerVersion
            ) {
                invalid("同一 requestId 已用于不同的订单内容")
            }
            return existing
        }
    val offer = snapshot.offers.firstOrNull {
        it.sessionId == sessionId && it.offerId == draft.offerId && it.version == draft.offerVersion
    } ?: throw EngineFailure(ErrorCode.NOT_FOUND, "所选报价版本不存在，请回到选档页")
    if (!offer.current) throw EngineFailure(ErrorCode.OFFER_CHANGED, "所选报价已有新版本，请回到选档页确认")
    if (offer.groupKey !in activeGroupKeys(sessionId)) {
        throw EngineFailure(ErrorCode.OFFER_CHANGED, "所选报价所属商品组已无材料，请重新选择档位")
    }
        if (draft.paidMinor < 0) invalid("实付不能为负")
        val currency = draft.currency?.trim()?.uppercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }
            ?: offer.currency ?: invalid("报价没有币种，不能保存订单")
        if (!CURRENCY.matches(currency)) invalid("币种要是 3 位大写字母，例如 CNY")
        val purchasedAt = draft.purchasedAt ?: clock()
        if (purchasedAt < 0) invalid("购买时间不能为负")

        val qtyValue = cleanOptional(draft.quantityValue, "数量", 40) ?: offer.quantityValue
        val qtyUnit = cleanOptional(draft.quantityUnit, "数量单位", 20) ?: offer.quantityUnit
        val qtyCount = draft.quantityCount ?: offer.quantityCount
        if (qtyCount < 1) invalid("实际数量份数必须大于 0")
        if (qtyValue != null && !QUANTITY.matches(qtyValue)) invalid("实际数量格式无效")
        val key = cleanOptional(draft.comparisonKey, "同口径条件", 200) ?: offer.comparisonKey
        val evidence = validatedAnchors(sessionId, draft.evidence, "实付凭据")
        val orderNo = cleanOptional(draft.sourceOrderNo, "来源订单号", 120)
        val lineNo = cleanOptional(draft.sourceLineNo, "来源订单行号", 60)

        val duplicate = possibleDuplicate(
            snapshot, offer, purchasedAt, draft.paidMinor, qtyValue, qtyUnit, qtyCount, orderNo, lineNo,
        )
        val now = clock()
        val purchase = Purchase(
            purchaseId = nextId("pu_", snapshot.purchases.map { it.purchaseId }),
            sessionId = sessionId,
            requestId = requestId,
            offerSnapshot = offer,
            paidMinor = draft.paidMinor,
            currency = currency,
            quantityValue = qtyValue,
            quantityUnit = qtyUnit,
            quantityCount = qtyCount,
            comparisonKey = key,
            feeScope = cleanOptional(draft.feeScope, "费用范围", 120),
            purchasedAt = purchasedAt,
            sourceOrderNo = orderNo,
            sourceLineNo = lineNo,
            evidence = evidence,
            note = cleanOptional(draft.note, "订单备注", 500),
            createdAt = now,
            duplicateOf = duplicate?.purchaseId,
            sourceAvailable = true,
        )
        store.save(snapshot.copy(purchases = snapshot.purchases + purchase))
        return purchase
    }

    /**
     * M4 无会话补录旧单：不关联任何会话 / 报价版本，只保存用户自述的购买事实快照。
     *
     * 写进同一份 `journey/state.json` 的 `purchases`：`manual=true`、`sessionId=""`、
     * `offerSnapshot.groupKey="MANUAL"`、`sourceAvailable=false`、`evidence` 为空。
     * 因为共用 purchases 列表，T2 同口径比价（[comparePaid]）、[deletePurchase] 的级联删除、
     * 履约 [appendOutcome]、[getDecision] 的历史提示都自然适用。
     */
    @Synchronized
    fun recordManualPurchase(draft: ManualPurchaseDraft): Purchase {
        val requestId = draft.requestId.trim()
        if (requestId.isEmpty() || requestId.length > MAX_REQUEST_ID) {
            invalid("requestId 不能为空且最多 $MAX_REQUEST_ID 字")
        }
        val snapshot = store.load()
        val existing = snapshot.purchases.firstOrNull { it.requestId == requestId }
        if (existing != null) {
            if (!sameManualContent(existing, draft)) invalid("同一 requestId 已用于不同的订单内容")
            return existing
        }

        val title = clean(draft.title, "商品或服务标题", 120) ?: invalid("补录旧单必须填写商品或服务标题")
        val merchant = cleanOptional(draft.merchant, "商家", 120)
        val spec = cleanOptional(draft.selectedSpec, "档位或规格", 120) ?: title
        val deliveryKind = draft.deliveryKind.trim().uppercase(Locale.ROOT).ifEmpty { "UNKNOWN" }
        if (deliveryKind !in DELIVERY_KINDS) invalid("不认识的交付方式：$deliveryKind")
        val currency = draft.currency.trim().uppercase(Locale.ROOT).ifEmpty { "CNY" }
        if (!CURRENCY.matches(currency)) invalid("币种要是 3 位大写字母，例如 CNY")
        if (draft.paidMinor < 0) invalid("实付不能为负")
        val purchasedAt = draft.purchasedAt ?: clock()
        if (purchasedAt < 0) invalid("购买时间不能为负")
        val qtyValue = cleanOptional(draft.quantityValue, "数量", 40)
        if (qtyValue != null && !QUANTITY.matches(qtyValue)) invalid("数量格式必须是非负十进制数，例如 800 或 0.5")
        val qtyUnit = cleanOptional(draft.quantityUnit, "数量单位", 20)
        if (draft.quantityCount < 1) invalid("数量份数必须大于 0")
        val key = cleanOptional(draft.comparisonKey, "同口径条件", 200)
        val feeScope = cleanOptional(draft.feeScope, "费用范围", 120)
        val validity = cleanOptional(draft.validity, "期限", 200)
        val orderNo = cleanOptional(draft.sourceOrderNo, "来源订单号", 120)
        val lineNo = cleanOptional(draft.sourceLineNo, "来源订单行号", 60)
        val note = cleanOptional(draft.note, "订单备注", 500)
        val now = clock()

        val usedOfferIds = snapshot.offers.map { it.offerId } +
            snapshot.purchases.map { it.offerSnapshot.offerId }
        val manualSnapshot = Offer(
            offerId = nextId("of_", usedOfferIds),
            sessionId = "",
            groupKey = "MANUAL",
            version = 1,
            selectedSpec = spec,
            deliveryKind = deliveryKind,
            title = title,
            merchant = merchant,
            channel = null,
            region = null,
            validity = validity,
            payableMinor = draft.paidMinor,
            currency = currency,
            quantityValue = qtyValue,
            quantityUnit = qtyUnit,
            quantityCount = draft.quantityCount,
            comparisonKey = key,
            sources = emptyList(),
            capturedAt = purchasedAt,
            createdAt = now,
            updatedAt = now,
            current = true,
        )
        val duplicate = possibleDuplicate(
            snapshot, manualSnapshot, purchasedAt, draft.paidMinor, qtyValue, qtyUnit,
            draft.quantityCount, orderNo, lineNo,
        )
        val purchase = Purchase(
            purchaseId = nextId("pu_", snapshot.purchases.map { it.purchaseId }),
            sessionId = "",
            requestId = requestId,
            offerSnapshot = manualSnapshot,
            paidMinor = draft.paidMinor,
            currency = currency,
            quantityValue = qtyValue,
            quantityUnit = qtyUnit,
            quantityCount = draft.quantityCount,
            comparisonKey = key,
            feeScope = feeScope,
            purchasedAt = purchasedAt,
            sourceOrderNo = orderNo,
            sourceLineNo = lineNo,
            evidence = emptyList(),
            note = note,
            createdAt = now,
            duplicateOf = duplicate?.purchaseId,
            sourceAvailable = false,
            manual = true,
        )
        store.save(snapshot.copy(purchases = snapshot.purchases + purchase))
        return purchase
    }

    @Synchronized
    fun listPurchases(sessionId: String?): List<Purchase> {
        val purchases = store.load().purchases
        return (if (sessionId == null) purchases else purchases.filter { it.sessionId == sessionId })
            .sortedWith(compareByDescending<Purchase> { it.purchasedAt }.thenByDescending { it.purchaseId })
    }

    @Synchronized
    fun getPurchase(purchaseId: String): Purchase =
        store.load().purchases.firstOrNull { it.purchaseId == purchaseId }
            ?: throw EngineFailure(ErrorCode.NOT_FOUND, "订单不存在：$purchaseId")

    @Synchronized
    fun appendOutcome(purchaseId: String, draft: OutcomeDraft): OutcomeEvent {
        val snapshot = store.load()
        if (snapshot.purchases.none { it.purchaseId == purchaseId }) {
            throw EngineFailure(ErrorCode.NOT_FOUND, "订单不存在：$purchaseId")
        }
        val requestId = draft.requestId?.trim()?.takeIf { it.isNotEmpty() }
        if (requestId != null) {
            val existing = snapshot.outcomes.firstOrNull { it.requestId == requestId }
            if (existing != null) {
                if (existing.purchaseId != purchaseId) invalid("requestId 已用于其他订单的履约事件")
                return existing
            }
        }
        val commitment = clean(draft.commitment, "承诺项", 200) ?: invalid("必须写明承诺项")
        val actual = draft.actualResult.trim()
        if (actual.length > 500) invalid("实际结果最多 500 字")
        val status = draft.status.trim().uppercase(Locale.ROOT).ifEmpty { "PENDING" }
        if (status !in OUTCOME_STATUSES) invalid("不认识的履约状态：$status")
        if (status != "PENDING" && actual.isEmpty()) invalid("非待核对状态必须填写实际结果")
        val provenance = draft.provenance.trim().uppercase(Locale.ROOT).ifEmpty { "USER_NOTE" }
        if (provenance !in PROVENANCES) invalid("不认识的来源标记：$provenance")
        val occurredAt = draft.occurredAt ?: clock()
        if (occurredAt < 0) invalid("履约时间不能为负")
        if (draft.refundMinor != null && draft.refundMinor < 0) invalid("退款金额不能为负")
        val corrected = draft.correctsOutcomeId?.trim()?.takeIf { it.isNotEmpty() }
        if (corrected != null &&
            snapshot.outcomes.none { it.outcomeId == corrected && it.purchaseId == purchaseId }
        ) {
            throw EngineFailure(ErrorCode.NOT_FOUND, "被纠正的履约事件不存在：$corrected")
        }
        val evidence = validatedAnchors(snapshot.purchases.first { it.purchaseId == purchaseId }.sessionId,
            draft.evidence, "履约凭据")
        val now = clock()
        val event = OutcomeEvent(
            outcomeId = nextId("oe_", snapshot.outcomes.map { it.outcomeId }),
            purchaseId = purchaseId,
            requestId = requestId,
            commitment = commitment,
            actualResult = actual,
            status = status,
            occurredAt = occurredAt,
            refundMinor = draft.refundMinor,
            provenance = provenance,
            note = cleanOptional(draft.note, "履约备注", 500),
            evidence = evidence,
            createdAt = now,
            correctsOutcomeId = corrected,
            refundSettled = draft.refundSettled,
        )
        store.save(snapshot.copy(outcomes = snapshot.outcomes + event))
        return event
    }

    @Synchronized
    fun listOutcomes(purchaseId: String): List<OutcomeEvent> {
        val snapshot = store.load()
        if (snapshot.purchases.none { it.purchaseId == purchaseId }) {
            throw EngineFailure(ErrorCode.NOT_FOUND, "订单不存在：$purchaseId")
        }
        return snapshot.outcomes.filter { it.purchaseId == purchaseId }
            .sortedWith(compareBy<OutcomeEvent> { it.createdAt }.thenBy { it.outcomeId })
    }

    @Synchronized
    fun deletePurchase(purchaseId: String) {
        val snapshot = store.load()
        if (snapshot.purchases.none { it.purchaseId == purchaseId }) {
            throw EngineFailure(ErrorCode.NOT_FOUND, "订单不存在：$purchaseId")
        }
        val removedOutcomes = snapshot.outcomes.filter { it.purchaseId == purchaseId }.map { it.outcomeId }.toSet()
        store.save(
            snapshot.copy(
                purchases = snapshot.purchases.filterNot { it.purchaseId == purchaseId },
                outcomes = snapshot.outcomes.filterNot { it.purchaseId == purchaseId },
                preferences = snapshot.preferences.filterNot {
                    it.sourcePurchaseId == purchaseId ||
                        (it.sourceOutcomeId != null && it.sourceOutcomeId in removedOutcomes)
                },
            ),
        )
    }

    /**
     * 删除会话时：本次需求与报价删除；订单的报价快照保留必要自填事实，但清掉失效原文出处并标记
     * sourceAvailable=false；其履约事件保留，凭据清空；依赖这些来源事件的偏好删除。
     */
    @Synchronized
    fun onSessionDeleted(sessionId: String) {
        val snapshot = store.load()
        val affected = snapshot.purchases.filter { it.sessionId == sessionId }
        if (affected.isEmpty() && snapshot.intents.none { it.sessionId == sessionId } &&
            snapshot.offers.none { it.sessionId == sessionId }
        ) return
        val purchaseIds = affected.map { it.purchaseId }.toSet()
        val outcomeIds = snapshot.outcomes.filter { it.purchaseId in purchaseIds }.map { it.outcomeId }.toSet()
        store.save(
            snapshot.copy(
                intents = snapshot.intents.filterNot { it.sessionId == sessionId },
                offers = snapshot.offers.filterNot { it.sessionId == sessionId },
                purchases = snapshot.purchases.map {
                    if (it.sessionId == sessionId) {
                        it.copy(
                            offerSnapshot = it.offerSnapshot.copy(sources = emptyList()),
                            evidence = emptyList(),
                            sourceAvailable = false,
                        )
                    } else it
                },
                outcomes = snapshot.outcomes.map {
                    if (it.purchaseId in purchaseIds) it.copy(evidence = emptyList()) else it
                },
                preferences = snapshot.preferences.filterNot {
                    (it.sourcePurchaseId != null && it.sourcePurchaseId in purchaseIds) ||
                        (it.sourceOutcomeId != null && it.sourceOutcomeId in outcomeIds)
                },
            ),
        )
    }

    // ------------------------------------------------------------------ M5

    @Synchronized
    fun listPreferences(includeRevoked: Boolean): List<Preference> {
        val all = store.load().preferences
        return (if (includeRevoked) all else all.filter { it.active && it.authorized })
            .sortedWith(compareBy<Preference> { it.createdAt }.thenBy { it.preferenceId })
    }

    @Synchronized
    fun savePreference(sessionId: String, draft: PreferenceDraft): Preference {
        if (!draft.authorized) {
            throw EngineFailure(ErrorCode.PREFERENCE_UNAUTHORIZED, "用户没有选择「以后提醒」，不能保存长期偏好")
        }
        val condition = clean(draft.condition, "关注条件", 60)
            ?: invalid("必须写明关注条件")
        val reminder = clean(draft.reminder, "提醒话术", 200)
            ?: invalid("必须写明提醒话术")
        val scope = draft.scope.trim().uppercase(Locale.ROOT).ifEmpty { "ANY" }
        if (scope !in PREFERENCE_SCOPES) invalid("不认识的偏好适用范围：$scope")
        val snapshot = store.load()
        val requestId = draft.requestId?.trim()?.takeIf { it.isNotEmpty() }
        if (requestId != null) {
            val existing = snapshot.preferences.firstOrNull { it.requestId == requestId }
            if (existing != null) return existing
        }
        var sourcePurchase = draft.sourcePurchaseId?.trim()?.takeIf { it.isNotEmpty() }
        val sourceOutcome = draft.sourceOutcomeId?.trim()?.takeIf { it.isNotEmpty() }
        if (sourceOutcome != null) {
            val outcome = snapshot.outcomes.firstOrNull { it.outcomeId == sourceOutcome }
                ?: throw EngineFailure(ErrorCode.NOT_FOUND, "来源履约事件不存在：$sourceOutcome")
            if (sourcePurchase != null && sourcePurchase != outcome.purchaseId) {
                invalid("来源订单与来源履约事件不匹配")
            }
            sourcePurchase = outcome.purchaseId
        }
        if (sourcePurchase == null) invalid("长期偏好必须能指回来源事件")
        if (snapshot.purchases.none { it.purchaseId == sourcePurchase }) {
            throw EngineFailure(ErrorCode.NOT_FOUND, "来源订单不存在：$sourcePurchase")
        }
        val natural = snapshot.preferences.firstOrNull {
            it.active && it.authorized && it.sessionId == sessionId &&
                it.condition == condition && it.reminder == reminder && it.scope == scope &&
                it.sourcePurchaseId == sourcePurchase && it.sourceOutcomeId == sourceOutcome
        }
        if (natural != null) return natural
        val now = clock()
        val preference = Preference(
            preferenceId = nextId("pf_", snapshot.preferences.map { it.preferenceId }),
            sessionId = sessionId,
            condition = condition,
            reminder = reminder,
            scope = scope,
            sourcePurchaseId = sourcePurchase,
            sourceOutcomeId = sourceOutcome,
            authorized = true,
            active = true,
            requestId = requestId,
            createdAt = now,
            updatedAt = now,
            revokedAt = null,
        )
        store.save(snapshot.copy(preferences = snapshot.preferences + preference))
        return preference
    }

    @Synchronized
    fun revokePreference(preferenceId: String): Preference {
        val snapshot = store.load()
        val target = snapshot.preferences.firstOrNull { it.preferenceId == preferenceId }
            ?: throw EngineFailure(ErrorCode.NOT_FOUND, "偏好不存在：$preferenceId")
        if (!target.active) return target
        val now = clock()
        val updated = target.copy(active = false, revokedAt = now, updatedAt = now)
        store.save(snapshot.copy(preferences = snapshot.preferences.map { if (it.preferenceId == preferenceId) updated else it }))
        return updated
    }

    // ------------------------------------------------------------------ M3

    @Synchronized
    fun getDecision(
        sessionId: String,
        offerId: String?,
        offerVersion: Int?,
        purchaseId: String?,
    ): Decision {
        val snapshot = store.load()
        val offer = pickOffer(snapshot, sessionId, offerId, offerVersion)
        val intent = snapshot.intents.firstOrNull { it.sessionId == sessionId }
        val items = mutableListOf<DecisionItem>()
        val seenItemKeys = mutableSetOf<String>()
        fun addOnce(key: String, item: DecisionItem) {
            if (seenItemKeys.add(key)) items += item
        }

        // 1) 本次硬条件：超预算 / 用途门槛低于参考要求 / 本次必需条件没写。
        if (intent != null && intent.budgetMinor != null && offer.payableMinor != null &&
            offer.currency == intent.currency &&
            offer.payableMinor > intent.budgetMinor
        ) {
            items += DecisionItem(
                itemId = "", kind = "INTENT_CONFLICT", priority = 1, title = "超出本次预算",
                detail = "本次预算 ${money(intent.budgetMinor, intent.currency)}，所选档位 ${money(offer.payableMinor, offer.currency)}",
                anchors = offer.sources, suggestion = "换一个档位或调整预算", groupKey = offer.groupKey,
            )
        }

        val precaution = runCatching { loadPrecaution(sessionId) }.getOrNull()
        val pg = precaution?.groups?.firstOrNull { it.groupKey == offer.groupKey }
        if (precaution != null && pg != null) {
            val dims = precaution.sessionDimensions.associateBy { it.dimId }
            for (check in pg.checks) {
                val dim = dims[check.dimId] ?: continue
                // T3 充值不问运费/物流/保修/成色：即使模型提示层多给了这类维度，也不出条。
                if (offer.deliveryKind == "RECHARGE" && NON_RECHARGE_DIM.containsMatchIn(dim.name)) continue
                val anchors = anchorsOf(check.materialId, check.quote, check.box)
                if (check.requirement?.verdict == "BELOW") {
                    val r = check.requirement
                    addOnce("INTENT_CONFLICT|DIM|${check.dimId}", DecisionItem(
                        itemId = "", kind = "INTENT_CONFLICT", priority = 1, title = dim.name,
                        detail = "本次用途的参考要求：${r.metric} ${r.requiredValue}；所选档位材料里是 ${r.actualValue ?: "未提供"}，可能不足",
                        anchors = anchors, suggestion = dim.ask ?: "向商家确认 ${dim.name}",
                        groupKey = offer.groupKey,
                    ))
                }
                if (!check.issue.isNullOrBlank()) {
                    addOnce("ISSUE|${check.dimId}", DecisionItem(
                        itemId = "", kind = "ISSUE", priority = 4, title = dim.name,
                        detail = check.issue!!.trim(), anchors = anchors,
                        suggestion = dim.ask, groupKey = offer.groupKey,
                    ))
                }
                if (check.status == "ABSENT" || check.status == "UNVERIFIABLE") {
                    addOnce("MISSING|${check.dimId}", DecisionItem(
                        itemId = "", kind = "MISSING", priority = 4, title = dim.name,
                        detail = if (check.status == "ABSENT") "所选档位的材料没写这一项" else "所选材料无法核对这一项",
                        anchors = anchors, suggestion = dim.ask, groupKey = offer.groupKey,
                    ))
                }
            }
            for (extra in pg.extraChecks) {
                if (offer.deliveryKind == "RECHARGE" && NON_RECHARGE_DIM.containsMatchIn(extra.name)) continue
                val anchors = anchorsOf(extra.materialId, extra.quote, extra.box)
                if (!extra.issue.isNullOrBlank()) {
                    addOnce("ISSUE|EXTRA|${extra.name}", DecisionItem(
                        itemId = "", kind = "ISSUE", priority = 4, title = extra.name,
                        detail = extra.issue!!.trim(), anchors = anchors, suggestion = extra.why,
                        groupKey = offer.groupKey,
                    ))
                }
                if (extra.status == "ABSENT" || extra.status == "UNVERIFIABLE") {
                    addOnce("MISSING|EXTRA|${extra.name}", DecisionItem(
                        itemId = "", kind = "MISSING", priority = 4, title = extra.name,
                        detail = if (extra.status == "ABSENT") "所选档位的材料没写这一项" else "所选材料无法核对这一项",
                        anchors = anchors, suggestion = extra.why, groupKey = offer.groupKey,
                    ))
                }
            }
            for (condition in intent?.requiredConditions.orEmpty()) {
                val dim = precaution.sessionDimensions.firstOrNull { matchesName(it.name, condition) } ?: continue
                val check = pg.checks.firstOrNull { it.dimId == dim.dimId } ?: continue
                if (check.status != "PRESENT") {
                    addOnce("INTENT_CONFLICT|DIM|${dim.dimId}", DecisionItem(
                        itemId = "", kind = "INTENT_CONFLICT", priority = 1, title = dim.name,
                        detail = "本次必需条件「$condition」在所选档位" +
                            (if (check.status == "ABSENT") "的材料里没写" else "的材料里无法核对"),
                        anchors = anchorsOf(check.materialId, check.quote, check.box),
                        suggestion = dim.ask ?: "先问清「$condition」", groupKey = offer.groupKey,
                    ))
                } else if (isExplicitNonePoint(sessionId, check.materialId, check.quote)) {
                    // 事实来自原始 point（state=NONE），不是对 actual_value 做“不/无”字面猜测。
                    val negativeFact = check.actualValue ?: check.quote.orEmpty()
                    addOnce("INTENT_CONFLICT|DIM|${dim.dimId}", DecisionItem(
                        itemId = "", kind = "INTENT_CONFLICT", priority = 1, title = dim.name,
                        detail = "本次必需条件「$condition」被所选档位材料明确否定：$negativeFact",
                        anchors = anchorsOf(check.materialId, check.quote, check.box),
                        suggestion = dim.ask ?: "换一个满足「$condition」的档位", groupKey = offer.groupKey,
                    ))
                }
            }
        }

        // 2) 适用且已授权的偏好（授权关闭时一条都不给）。
        if (intent?.usePersonalHistory != false) {
            snapshot.preferences
                .filter { it.active && it.authorized && (it.scope == "ANY" || it.scope == offer.deliveryKind) }
                .sortedWith(compareBy<Preference> { it.createdAt }.thenBy { it.preferenceId })
                .forEach { p ->
                    addOnce("PREFERENCE|${p.preferenceId}", DecisionItem(
                        itemId = "", kind = "PREFERENCE", priority = 2,
                        title = p.condition, detail = p.reminder,
                        suggestion = p.reminder, preferenceId = p.preferenceId, groupKey = offer.groupKey,
                    ))
                }
        }

        // 2.5) 购物前个人历史提示：同交付方式、同购买目标的历史订单才提示。
        // 关闭个人历史（usePersonalHistory=false）时一条都不给；从未保存过 Intent 时沿用默认 true。
        if (intent?.usePersonalHistory != false) {
            val nowMs = clock()
            val prior = snapshot.purchases
                .filter {
                    it.sessionId != offer.sessionId &&
                        it.offerSnapshot.deliveryKind == offer.deliveryKind &&
                        snapshot.outcomes.none { o -> o.purchaseId == it.purchaseId && (o.refundMinor ?: 0L) > 0L }
                }
                .sortedWith(compareByDescending<Purchase> { it.purchasedAt }.thenByDescending { it.purchaseId })
            var hinted = 0
            for (priorPurchase in prior) {
                if (hinted >= MAX_HISTORY_HINTS) break
                val history = priorPurchase.offerSnapshot
                val sameKey = offer.comparisonKey?.trim().orEmpty().let {
                    it.isNotEmpty() && it == history.comparisonKey?.trim().orEmpty()
                }
                val sameTitle = sameOfferTitle(offer.title, offer.selectedSpec, history.title, history.selectedSpec)
                if (!sameKey && !sameTitle) continue
                val sameSpec = citations.normalize(offer.selectedSpec) == citations.normalize(history.selectedSpec)
                val anchors = if (priorPurchase.sourceAvailable) {
                    (history.sources + priorPurchase.evidence).distinct()
                } else {
                    emptyList()
                }
                if (sameSpec) {
                    addOnce("REPEAT_PURCHASE|${priorPurchase.purchaseId}", DecisionItem(
                        itemId = "", kind = "REPEAT_PURCHASE", priority = 2,
                        title = "疑似重复已购",
                        detail = "你此前买过同一档位「${history.title ?: history.selectedSpec}」" +
                            "（${history.selectedSpec}），实付 ${money(priorPurchase.paidMinor, priorPurchase.currency)}。" +
                            "请先核对旧订单是否仍可用，避免重复购买。",
                        anchors = anchors,
                        suggestion = "核对旧订单是否仍有效，再决定是否重复购买",
                        groupKey = offer.groupKey,
                        relatedPurchaseId = priorPurchase.purchaseId,
                    ))
                    hinted++
                } else if (benefitStillValid(history.validity, priorPurchase.purchasedAt, nowMs)) {
                    addOnce("ACTIVE_BENEFIT|${priorPurchase.purchaseId}", DecisionItem(
                        itemId = "", kind = "ACTIVE_BENEFIT", priority = 2,
                        title = "已有同类有效权益",
                        detail = "你此前买过同款「${history.title ?: history.selectedSpec}」的另一档位" +
                            "「${history.selectedSpec}」，期限「${history.validity}」，" +
                            "实付 ${money(priorPurchase.paidMinor, priorPurchase.currency)}。" +
                            "本次所选为「${offer.selectedSpec}」，请确认旧权益是否仍在有效期。",
                        anchors = anchors,
                        suggestion = "确认旧权益是否仍在有效期，再决定是否重复购买",
                        groupKey = offer.groupKey,
                        relatedPurchaseId = priorPurchase.purchaseId,
                    ))
                    hinted++
                }
            }
        }

        // 2.6) T3 充值专项：基础到账与首充赠送待核分列，绝不合并成一个到账数；
        // 资格未写明时只标待核，不推断赠送已满足或未到账。
        if (offer.deliveryKind == "RECHARGE") {
            val r = offer.recharge
            if (r != null) {
                val base = r.baseCredit?.trim().orEmpty()
                if (base.isNotEmpty()) {
                    val paid = offer.payableMinor?.let { "；实付 ${money(it, offer.currency)}" }.orEmpty()
                    addOnce("RECHARGE_CREDIT", DecisionItem(
                        itemId = "", kind = "RECHARGE_CREDIT", priority = 3,
                        title = "基础到账",
                        detail = "付费基础到账：$base$paid。",
                        anchors = sourceAnchors(offer, base, "到账"),
                        suggestion = null,
                        groupKey = offer.groupKey,
                    ))
                }
                val bonus = r.firstTopUpBonus?.trim().orEmpty()
                if (bonus.isNotEmpty()) {
                    val condition = r.bonusCondition?.trim().orEmpty()
                    val detail = if (condition.isEmpty()) {
                        "另有首充赠送：$bonus。材料没有写明赠送资格（如首充或新用户），是否到账待核，请向商家确认。"
                    } else {
                        "另有首充赠送：$bonus；资格条件：$condition。是否符合资格、是否到账待核，请向商家确认。"
                    }
                    addOnce("RECHARGE_BONUS_PENDING", DecisionItem(
                        itemId = "", kind = "RECHARGE_BONUS_PENDING", priority = 3,
                        title = "首充赠送待核",
                        detail = detail,
                        anchors = sourceAnchors(offer, bonus, "首充", "赠"),
                        suggestion = "首充赠送需要什么资格？赠送的${bonus}什么时候到账？",
                        groupKey = offer.groupKey,
                    ))
                }
            }
        }

        // 3) 关键差异：只拿本次会话的 other current 报价比，不跨会话串承诺。
        val liveGroups = activeGroupKeys(sessionId)
        val others = snapshot.offers
            .filter { it.sessionId == sessionId && it.current && it.groupKey != offer.groupKey && it.groupKey in liveGroups }
            // P1-07：网课和充值（或实物/订阅）不是同一个购买目标，不能互相比价格、商家和期限。
            // 缺失 comparisonKey 不再当作「同目标」放行：要么双方同键，要么有同商品标题的兜底证据。
            .filter { comparableTarget(offer, it) }
            .sortedBy { it.offerId }
        for (other in others) {
            for (field in DIFF_FIELDS) {
                val selectedValue = offerField(offer, field)
                val otherValue = offerField(other, field)
                if (selectedValue == otherValue) continue
                // 只把能支持「这一字段」的原文挂到这一条差异上；报价里没附该字段依据时，
                // 明说可能为手填，而不是把别的字段（例如价格/期限）的引文反复贴过来冒充依据。
                val selectedAnchors = fieldAnchors(offer, field)
                val otherAnchors = fieldAnchors(other, field)
                fun shown(value: String?, anchors: List<Anchor>): String = when {
                    value == null -> "未写"
                    anchors.isEmpty() -> "$value（未附原文依据，可能为手填）"
                    else -> value
                }
                val anchors = (selectedAnchors + otherAnchors).distinct()
                addOnce("DIFFERENCE|${other.groupKey}|${field.name}", DecisionItem(
                    itemId = "", kind = "DIFFERENCE", priority = 3, title = field.title,
                    detail = "所选：${shown(selectedValue, selectedAnchors)}；${other.selectedSpec}：${shown(otherValue, otherAnchors)}",
                    anchors = anchors, groupKey = offer.groupKey,
                ))
            }
        }

        val sorted = items.sortedBy { it.priority }
        val finalItems = sorted.mapIndexed { i, item -> item.copy(itemId = "di_${(i + 1).toString().padStart(4, '0')}") }
        val comparison = if (purchaseId != null) {
            comparePaid(sessionId, offer.offerId, offer.version, purchaseId)
        } else null
        return Decision(
            sessionId = sessionId,
            offerId = offer.offerId,
            offerVersion = offer.version,
            groupKey = offer.groupKey,
            intent = intent,
            items = finalItems,
            hasMore = finalItems.size > 3,
            comparison = comparison,
            passEstimate = offer.passPlan?.let(PassEstimator::estimate),
        )
    }

    @Synchronized
    fun comparePaid(sessionId: String, offerId: String, offerVersion: Int, purchaseId: String?): PriceComparison {
        val snapshot = store.load()
        val offer = snapshot.offers.firstOrNull {
            it.sessionId == sessionId && it.offerId == offerId && it.version == offerVersion
        } ?: throw EngineFailure(ErrorCode.NOT_FOUND, "所选报价版本不存在：$offerId@$offerVersion")
        if (!offer.current) throw EngineFailure(ErrorCode.OFFER_CHANGED, "所选报价已有新版本，请回到选档页确认")
        if (offer.groupKey !in activeGroupKeys(sessionId)) {
            throw EngineFailure(ErrorCode.OFFER_CHANGED, "所选报价所属商品组已无材料，请重新选择档位")
        }
        val intent = snapshot.intents.firstOrNull { it.sessionId == sessionId }
        val chosen = if (purchaseId != null) {
            snapshot.purchases.firstOrNull { it.purchaseId == purchaseId }
                ?: throw EngineFailure(ErrorCode.NOT_FOUND, "订单不存在：$purchaseId")
        } else {
            // 自动匹配只认同 comparisonKey 的订单；没有就如实说没有，不拿别的品类的订单来制造一个「不可比」。
            snapshot.purchases
                .filter { it.comparisonKey != null && it.comparisonKey == offer.comparisonKey }
                .maxWithOrNull(compareBy<Purchase> { it.purchasedAt }.thenBy { it.purchaseId })
        }
        val refund = chosen?.let { refundState(snapshot, it.purchaseId) }
        // 已结清退款从上次实付中扣除，后续单位价 / 总价差 / 涨跌幅都用净实付算。
        val netPaid: Long? = chosen?.let { p -> maxOf(0L, p.paidMinor - (refund?.settledRefundMinor ?: 0L)) }

        fun refuse(reason: String): PriceComparison = PriceComparison(
            comparable = false, reasons = listOf(reason),
            sessionId = sessionId, offerId = offer.offerId, offerVersion = offer.version,
            purchaseId = chosen?.purchaseId, currency = offer.currency ?: chosen?.currency,
            currentTotalMinor = offer.payableMinor, previousTotalMinor = netPaid,
            currentAnchors = offer.sources, previousAnchors = chosen?.evidence.orEmpty(),
        )

        if (intent?.usePersonalHistory == false) return refuse("已关闭个人历史对照")
        if (chosen == null) return refuse(if (purchaseId == null) "暂无同口径历史订单" else "没有可比较的本人历史订单")
        val previousPaid = netPaid ?: chosen.paidMinor
        val reasons = mutableListOf<String>()
        if (refund?.unsettled == true) {
            // 只有 refundMinor>0 且仍未结清的退款才拒算；追加 refundSettled=true 的结清事件后恢复比价。
            reasons += "该订单有退款记录，退款未结清前暂不比较单位价"
        }
        if (refund != null && refund.settledRefundMinor > 0L && chosen.paidMinor - refund.settledRefundMinor <= 0L) {
            reasons += "该订单已全额退款，不能再比较单位价"
        }
        val curKey = offer.comparisonKey?.trim()
        val prevKey = chosen.comparisonKey?.trim()
        when {
            curKey.isNullOrEmpty() || prevKey.isNullOrEmpty() -> reasons += "缺少同口径条件（属性/权益范围），不能比较"
            curKey != prevKey -> reasons += "同口径条件不同，不能比较（本次「$curKey」/ 上次「$prevKey」）"
        }
        val curCurrency = offer.currency?.trim()
        val prevCurrency = chosen.currency.trim()
        when {
            curCurrency.isNullOrEmpty() || prevCurrency.isEmpty() -> reasons += "缺少币种，不能比较"
            curCurrency != prevCurrency -> reasons += "币种不同（$curCurrency / $prevCurrency），不能比较"
        }
        if (offer.payableMinor == null) reasons += "本次应付金额未知，不能比较"
        val curQty = PriceCalculator.quantityOf(offer.quantityValue, offer.quantityUnit, offer.quantityCount, "本次")
        val prevQty = PriceCalculator.quantityOf(chosen.quantityValue, chosen.quantityUnit, chosen.quantityCount, "上次")
        curQty.problem?.let { reasons += it }
        prevQty.problem?.let { reasons += it }
        if (curQty.spec != null && prevQty.spec != null && curQty.spec.dimension != prevQty.spec.dimension) {
            reasons += "单位不可换算（${offer.quantityUnit} / ${chosen.quantityUnit}），不能比较"
        }
        if (reasons.isNotEmpty()) {
            return PriceComparison(
                comparable = false, reasons = reasons,
                sessionId = sessionId, offerId = offer.offerId, offerVersion = offer.version,
                purchaseId = chosen.purchaseId, currency = curCurrency ?: prevCurrency,
                currentTotalMinor = offer.payableMinor, previousTotalMinor = previousPaid,
                currentAnchors = offer.sources, previousAnchors = chosen.evidence,
            )
        }

        // 到这里 curQty / prevQty 都有效，且同币种同口径同单位维度。
        val curSpec = curQty.spec!!
        val currentAmount = offer.payableMinor!!
        val calc = PriceCalculator.compare(currentAmount, curQty, previousPaid, prevQty)
            ?: return refuse("上次单位价为 0，不能计算涨跌幅")
        val moneyWord = currencyText(curCurrency!!)
        val unitLabel = "$moneyWord/${curSpec.displayName}"
        val curQtyText = quantityText(offer.quantityValue!!, offer.quantityUnit!!, offer.quantityCount)
        val prevQtyText = quantityText(chosen.quantityValue!!, chosen.quantityUnit!!, chosen.quantityCount)
        val curText = yuan(currentAmount)
        val prevText = yuan(previousPaid)
        val deltaAbs = calc.deltaRaw.abs().setScale(2, RoundingMode.HALF_UP).toPlainString()
        val pctAbs = calc.percentRaw.abs().setScale(2, RoundingMode.HALF_UP).toPlainString()
        val move = when {
            calc.deltaRaw.signum() > 0 -> "单位价多 $deltaAbs $moneyWord，上升 $pctAbs%。"
            calc.deltaRaw.signum() < 0 -> "单位价少 $deltaAbs $moneyWord，下降 $pctAbs%。"
            else -> "单位价持平。"
        }
        val previousLine = if (refund != null && refund.settledRefundMinor > 0L) {
            "上次原实付 ${yuan(chosen.paidMinor)} ${moneyWord}，已结清退款 ${yuan(refund.settledRefundMinor)} ${moneyWord}，" +
                "净实付 ${prevText} ${moneyWord} ÷ (${prevQtyText}) = ${calc.previousText} ${unitLabel}"
        } else {
            "上次 ${prevText} ${moneyWord} ÷ (${prevQtyText}) = ${calc.previousText} ${unitLabel}"
        }
        val formula = "本次 ${curText} ${moneyWord} ÷ ${curQtyText} = ${calc.currentText} ${unitLabel}；" +
            "$previousLine；$move"
        return PriceComparison(
            comparable = true,
            reasons = emptyList(),
            sessionId = sessionId,
            offerId = offer.offerId,
            offerVersion = offer.version,
            purchaseId = chosen.purchaseId,
            currency = curCurrency,
            currentTotalMinor = currentAmount,
            previousTotalMinor = previousPaid,
            totalDeltaMinor = currentAmount - previousPaid,
            currentUnitPrice = calc.currentText,
            previousUnitPrice = calc.previousText,
            deltaUnitPrice = calc.deltaText,
            deltaPercent = "$pctAbs%",
            unitLabel = unitLabel,
            formula = formula,
            currentQuantity = curQtyText,
            previousQuantity = prevQtyText,
            currentAnchors = offer.sources,
            previousAnchors = chosen.evidence,
        )
    }

    // ------------------------------------------------------------------ helpers

    /** 只做去空白：剩余周数 / 计划每周次数是否可算由 [PassEstimator] 给原因，不在保存报价时拒。 */
    private fun normalizedPassPlan(p: PassPlan): PassPlan {
        if ((p.remainingWeeks?.length ?: 0) > 24 || (p.plannedPerWeek?.length ?: 0) > 24) {
            invalid("剩余周数或计划每周次数过长")
        }
        return p.copy(
            remainingWeeks = p.remainingWeeks?.trim()?.takeIf { it.isNotEmpty() },
            plannedPerWeek = p.plannedPerWeek?.trim()?.takeIf { it.isNotEmpty() },
        )
    }

    private fun normalizedRecharge(r: RechargeInfo): RechargeInfo = RechargeInfo(
        baseCredit = cleanOptional(r.baseCredit, "基础到账", 120),
        firstTopUpBonus = cleanOptional(r.firstTopUpBonus, "首充赠送", 120),
        bonusCondition = cleanOptional(r.bonusCondition, "赠送资格", 200),
    )

    /**
     * 同一 requestId 的补录内容是否完全相同（逐项按落盘口径比较，不含自动生成的 id / 时间）。
     *
     * 用于幂等：同内容重试返回原单；同 ID 改内容报 E_INVALID_ACTION（与 savePurchase 一致）。
     */
    private fun sameManualContent(existing: Purchase, draft: ManualPurchaseDraft): Boolean {
        if (!existing.manual) return false
        val snap = existing.offerSnapshot
        fun opt(raw: String?): String? = raw?.trim()?.takeIf { it.isNotEmpty() }
        val title = draft.title.trim()
        val expectedPaidAt = draft.purchasedAt ?: existing.purchasedAt
        return existing.paidMinor == draft.paidMinor &&
            existing.currency == draft.currency.trim().uppercase(Locale.ROOT).ifEmpty { "CNY" } &&
            snap.title == title &&
            snap.merchant == opt(draft.merchant) &&
            snap.selectedSpec == (opt(draft.selectedSpec) ?: title) &&
            snap.deliveryKind == draft.deliveryKind.trim().uppercase(Locale.ROOT).ifEmpty { "UNKNOWN" } &&
            existing.quantityValue == opt(draft.quantityValue) &&
            existing.quantityUnit == opt(draft.quantityUnit) &&
            existing.quantityCount == draft.quantityCount &&
            existing.comparisonKey == opt(draft.comparisonKey) &&
            existing.feeScope == opt(draft.feeScope) &&
            snap.validity == opt(draft.validity) &&
            existing.purchasedAt == expectedPaidAt &&
            existing.sourceOrderNo == opt(draft.sourceOrderNo) &&
            existing.sourceLineNo == opt(draft.sourceLineNo) &&
            existing.note == opt(draft.note)
    }

    /**
     * 上一笔同类权益是否还可能有效：优先按 `validity` 里可解析的「N 天/周/月/年」从购买时间起算；
     * 解析不到期限词时只能交给用户核对（返回 true，详情里已提示确认旧权益）。
     * 永久 / 长期 / 终身直接算仍有效。
     */
    private fun benefitStillValid(validity: String?, purchasedAt: Long, now: Long): Boolean {
        if (validity.isNullOrBlank()) return false
        if (Regex("永久|长期|终身").containsMatchIn(validity)) return true
        val hit = Regex("(\\d+)\\s*(天|日|周|个月|月|年)").find(validity) ?: return true
        val n = hit.groupValues[1].toLongOrNull() ?: return true
        val days = when (hit.groupValues[2]) {
            "天", "日" -> n
            "周" -> n * 7
            "个月", "月" -> n * 30
            "年" -> n * 365
            else -> return true
        }
        return purchasedAt + days * 86_400_000L >= now
    }

    /** 报价来源里能支持某个专项条目的原文块：至少一个关键词（归一化后）出现在 quote 中。 */
    private fun sourceAnchors(offer: Offer, vararg needles: String): List<Anchor> {
        val wanted = needles.filter { it.isNotBlank() }.map { citations.normalize(it) }
        if (wanted.isEmpty()) return emptyList()
        return offer.sources.filter { a ->
            val quote = citations.normalize(a.quote)
            wanted.any { quote.contains(it) }
        }.distinct()
    }

    /**
     * 一笔订单的退款状态（comparePaid 的拒算与净实付口径共用）。
     *
     * 按写入顺序（`createdAt`，同时间按 `outcomeId`）看最后一条与退款有关的事件（`refundMinor>0`
     * 或 `refundSettled=true`）：
     * - 它仍是 `refundMinor>0 && !refundSettled` → [unsettled]=true，拒算；
     * - 否则视为已结清；[settledRefundMinor] 取最后一条带 `refundMinor>0` 的退款事件金额
     *   （单条事件填当前累计退款额，不把旧记录的金额重复累加；纯结清事件不带金额时沿用之前的退款额）。
     */
    private data class RefundState(
        val unsettled: Boolean,
        val settledRefundMinor: Long = 0L,
    )

    private fun refundState(snapshot: JourneySnapshot, purchaseId: String): RefundState {
        val events = snapshot.outcomes
            .filter { it.purchaseId == purchaseId && ((it.refundMinor ?: 0L) > 0L || it.refundSettled) }
            .sortedWith(compareBy<OutcomeEvent> { it.createdAt }.thenBy { it.outcomeId })
        val last = events.lastOrNull() ?: return RefundState(unsettled = false)
        if ((last.refundMinor ?: 0L) > 0L && !last.refundSettled) {
            return RefundState(unsettled = true)
        }
        val amount = last.refundMinor?.takeIf { it > 0L }
            ?: events.asReversed().firstOrNull { (it.refundMinor ?: 0L) > 0L }?.refundMinor
            ?: 0L
        return RefundState(unsettled = false, settledRefundMinor = amount)
    }

    private fun pickOffer(snapshot: JourneySnapshot, sessionId: String, offerId: String?, version: Int?): Offer {
        val liveGroups = activeGroupKeys(sessionId)
        if (offerId == null) {
            return snapshot.offers
                .filter { it.sessionId == sessionId && it.current && it.groupKey in liveGroups }
                .maxWithOrNull(compareBy<Offer> { it.updatedAt }.thenBy { it.offerId })
                ?: throw EngineFailure(ErrorCode.OFFER_TIER_REQUIRED, "请先选择档位并确认报价")
        }
        val versions = snapshot.offers.filter { it.sessionId == sessionId && it.offerId == offerId }
        if (versions.isEmpty()) throw EngineFailure(ErrorCode.NOT_FOUND, "报价不存在：$offerId")
        val offer = if (version == null) versions.maxByOrNull { it.version }!!
        else versions.firstOrNull { it.version == version }
            ?: throw EngineFailure(ErrorCode.NOT_FOUND, "报价版本不存在：$offerId@$version")
        if (!offer.current) throw EngineFailure(ErrorCode.OFFER_CHANGED, "所选报价已有新版本，请重新选择档位")
        if (offer.groupKey !in liveGroups) {
            throw EngineFailure(ErrorCode.OFFER_CHANGED, "所选报价所属商品组已无材料，请重新选择档位")
        }
        return offer
    }

    private fun possibleDuplicate(
        snapshot: JourneySnapshot,
        offer: Offer,
        purchasedAt: Long,
        paidMinor: Long,
        qtyValue: String?,
        qtyUnit: String?,
        qtyCount: Int,
        orderNo: String?,
        lineNo: String?,
    ): Purchase? {
        if (!orderNo.isNullOrBlank() && !lineNo.isNullOrBlank()) {
            snapshot.purchases.firstOrNull {
                it.sourceOrderNo == orderNo && it.sourceLineNo == lineNo
            }?.let { return it }
        }
        val merchant = offer.merchant ?: return null
        return snapshot.purchases.firstOrNull {
            it.paidMinor == paidMinor &&
                it.purchasedAt == purchasedAt &&
                it.quantityValue == qtyValue &&
                it.quantityUnit == qtyUnit &&
                it.quantityCount == qtyCount &&
                it.offerSnapshot.merchant == merchant &&
                it.offerSnapshot.selectedSpec == offer.selectedSpec
        }
    }

    private fun groupExists(sessionId: String, groupKey: String): Boolean {
        // 空组记录仍会留在 groups.json（旧接口/撤销快照能看到），但没有 active 材料就不再是
        // 可报价的商品组。否则拆走全部材料后还能给空组确认报价，又造出无来源的对照。
        return materials.bySession(sessionId).any { it.productKey == groupKey && it.state != MaterialStore.STATE_DELETED }
    }

    /** 当前仍有 active 材料归属的商品组；空组的历史 current 报价不参与列表与差异对照。 */
    private fun activeGroupKeys(sessionId: String): Set<String> =
        materials.bySession(sessionId).mapNotNull { it.productKey?.takeIf(String::isNotBlank) }.toSet()

    private fun validatedAnchors(sessionId: String, anchors: List<Anchor>, field: String): List<Anchor> {
        return anchors.map { anchor ->
            val quote = anchor.quote.trim()
            if (quote.isEmpty()) throw EngineFailure(ErrorCode.QUOTE_MISS, "$field 的引文为空")
            if (!citations.boxValid(anchor.box)) invalid("$field 的坐标无效")
            val material = materials.material(anchor.materialId)
                ?: throw EngineFailure(ErrorCode.QUOTE_MISS, "$field 引用了不存在的材料：${anchor.materialId}")
            if (material.sessionId != sessionId || material.state == MaterialStore.STATE_DELETED) {
                throw EngineFailure(ErrorCode.QUOTE_MISS, "$field 的材料不属于本会话：${anchor.materialId}")
            }
            if (!citations.quoteExists(quote, materialTexts(material))) {
                throw EngineFailure(ErrorCode.QUOTE_MISS, "$field 的 quote 在该材料原文里找不到：${anchor.quote}")
            }
            anchor.copy(quote = quote)
        }
    }

    /** 先读 D 的 View；还没有 View 的 TEXT 材料退回它的原始行（同一行一条的建 View 口径）。 */
    private fun materialTexts(material: Material): List<String> {
        val view = File(rootDir, "views/${material.sessionId}/${material.materialId}.view.json")
        if (view.isFile) {
            runCatching {
                val root = JSONObject(view.readText(Charsets.UTF_8))
                val items = root.optJSONArray("items")
                if (items != null) {
                    val texts = (0 until items.length()).mapNotNull { i ->
                        items.optJSONObject(i)?.optString("text")?.takeIf { it.isNotEmpty() }
                    }
                    if (texts.isNotEmpty()) return texts
                }
            }
        }
        if (material.sourceKind == MaterialStore.KIND_TEXT) {
            val raw = File(rootDir, material.rawPath)
            if (raw.isFile) return raw.readText(Charsets.UTF_8).lines().filter { it.isNotBlank() }
        }
        return emptyList()
    }

    /**
     * 这条 check 的引文是否来自一个 `state=NONE` 的原始 point。
     *
     * 明确否定（「仅直播，不支持回放」）在抽取层记 NONE，经 B 的 Precaution 仍是 PRESENT；
     * 只有原始 point 明确为 NONE 才升为本次必需条件的硬冲突。VALUE / 找不到 points / 引文对不上都不猜。
     */
    private fun isExplicitNonePoint(sessionId: String, materialId: String?, quote: String?): Boolean {
        if (materialId.isNullOrBlank() || quote.isNullOrBlank()) return false
        val material = materials.material(materialId) ?: return false
        if (material.sessionId != sessionId) return false
        val file = File(File(rootDir, material.rawPath).parentFile, "${material.materialId}.points.json")
        if (!file.isFile) return false
        val doc = runCatching { PointsDoc.parse(file.readText(Charsets.UTF_8)) }.getOrNull() ?: return false
        val target = citations.normalize(quote)
        // 同一句可能同时说明两个条件。仅靠引文无法区分时，不把其中一项的否定套给另一项。
        val matches = doc.points.filter { it.quote?.let(citations::normalize) == target }
        return matches.isNotEmpty() && matches.all { it.state == "NONE" }
    }

    private fun anchorsOf(materialId: String?, quote: String?, box: List<Double>?): List<Anchor> =
        if (materialId != null && !quote.isNullOrBlank()) listOf(Anchor(materialId, box, quote)) else emptyList()

    private fun matchesName(dimName: String, condition: String): Boolean {
        val a = citations.normalize(dimName)
        val b = citations.normalize(condition)
        return a.isNotEmpty() && b.isNotEmpty() && (a.contains(b) || b.contains(a))
    }

    private fun offerField(offer: Offer, field: DiffField): String? = when (field) {
        DiffField.VALIDITY -> offer.validity?.takeIf { it.isNotBlank() }
        DiffField.PRICE -> offer.payableMinor?.let { money(it, offer.currency) }
        DiffField.SPEC -> offer.selectedSpec.takeIf { it.isNotBlank() }
        DiffField.QUANTITY -> if (offer.quantityValue != null && offer.quantityUnit != null)
            quantityText(offer.quantityValue, offer.quantityUnit, offer.quantityCount) else null
        DiffField.DELIVERY -> deliveryText(offer.deliveryKind)
        DiffField.REGION -> offer.region?.takeIf { it.isNotBlank() }
        DiffField.MERCHANT -> offer.merchant?.takeIf { it.isNotBlank() }
        DiffField.CHANNEL -> offer.channel?.takeIf { it.isNotBlank() }
    }

    /**
     * 一个报价字段对应的原文依据：只在 `Offer.sources` 里找能支持该字段值的引文。
     *
     * 这是展示用的匹配，不改写报价/来源；匹配不到就返回空，由调用方标「可能为手填」。
     */
    private fun fieldAnchors(offer: Offer, field: DiffField): List<Anchor> {
        if (offer.sources.isEmpty()) return emptyList()
        val norm = citations::normalize
        return when (field) {
            DiffField.PRICE -> {
                val minor = offer.payableMinor ?: return emptyList()
                val target = BigDecimal.valueOf(minor).movePointLeft(2)
                offer.sources.filter { anchor ->
                    priceTokensInContext(norm(anchor.quote), target)
                }
            }

            DiffField.VALIDITY -> offer.validity?.let { value ->
                offer.sources.filter { norm(it.quote).contains(norm(value)) }
            }.orEmpty()

            DiffField.SPEC -> offer.sources.filter { norm(it.quote).contains(norm(offer.selectedSpec)) }

            DiffField.QUANTITY -> {
                val value = offer.quantityValue ?: return emptyList()
                val unit = offer.quantityUnit.orEmpty()
                val target = runCatching { BigDecimal(value) }.getOrNull() ?: return emptyList()
                offer.sources.filter { anchor ->
                    val quote = norm(anchor.quote)
                    numericTokenRanges(quote, target).any { range ->
                        unit.isBlank() || unitFollows(quote, range.last + 1, norm(unit))
                    }
                }
            }

            DiffField.DELIVERY -> offer.sources.filter {
                norm(it.quote).contains(norm(deliveryText(offer.deliveryKind))) ||
                    norm(it.quote).contains(norm(offer.deliveryKind))
            }

            DiffField.REGION -> offer.region?.let { value ->
                offer.sources.filter { norm(it.quote).contains(norm(value)) }
            }.orEmpty()

            DiffField.MERCHANT -> offer.merchant?.let { value ->
                offer.sources.filter { norm(it.quote).contains(norm(value)) }
            }.orEmpty()

            DiffField.CHANNEL -> offer.channel?.let { value ->
                offer.sources.filter { norm(it.quote).contains(norm(value)) }
            }.orEmpty()
        }
    }

    /**
     * 能不能把两条 current 报价当成「同一购买目标」来对照（P1-07）。
     *
     * - 双方都写了 comparisonKey：必须一致（也仍要求同 deliveryKind）；
     * - 只有一方写了：无法证明同目标，不比较（旧实现「任一方缺键就放行」会把蛋白粉和相机放一起）；
     * - 双方都没写：退回商品标题证据。只有同款不同档位（标题同前缀）这种能确认同目标的才比，
     *   标题给不出证据或两个商品名毫不相干，就不产生 DIFFERENCE。
     */
    private fun comparableTarget(offer: Offer, other: Offer): Boolean {
        if (offer.deliveryKind != other.deliveryKind) return false
        val a = offer.comparisonKey?.trim().orEmpty()
        val b = other.comparisonKey?.trim().orEmpty()
        if (a.isNotEmpty() || b.isNotEmpty()) return a.isNotEmpty() && a == b
        val ta = offer.title?.trim().orEmpty()
        val tb = other.title?.trim().orEmpty()
        if (ta.isNotEmpty() || tb.isNotEmpty()) {
            return sameOfferTitle(ta, offer.selectedSpec, tb, other.selectedSpec)
        }
        // 没有 comparisonKey 也没有标题：仅凭档位词尾不足以证明同一购买目标，不比较。
        return false
    }

    /**
     * 双方都没写 comparisonKey 时，只在标题能证明「同一商品主体」时比较。
     *
     * 不再看公共前缀长度，也不看短词尾：同品牌前缀（如「青山户外」）相同不够，
     * 必须标题整体相同，或把各自声明的档位 [selectedSpec] 从标题里剥掉后剩下的商品
     * 主体完全相同且非空（「周末写作基础班 / 进阶班」→「周末写作」）。剥完为空说明
     * 标题本身就是商品名，不再拿它当同目标证据。
     */
    private fun sameOfferTitle(a: String?, aSpec: String, b: String?, bSpec: String): Boolean {
        if (a.isNullOrBlank() || b.isNullOrBlank()) return false
        val x = offerTitleKey(a)
        val y = offerTitleKey(b)
        if (x.isEmpty() || y.isEmpty()) return false
        if (x == y) return true
        val bx = withoutSpec(x, aSpec)
        val by = withoutSpec(y, bSpec)
        return bx.isNotEmpty() && bx == by
    }

    private fun offerTitleKey(text: String): String =
        citations.normalize(text).lowercase(Locale.ROOT)
            .replace(Regex("[【】\\[\\]（）()·|,，。；;:：/\\\\-]"), "")

    private fun withoutSpec(title: String, spec: String): String {
        val s = offerTitleKey(spec)
        if (s.isEmpty()) return title
        val at = title.indexOf(s)
        return if (at < 0) title else title.removeRange(at, at + s.length)
    }

    /** 引文里数值等于 [target] 的独立数字 token；`11` 不会匹配 `1`。 */
    private fun numericTokenRanges(text: String, target: BigDecimal): List<IntRange> =
        NUMBER_TOKEN.findAll(text)
            .filter { runCatching { BigDecimal(it.value).compareTo(target) == 0 }.getOrDefault(false) }
            .map { it.range }
            .toList()

    private fun unitFollows(text: String, at: Int, unit: String): Boolean =
        if (unit.isEmpty()) true else text.regionMatches(at, unit, 0, unit.length)

    /**
     * 价格引文必须同时满足「数值边界 + 货币单位 + 非优惠语境」。
     *
     * 「首充另赠 60 点券」里的 60 不是 60 元；「满300元减60元」的 300 是门槛、60 是减免，
     * 都不是应付。只有独立数字 token 后面紧跟元/人民币/CNY（或前面有 ¥），并且它所在
     * 分句（或最近一个「应付/实付/售价」之后）的紧跟上下文没有赠/送/返/奖/满/减/省/折/
     * 优惠/券/抵等字样，才算这一笔应付的价格依据。句子里另有「应付 240 元」时，240 自己
     * 的上下文能过。
     */
    private fun priceTokensInContext(quote: String, target: BigDecimal): Boolean {
        for (range in numericTokenRanges(quote, target)) {
            val after = quote.substring(range.last + 1)
            val hasCurrency = CURRENCY_AFTER.containsMatchIn(after) ||
                (range.first > 0 && quote[range.first - 1] in "¥￥")
            if (!hasCurrency) continue
            val before = quote.substring(0, range.first)
            val clauseStart = before.indexOfLast { it in "，,。；;、|" } + 1
            val payable = PAYABLE_MARKER.findAll(before).lastOrNull()?.range?.last?.plus(1) ?: 0
            val context = before.substring(maxOf(clauseStart, payable)).takeLast(6)
            if (PRICE_PROMO_CONTEXT.containsMatchIn(context)) continue
            return true
        }
        return false
    }

    private fun deliveryText(kind: String): String = when (kind) {
        "PHYSICAL" -> "实物"
        "COURSE" -> "网课"
        "SUBSCRIPTION" -> "订阅"
        "RECHARGE" -> "充值"
        "SERVICE" -> "到店/服务"
        "COMBO" -> "组合单"
        else -> "未分类"
    }

    private fun money(minor: Long, currency: String?): String =
        "${BigDecimal.valueOf(minor).divide(BigDecimal(100), 2, RoundingMode.HALF_UP).toPlainString()} ${currencyText(currency)}"

    private fun yuan(minor: Long): String =
        BigDecimal.valueOf(minor).divide(BigDecimal(100), 2, RoundingMode.HALF_UP).toPlainString()

    private fun currencyText(currency: String?): String = if (currency == "CNY" || currency.isNullOrBlank()) "元" else currency

    private fun quantityText(value: String, unit: String, count: Int): String =
        "$value $unit" + if (count == 1) "" else " × $count"

    private fun nextId(prefix: String, existing: Collection<String>): String {
        val max = existing.mapNotNull { it.removePrefix(prefix).toIntOrNull() }.maxOrNull() ?: 0
        return "$prefix${(max + 1).toString().padStart(4, '0')}"
    }

    private fun cleanOptional(value: String?, field: String, max: Int): String? {
        val v = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (v.length > max) invalid("$field 超过 $max 字")
        return v
    }

    private fun clean(value: String?, field: String, max: Int): String? = cleanOptional(value, field, max)

    private fun invalid(message: String): Nothing = throw EngineFailure(ErrorCode.INVALID_ACTION, message)

    private enum class DiffField(val title: String) {
        VALIDITY("期限"),
        PRICE("价格"),
        SPEC("档位"),
        QUANTITY("数量"),
        DELIVERY("交付方式"),
        REGION("地区"),
        MERCHANT("商家"),
        CHANNEL("渠道"),
    }

    private companion object {
        val CURRENCY = Regex("^[A-Z]{3}$")
        val QUANTITY = Regex("^[0-9]+(\\.[0-9]+)?$")
        const val MAX_PURPOSE = 200
        const val MAX_CONDITIONS = 8
        const val MAX_CONDITION_LEN = 60
        const val MAX_REQUEST_ID = 120
        val DELIVERY_KINDS = setOf("PHYSICAL", "COURSE", "SUBSCRIPTION", "RECHARGE", "SERVICE", "COMBO", "UNKNOWN")
        val PREFERENCE_SCOPES = DELIVERY_KINDS + "ANY"
        val OUTCOME_STATUSES = setOf("PENDING", "FULFILLED", "DIFFERENT", "SUPPLEMENTED")
        val PROVENANCES = setOf("USER_NOTE", "OBSERVED", "SHARED")
        val NUMBER_TOKEN = Regex("\\d+(?:\\.\\d+)?")
        val CURRENCY_AFTER = Regex("^[(（]?(?:元|圆|块|人民币|CNY|RMB|¥|￥)", RegexOption.IGNORE_CASE)
        val PRICE_PROMO_CONTEXT = Regex("赠|送|返|奖|补贴|红包|满|减|省|折|优惠|券|抵")
        val PAYABLE_MARKER = Regex(
            "应付|实付|实付款|支付|售价|价格|到手价|原价|优惠价|折后价|券后价|活动价|现价",
        )
        val DIFF_FIELDS = listOf(
            DiffField.VALIDITY, DiffField.PRICE, DiffField.SPEC, DiffField.QUANTITY,
            DiffField.DELIVERY, DiffField.REGION, DiffField.MERCHANT, DiffField.CHANNEL,
        )
        /** 购物前历史提示最多给最近 3 条，避免旧订单多时淹没决策列表。 */
        const val MAX_HISTORY_HINTS = 3
        /** T3 充值不适用的实体商品维度：即使提示层给了，也不进入 getDecision。 */
        val NON_RECHARGE_DIM = Regex("运费|物流|发货|快递|配送|保修|质保|成色")
    }
}
