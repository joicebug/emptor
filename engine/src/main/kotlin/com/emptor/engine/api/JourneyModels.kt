package com.emptor.engine.api

/**
 * 省赛 D 侧新增数据面：本次需求 → 报价 → 已购订单 → 履约事件 → 偏好。
 *
 * 这些类型只通过 EngineApi 交给 A；落盘在应用私有的 `journey/state.json`，不把文件路径或 JSON
 * 私自带出到 A。金额一律用最小货币单位的整数（分）表示；单位价只在程序内用十进制换算。
 */

/* ---------- M1 本次需求 ---------- */

data class IntentDraft(
    val purpose: String = "",
    /** 预算，分；null = 用户没填。 */
    val budgetMinor: Long? = null,
    val currency: String = "CNY",
    /** 本次必需条件，例如「回放期限」「能开发票」。最多 8 条，每条最多 60 字。 */
    val requiredConditions: List<String> = emptyList(),
    /** false：代购可停用个人历史；本次不展示偏好提醒，也不做个人历史对照。 */
    val usePersonalHistory: Boolean = true,
)

data class Intent(
    val sessionId: String,
    val purpose: String = "",
    val budgetMinor: Long? = null,
    val currency: String = "CNY",
    val requiredConditions: List<String> = emptyList(),
    val usePersonalHistory: Boolean = true,
    val updatedAt: Long = 0L,
)

/* ---------- M2 报价 ---------- */

data class OfferDraft(
    /** 所选档位/规格；空值由 D 报 E_OFFER_TIER_REQUIRED，不让未选档的报价落盘。 */
    val selectedSpec: String,
    /** PHYSICAL / COURSE / SUBSCRIPTION / RECHARGE / SERVICE / COMBO / UNKNOWN。 */
    val deliveryKind: String = "UNKNOWN",
    val title: String? = null,
    val merchant: String? = null,
    val channel: String? = null,
    val region: String? = null,
    /** 所选档位的期限/有效期原文；没有写明就传 null，禁止续写别档的期限。 */
    val validity: String? = null,
    /** 本次应付，分；未知传 null。 */
    val payableMinor: Long? = null,
    val currency: String? = null,
    /** 数量的数值与单位，如 800 / "g"；只用于同一口径的复算，不做跨品类推断。 */
    val quantityValue: String? = null,
    val quantityUnit: String? = null,
    val quantityCount: Int = 1,
    /** 同口径键：同属性 + 同权益/费用范围；null 表示还不能比较。 */
    val comparisonKey: String? = null,
    /** 报价对应的材料原句；quote 必须是该会话材料原文的严格子串。 */
    val sources: List<Anchor> = emptyList(),
    val capturedAt: Long? = null,
    /** T4 次卡周频次的最小输入；不是次卡时 null。 */
    val passPlan: PassPlan? = null,
    /** T3 充值：基础到账与首充赠送分开记；不是充值或未填时 null。 */
    val recharge: RechargeInfo? = null,
)

data class Offer(
    val offerId: String,
    val sessionId: String,
    val groupKey: String,
    val version: Int,
    val selectedSpec: String,
    val deliveryKind: String = "UNKNOWN",
    val title: String? = null,
    val merchant: String? = null,
    val channel: String? = null,
    val region: String? = null,
    val validity: String? = null,
    val payableMinor: Long? = null,
    val currency: String? = null,
    val quantityValue: String? = null,
    val quantityUnit: String? = null,
    val quantityCount: Int = 1,
    val comparisonKey: String? = null,
    val sources: List<Anchor> = emptyList(),
    val capturedAt: Long = 0L,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    /** 同一 offerId 只有最新版本为 true；旧版本保留。 */
    val current: Boolean = true,
    /** T4 次卡周频次的最小输入（随报价版本快照保存）。 */
    val passPlan: PassPlan? = null,
    /** T3 充值：基础到账与首充赠送分开记。 */
    val recharge: RechargeInfo? = null,
)

/* ---------- M4 已购与履约 ---------- */

