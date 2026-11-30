package com.emptor.engine.compare

/**
 * 画像信号：只传维度权重，不传原文（B 的 `prompts/confirm_points.md` §1）。
 *
 * **现在是冷启动**：三项全空。画像要等用户真的用过几轮、有了确认/跳过记录才存在，
 * 队长 2026-11-18 的口径是「这个功能要保留」——所以这里只留接口，等有真实使用数据再实现，
 * 调用方与契约都不用改。
 */
data class ProfileSignal(
    val topDims: List<String> = emptyList(),
    val skippedDims: List<String> = emptyList(),
    val wrongDims: List<String> = emptyList(),
) {
    val isEmpty: Boolean get() = topDims.isEmpty() && skippedDims.isEmpty() && wrongDims.isEmpty()

    companion object {
        val COLD_START = ProfileSignal()
    }
}

/**
 * 画像的来源。这一圈**恒为冷启动**（[COLD_START_SOURCE]），减量规则按「无画像时全量给」走。
 *
 * 将来接画像时只换实现：从 `recordAction` 的历史里数 CONFIRMED / SKIPPED / FALSE_POSITIVE，
 * 攒成三个维度列表。**不要**在 ⑤ 里用「用户历史」做任何隐式减量，减了多少要能回答。
 */
fun interface ProfileSource {
    fun signals(sessionId: String): ProfileSignal

    companion object {
        val COLD_START_SOURCE = ProfileSource { ProfileSignal.COLD_START }
    }
}

/** 锚点：契约要求 `material_id` + `box` + `quote` 三件套，TEXT 材料的 `box` 为 null。 */
data class DraftAnchor(val materialId: String, val box: List<Double>?, val quote: String)

/** 模型给的候选确认点，还没分配 `point_id` / `status`（那两个由 D 分配，见提示词 §2）。 */
data class DraftPoint(
    val title: String,
    val dim: String,
    val risk: String,
    val severity: Int,
    val suggestion: String,
    val anchors: List<DraftAnchor>,
)

/** 减法结果：本轮确认点 + 被丢的候选（带原因，便于回答「为什么没这条」）。 */
data class CompareResult(
    val sessionId: String,
    val points: List<ConfirmedPoint>,
    val rejections: List<Rejection>,
)

data class ConfirmedPoint(
    val pointId: String,
    val sessionId: String,
    val title: String,
    val dim: String,
    val risk: String,
    val severity: Int,
    val suggestion: String,
    val status: String,
    val anchors: List<DraftAnchor>,
    /** 所属商品组；null = 未归类（不参与组内核对）。契约 v1.1。 */
    val groupKey: String? = null,
)

data class Rejection(val title: String, val reason: String)