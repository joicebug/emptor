package com.emptor.engine.api

/**
 * 提示层（Precaution），契约 `contracts/schemas/precaution.schema.json` 1.0。
 *
 * 与 [ConfirmPoint] 的分工（2026-12-12 定，见 `docs/plan/项目约定.docx` §3.7 边界）：
 * - ConfirmPoint 是**材料之间**核出来的待确认点，进 findings、算「还有 N 件没确认」；
 * - Precaution 是**材料之外**的购前关注点：某个参数该看什么、本商品这项怎么样、
 *   用户用途下够不够。它**不指控材料**、不产生 ABSENCE、不进待办计数。
 *
 * 两级结构：会话级 [Precaution.sessionDimensions] 是所有商品共用的关注维度；
 * 商品级 [PrecautionGroup.checks] 逐项展开「这个商品在这项上怎么样」。A 的商品页
 * 只给自己的 checks，靠 `dim_id` 回查会话级的 `name/why/source`。
 */
data class PrecautionSource(
    /** SEARCHED = 有正文出处；UNVERIFIED = 有网址但正文没核上；COMMON = 模型常识。 */
    val kind: String,
    /** OFFICIAL / THIRD_PARTY；只有 SEARCHED 才有。 */
    val tier: String? = null,
    val url: String? = null,
    val title: String? = null,
    /** 出处页里的原文；SEARCHED 必填。 */
    val quote: String? = null,
    val fetchedAt: Long? = null,
)

data class PrecautionDimension(
    val dimId: String,
    val name: String,
    val why: String,
    val ask: String? = null,
    val source: PrecautionSource,
)

/**
 * 用途门槛。「门槛只做取材于材料的数值对比，措辞为『低于参考要求、可能不足以满足』，
 * 不说别买」（项目约定 §3.7 边界）。
 */
data class PrecautionRequirement(
    /** 被比较的参数名，如「显卡显存」。 */
    val metric: String,
    /** 门槛值的人读形式，如「8GB」。 */
    val requiredValue: String,
    val requiredNum: Double? = null,
    /** 只会从 covered[].value_raw 抄；抄不到就是 null。 */
    val actualValue: String? = null,
    val actualNum: Double? = null,
    val unit: String? = null,
    /** MEETS / BELOW / UNKNOWN。 */
    val verdict: String,
    val note: String? = null,
)

/** 按商品名+型号检索到的外部标称参数；只展示，不与材料做矛盾判定。 */
data class PrecautionExternal(
    /** 外部标称值，如「三级气压杆」「承重 120kg」。 */
    val value: String,
    /** 只能是 SEARCHED / UNVERIFIED；外部标称必须有出处。 */
    val source: PrecautionSource,
    /** EXACT=同型号；SERIES=同系列但未确认具体版本。对不上具体型号/系列的不生成。 */
    val match: String,
    /** 搜到的商品标题，用来让用户看到「这条对的是哪一款」。 */
    val matchedTitle: String? = null,
    val note: String? = null,
)

/** 一个维度在本商品上的落点。 */
data class PrecautionCheck(
    val dimId: String,
    /** PRESENT = 材料写了；ABSENT = 材料没写；UNVERIFIABLE = 判不准。 */
    val status: String,
    val materialId: String? = null,
    val quote: String? = null,
    val box: List<Double>? = null,
    val actualValue: String? = null,
    val issue: String? = null,
    val requirement: PrecautionRequirement? = null,
    /** 按商品名搜到的该商品标称参数；没有就是 null。 */
    val external: PrecautionExternal? = null,
)

/** 本品特有、不在会话级维度里的关注点（每组最多 2 条）。 */
data class PrecautionExtraCheck(
    val name: String,
    val status: String,
    val materialId: String? = null,
    val quote: String? = null,
    val box: List<Double>? = null,
    val actualValue: String? = null,
    val issue: String? = null,
    val why: String? = null,
    val source: PrecautionSource? = null,
    val requirement: PrecautionRequirement? = null,
)

data class PrecautionProduct(
    val title: String,
    val model: String? = null,
    val categoryGuess: String? = null,
)

data class PrecautionGroup(
    val groupKey: String,
    val product: PrecautionProduct,
    val checks: List<PrecautionCheck>,
    val extraChecks: List<PrecautionExtraCheck> = emptyList(),
)

data class PrecautionUseCase(
    val raw: String,
    val tags: List<String> = emptyList(),
)

data class Precaution(
    val schemaVersion: String = "1.0",
    val sessionId: String,
    val useCase: PrecautionUseCase? = null,
    val sessionDimensions: List<PrecautionDimension>,
    val groups: List<PrecautionGroup>,
)