data class PurchaseDraft(
    /** 幂等请求 ID：同一 ID 重试返回原订单；同 ID 改内容报 E_INVALID_ACTION。 */
    val requestId: String,
    val offerId: String,
    val offerVersion: Int,
    /** 实际实付，分。 */
    val paidMinor: Long,
    /** 实际数量；不传则沿用报价快照里的数量。 */
    val quantityValue: String? = null,
    val quantityUnit: String? = null,
    val quantityCount: Int? = null,
    /** 不传则沿用报价快照里的 comparisonKey。 */
    val comparisonKey: String? = null,
    /** 不传则沿用报价快照里的币种；两边都没有时不能保存订单。 */
    val currency: String? = null,
    val feeScope: String? = null,
    val purchasedAt: Long? = null,
    val sourceOrderNo: String? = null,
    val sourceLineNo: String? = null,
    /** 实付或交付凭据的原句（必须来自本会话材料）。 */
    val evidence: List<Anchor> = emptyList(),
    val note: String? = null,
)

data class Purchase(
    val purchaseId: String,
    val sessionId: String,
    val requestId: String,
    /** 选定报价当时的只读快照。之后的报价版本变化不会改这里。 */
    val offerSnapshot: Offer,
    val paidMinor: Long,
    val currency: String,
    val quantityValue: String? = null,
    val quantityUnit: String? = null,
    val quantityCount: Int = 1,
    val comparisonKey: String? = null,
    val feeScope: String? = null,
    val purchasedAt: Long = 0L,
    val sourceOrderNo: String? = null,
    val sourceLineNo: String? = null,
    val evidence: List<Anchor> = emptyList(),
    val note: String? = null,
    val createdAt: Long = 0L,
    /** 不是合并：只是提示可能与哪条订单重复，由用户决定。 */
    val duplicateOf: String? = null,
    /** 原会话被删后，快照里的必要自填事实保留，但出处不可再回看。 */
    val sourceAvailable: Boolean = true,
    /**
     * true = 无会话补录的历史旧单：没有来源会话/报价版本/原文，`sessionId=""`、
     * `offerSnapshot.groupKey="MANUAL"`、`sourceAvailable=false`、`evidence` 为空。
     */
    val manual: Boolean = false,
)

data class OutcomeDraft(
    /** 承诺项，例如「回放 90 天」。 */
    val commitment: String,
    /** 实际结果，例如「实际开通回放 30 天」；待核对可留空。 */
    val actualResult: String = "",
    /** PENDING / FULFILLED / DIFFERENT / SUPPLEMENTED。 */
    val status: String = "PENDING",
    val occurredAt: Long? = null,
    val refundMinor: Long? = null,
    /** USER_NOTE = 用户自述；OBSERVED / SHARED = 来自材料事实。 */
    val provenance: String = "USER_NOTE",
    val note: String? = null,
    val evidence: List<Anchor> = emptyList(),
    /** 幂等请求 ID；相同重试返回原事件。 */
    val requestId: String? = null,
    /** 纠正某个旧事件时指向它；旧事件仍保留。 */
    val correctsOutcomeId: String? = null,
    /**
     * 截至本事件，退款是否已结清（默认 false）。
     *
     * 按写入顺序，最后一个与退款有关的事件（`refundMinor > 0` 或 `refundSettled = true`）决定
     * 当前状态：它仍未结清时 comparePaid 拒算；追加一条 `refundSettled = true` 的事件后恢复比价。
     */
    val refundSettled: Boolean = false,
)

data class OutcomeEvent(
    val outcomeId: String,
    val purchaseId: String,
    val requestId: String? = null,
    val commitment: String,
    val actualResult: String = "",
    val status: String = "PENDING",
    val occurredAt: Long = 0L,
    val refundMinor: Long? = null,
    val provenance: String = "USER_NOTE",
    val note: String? = null,
    val evidence: List<Anchor> = emptyList(),
    val createdAt: Long = 0L,
    val correctsOutcomeId: String? = null,
    /** 截至本事件退款是否已结清；见 [OutcomeDraft.refundSettled]。 */
    val refundSettled: Boolean = false,
)

/* ---------- M5 偏好 ---------- */

data class PreferenceDraft(
    /** 关注的条件，例如「回放期限」。 */
    val condition: String,
    /** 以后提醒的原话，例如「以后买网课先看回放期限」。 */
    val reminder: String,
    /** 适用交付方式：ANY 或一个 deliveryKind（COURSE / SUBSCRIPTION / ...）。 */
    val scope: String = "ANY",
    val sourcePurchaseId: String? = null,
    val sourceOutcomeId: String? = null,
    /** 必须用户明确「以后提醒」才为 true；false 时 D 拒绝保存。 */
    val authorized: Boolean = true,
    val requestId: String? = null,
)

