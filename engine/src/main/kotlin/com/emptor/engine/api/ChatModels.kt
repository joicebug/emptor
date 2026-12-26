package com.emptor.engine.api

/**
 * v4.0 会话式重构的公共数据模型（D → A 唯一可见类型）。
 *
 * A 侧只依赖 `com.emptor.engine.api.*`，不直接调用模型客户端、提示词或底层存储。
 */

object BuyerTarget {
    const val SELF = "SELF"
    const val OTHER = "OTHER"
    const val ALL = "ALL"
}

object RagChunkType {
    const val MATERIAL_RAW = "MATERIAL_RAW"
    const val TURN_SUMMARY = "TURN_SUMMARY"
    const val PURCHASE_FACT = "PURCHASE_FACT"
    const val DELIVERY_OUTCOME = "DELIVERY_OUTCOME"
    const val USER_MEMORY = "USER_MEMORY"
}

/** v4.0 前端白名单注册组件枚举（6 类结构化卡片）。 */
enum class ChatCardKind(val label: String) {
    requirement_bar("需求摘要"),
    comparison_table("商品对比"),
    confirmation_card("待确认"),
    checkout_verify("结算核对"),
    delivery_verify("交付核验"),
    memory_hint_banner("记忆提醒"),
}

/** 对比项与条款的来源等级：本页实采与外部公开参考在数据和 UI 上严格隔离。 */
enum class FactOrigin(val tag: String) {
    PAGE_CAPTURED("本页实采"),
    EXTERNAL_VERIFIED("外部公开参考"),
    EXTERNAL_UNVERIFIED("外部参考·待核实"),
    LOADING("联网补查中…"),
}

data class ChatCitation(
    val label: String,
    val quote: String,
    val materialId: String,
    val origin: FactOrigin = FactOrigin.PAGE_CAPTURED,
    val sourceUrl: String? = null,
)

data class ChatCard(
    val kind: ChatCardKind,
    val facts: List<ChatCitation>,
    val question: String = "",
)

/** 模型标记的 A 类公开客观参数缺口（绝不包含价格、运费、回放天数等 B 类商家承诺）。 */
data class WebSpecLookupRequest(
    val offerKey: String,
    val modelName: String,
    val missingSpecs: List<String>,
)

/** 异步联网补参完成后回填给前端的局部单元格补丁。 */
data class SpecPatchEvent(
    val offerKey: String,
    val modelName: String,
    val specName: String,
    val value: String,
    val origin: FactOrigin,
    val sourceUrl: String? = null,
)

/** 本轮命中的端侧 RAG 历史记忆条目（带出处，可查看或一键撤销）。 */
data class MemoryHitInfo(
    val chunkId: String,
    val planId: String,
    val reason: String,
)

data class ChatReply(
    val lead: String,
    val cards: List<ChatCard>,
    val ragSummary: String = "",
    val memoryHits: List<MemoryHitInfo> = emptyList(),
    val webLookups: List<WebSpecLookupRequest> = emptyList(),
    val multimodalUsed: Boolean = false,
)

data class GlobalChatSource(
    val sessionId: String,
    val title: String,
    val detail: String,
    val chunkId: String? = null,
    val chunkType: String? = null,
)

data class SuggestedPlan(
    val title: String,
    val purpose: String = "",
    val budgetMinor: Long? = null,
    val currency: String = "CNY",
    val requiredConditions: List<String> = emptyList(),
    val nextSteps: List<String> = emptyList(),
)

data class GlobalChatAnswer(
    val text: String,
    val sources: List<GlobalChatSource>,
    val usedModel: Boolean = false,
    val suggestedPlan: SuggestedPlan? = null,
)

data class GlobalChatTurn(
    val turnId: String,
    val question: String,
    val answer: GlobalChatAnswer,
    val buyerTarget: String = BuyerTarget.SELF,
    val createdAt: Long = 0L,
)

data class RagChunkRecord(
    val chunkId: String,
    val planId: String,
    val materialId: String?,
    val buyerTarget: String,
    val chunkType: String,
    val title: String,
    val content: String,
    val authorized: Boolean,
    val createdAt: Long,
)
