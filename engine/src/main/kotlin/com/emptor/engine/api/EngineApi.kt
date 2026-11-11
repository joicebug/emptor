package com.emptor.engine.api

/**
 * 接口④：D → A 的全部可见面。改这里的任何签名 = 改接口④，当天通知 A。
 * 骨架版，首日补实现；字段与 contracts/schemas/confirm_point.schema.json 一一对应。
 */
data class Anchor(
    val materialId: String,
    val box: List<Double>?, // TEXT 材料为 null（docs/plan/待决问题.md P1）
    val quote: String,
)

data class ConfirmPoint(
    val pointId: String,
    val sessionId: String,
    val title: String,
    val dim: String,      // WHO / WHAT / COND / UNTIL / MONEY / BASIS
    val risk: String,     // USAGE / MONEY / REFUND / PRIVACY
    val severity: Int,    // 1 提示 / 2 建议问 / 3 必须问
    val suggestion: String,
    val anchors: List<Anchor>,
)

data class SummaryItem(
    val pointId: String,
    val title: String,
    val risk: String,
    val severity: Int,
    val suggestion: String? = null,
)

enum class SummaryState { EMPTY, READY }

data class SessionSummary(
    val sessionId: String,
    val state: SummaryState,
    val unconfirmedCount: Int,
    val items: List<SummaryItem>,
)

data class AnchorImage(val imagePath: String, val rect: List<Double>)

interface EngineApi {
    fun getSessionSummary(sessionId: String): SessionSummary
    fun getPointDetail(pointId: String): ConfirmPoint
    fun getAnchorImage(materialId: String, box: List<Double>): AnchorImage

    /** A 唯一能写的地方；写进去的仍是 CaptureBundle（接口①）。 */
    suspend fun submitMaterials(sessionId: String, uris: List<String>): String
}