data class Preference(
    val preferenceId: String,
    val sessionId: String,
    val condition: String,
    val reminder: String,
    val scope: String = "ANY",
    val sourcePurchaseId: String? = null,
    val sourceOutcomeId: String? = null,
    val authorized: Boolean = true,
    val active: Boolean = true,
    val requestId: String? = null,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val revokedAt: Long? = null,
)

/* ---------- M3 决策与价格对照 ---------- */

data class DecisionItem(
    val itemId: String,
    /**
     * INTENT_CONFLICT / PREFERENCE / DIFFERENCE / MISSING / REQUIREMENT / ISSUE，
     * 以及 T3/T4 与购物前历史的专项条目：
     * RECHARGE_CREDIT（基础到账）、RECHARGE_BONUS_PENDING（首充赠送待核）、
     * REPEAT_PURCHASE（疑似重复已购）、ACTIVE_BENEFIT（已有同类有效权益）。
     */
    val kind: String,
    /** 1 = 本次硬条件冲突，2 = 已授权偏好，3 = 关键差异，4 = 通用缺项/问题。 */
    val priority: Int,
    val title: String,
    val detail: String,
    val anchors: List<Anchor> = emptyList(),
    val suggestion: String? = null,
    val preferenceId: String? = null,
    val groupKey: String? = null,
    /** 历史提示对应的旧订单 ID（REPEAT_PURCHASE / ACTIVE_BENEFIT），A 可跳转旧单；其它类型 null。 */
    val relatedPurchaseId: String? = null,
)

data class Decision(
    val sessionId: String,
    val offerId: String? = null,
    val offerVersion: Int? = null,
    val groupKey: String? = null,
    val intent: Intent? = null,
    /** 已按 priority 排好；不截断。UI 默认展示前三条，hasMore=true 时可展开。 */
    val items: List<DecisionItem> = emptyList(),
    val hasMore: Boolean = false,
    val comparison: PriceComparison? = null,
    /** T4 次卡周频次只读估算；仅当报价带 passPlan（或旧数据保留）时非 null。 */
    val passEstimate: PassEstimate? = null,
)

/* ---------- T3/T4 专项与 M4 补录 ---------- */

/**
 * T4 次卡周频次的最小输入。全部可空：只填了部分字段时，getDecision 的 passEstimate
 * 返回可读的不可算原因，不编数字。
 *
 * 可算要求：剩余次数、剩余周数、计划每周次数、起算日、到期日（剩余期限）全部有效；
 * 缺任一项（含缺起算日 / 到期日）一律拒算。
 */
data class PassPlan(
    /** 剩余可用次数，≥1。 */
    val remainingUses: Int? = null,
    /** 剩余有效周数，> 0 的十进制字符串，如 "4" 或 "4.5"。 */
    val remainingWeeks: String? = null,
    /** 计划每周使用次数，≥ 0 的十进制字符串，如 "1"。 */
    val plannedPerWeek: String? = null,
    /** 起算日（毫秒时间戳）。 */
    val startedAt: Long? = null,
    /** 剩余期限的到期日（毫秒时间戳），必须晚于起算日。 */
    val validUntil: Long? = null,
)

/**
 * T4 次卡周频次的只读估算结果。
 *
 * 数值用 BigDecimal 计算，只有最终展示字符串按最多两位小数 HALF_UP（去尾零）；
 * `computable=false` 时 `reasons` 非空、所有数值字段为 null。
 */
data class PassEstimate(
    val computable: Boolean,
    /** 不可算原因（缺起算日 / 到期日 / 剩余次数 / 剩余周数 / 计划每周次数、数值无效等）。 */
    val reasons: List<String> = emptyList(),
    /** 平均每周需用次数 = 剩余次数 ÷ 剩余周数，如 "2"。 */
    val weeklyRequired: String? = null,
    /** 按计划周期内会用的次数 = 计划每周次数 × 剩余周数，如 "4"。 */
    val plannedUses: String? = null,
    /** 按计划约余次数 = 剩余次数 − 计划周期内会用次数（可为负，表示按计划不够），如 "4"。 */
    val plannedRemaining: String? = null,
    /** 展示用公式；不可算时为 null。 */
    val formula: String? = null,
    /** 输入回显，便于 A 只读展示。 */
    val remainingUses: Int? = null,
    val remainingWeeks: String? = null,
    val plannedPerWeek: String? = null,
)

