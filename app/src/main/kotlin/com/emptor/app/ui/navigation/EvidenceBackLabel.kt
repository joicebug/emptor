package com.emptor.app.ui.navigation

/**
 * P2-01：原文页页头的「返回 ××」必须与实际返回落点一致。
 * 原文页从多个入口进入（确认点详情、横向对照、商品详情、购买旅程……），
 * 文案按 trail 里的前一页生成；未知入口回退到中性文案，不谎报来源。
 */
internal fun evidenceBackLabelFor(origin: AppPage?): String = when (origin) {
    is AppPage.Point -> "确认点"
    is AppPage.Comparison -> "横向对照"
    is AppPage.ProductDetail -> "商品详情"
    is AppPage.LegacyReview -> "核对清单"
    is AppPage.Journey -> "选档与对照"
    is AppPage.JourneyDecision -> "完整对照"
    is AppPage.JourneyIntent -> "本次需求"
    is AppPage.JourneyOffer -> "确认档位"
    is AppPage.JourneyCheckout -> "确认已购"
    is AppPage.JourneyPurchase -> "履约与提醒"
    is AppPage.TradeDialogue -> "材料核对"
    is AppPage.SessionMaterials, is AppPage.Material -> "材料"
    else -> "上一页"
}