/**
 * T3 充值专项信息：付费基础到账与首充/新用户赠送分开记，不合并成一个数。
 *
 * 资格条件未写明时 `bonusCondition` 留 null（待核），不得推定已满足；赠送是否到账待核，
 * 不能据此认定少发。没有赠送时 `firstTopUpBonus` 为 null。
 */
data class RechargeInfo(
    /** 付费基础到账原文，如 "600 点券"。 */
    val baseCredit: String? = null,
    /** 首充 / 新用户赠送原文，如 "60 点券"。 */
    val firstTopUpBonus: String? = null,
    /** 赠送资格条件原文，如 "仅新用户"；未写明为 null。 */
    val bonusCondition: String? = null,
)

/**
 * M4 无会话补录旧单：没有来源会话 / 报价版本 / 原文，只收用户自述的购买事实。
 *
 * 金额用分；`comparisonKey` 与数量决定它能否参与 T2 同口径比价。补录订单 `manual=true`、
 * `sourceAvailable=false`，`evidence` 恒为空。`requestId` 用于幂等重试。
 */
data class ManualPurchaseDraft(
    /** 幂等请求 ID；同 ID 同内容重试返回原单，同 ID 改内容报 E_INVALID_ACTION。 */
    val requestId: String,
    /** 商品 / 服务标题（必填，≤120 字）。 */
    val title: String,
    /** 商家（可选）。 */
    val merchant: String? = null,
    /** 档位 / 规格自述（可选；为空时快照用 title 代替）。 */
    val selectedSpec: String = "",
    /** PHYSICAL / COURSE / SUBSCRIPTION / RECHARGE / SERVICE / COMBO / UNKNOWN。 */
    val deliveryKind: String = "UNKNOWN",
    /** 实付，分。 */
    val paidMinor: Long,
    val currency: String = "CNY",
    /** 数量与单位；T2 同口径比价必须两边都有有效数量。 */
    val quantityValue: String? = null,
    val quantityUnit: String? = null,
    val quantityCount: Int = 1,
    /** 同口径键（属性 + 权益 / 费用范围），T2 比价按它自动挑历史订单。 */
    val comparisonKey: String? = null,
    val feeScope: String? = null,
    /** 期限 / 有效期原文，如 "回放 90 天"；可空。 */
    val validity: String? = null,
    val purchasedAt: Long? = null,
    val sourceOrderNo: String? = null,
    val sourceLineNo: String? = null,
    val note: String? = null,
)

/**
 * 同口径单位价对照。`comparable=true` 时「上次」按净实付
 * `paidMinor − 已结清退款额` 计算，总价差、涨跌幅同步用净额；未结清退款或已全额退款拒算。
 */
data class PriceComparison(
    val comparable: Boolean,
    /** comparable=false 时必非空：为什么不能算（缺条件/不同口径/单位不可换算/零价基准等）。 */
    val reasons: List<String> = emptyList(),
    val sessionId: String,
    val offerId: String,
    val offerVersion: Int,
    val purchaseId: String? = null,
    val currency: String? = null,
    /** 本次应付（分）。 */
    val currentTotalMinor: Long? = null,
    /**
     * 上次净实付（分）= 原实付 paidMinor − 已结清退款额。
     *
     * 没有已结清退款时等于 paidMinor；全额退款时拒算且此处为 0（公式里保留原实付与退款额）。
     */
    val previousTotalMinor: Long? = null,
    /** 总价差：本次应付 - 上次净实付（分，可为负）。 */
    val totalDeltaMinor: Long? = null,
    /** 同口径单位价，已按展示单位换好，两位小数的字符串；上次单位价用净实付算。 */
    val currentUnitPrice: String? = null,
    val previousUnitPrice: String? = null,
    val deltaUnitPrice: String? = null,
    /** 仅当单位价上升或下降时给；零价基准不计算。 */
    val deltaPercent: String? = null,
    val unitLabel: String? = null,
    val formula: String? = null,
    val currentQuantity: String? = null,
    val previousQuantity: String? = null,
    val currentAnchors: List<Anchor> = emptyList(),
    val previousAnchors: List<Anchor> = emptyList(),
)
