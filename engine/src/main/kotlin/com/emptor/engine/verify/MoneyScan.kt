package com.emptor.engine.verify

import com.emptor.engine.analyze.PointsDoc
import com.emptor.engine.store.Material

/**
 * 金额对不上的**确定性**扫描（不交给模型）。
 *
 * 为什么要有这一层：模型在「两处都说钱，但没写清是不是同一件东西」时会选择沉默
 * （实测原话：*「6399 是商品页优惠后到手价，1000 元是另一材料里的独立说法，两者不是同一字段的取值」*），
 * 于是最该被问清的那种矛盾反而漏掉。金额是**可复算**的，按 `AGENTS.md` 的红线本来就不该只靠模型判。
 *
 * 口径收得很紧，只抓一种情况：**用户自己贴进来的文字里报了一个价**，而同一会话的别处（页面、聊天）
 * 报了另一个价。只在这两处之间报，不做「页面内部 原价 vs 到手价」的比较——那种差异是正常的。
 */
object MoneyScan {

    /** 这些修饰词说明数字不是「成交价」，不参与比较。 */
    private val NOT_A_DEAL_PRICE = Regex("优惠前|原价|划线|立减|券|补贴|至高|已抵|预估|总额")

    private val AMOUNT = Regex("(\\d{2,7})(?:\\.\\d{1,2})?")

    /** 一轮最多报几条，避免把一屏塞满。 */
    private const val MAX_CANDIDATES = 3

    fun candidates(groups: List<Pair<Material, PointsDoc?>>): List<Candidate> {
        val priced = groups.mapNotNull { (material, points) ->
            points ?: return@mapNotNull null
            val money = points.points.filter { it.dim == "MONEY" && it.state == "VALUE" }
                .mapNotNull { p ->
                    val quote = p.quote ?: return@mapNotNull null
                    if (NOT_A_DEAL_PRICE.containsMatchIn(quote)) return@mapNotNull null
                    val amount = amountOf(p.valueRaw ?: quote) ?: return@mapNotNull null
                    Triple(material, quote, amount)
                }
            if (money.isEmpty()) null else material to money
        }
        if (priced.size < 2) return emptyList()

        val out = ArrayList<Candidate>()
        for ((textMaterial, textPrices) in priced.filter { it.first.sourceKind == "TEXT" }) {
            for ((_, quote, amount) in textPrices) {
                // 同一份文字里的一个价，对上「别的材料里最贵/最便宜的那个」只报一条，避免刷屏
                val rivals = priced.filter { it.first.materialId != textMaterial.materialId }
                    .flatMap { it.second }
                    .filter { it.third != amount }
                    // 同一条文字价可能对上好几处数字：先挑“像成交价”的那句，再挑差得最远的
                    .sortedWith(
                        compareByDescending<Triple<Material, String, Double>> { priceScore(it.second) }
                            .thenByDescending { kotlin.math.abs(it.third - amount) }
                    )
                for ((otherMaterial, otherQuote, otherAmount) in rivals.take(1)) {
                    out += Candidate(
                        type = "CONTRADICTION",
                        statement = "金额对不上：一处写「$quote」，另一处写「$otherQuote」",
                        impact = "付钱前得先问清最终按哪个价成交，差 ${"%.0f".format(kotlin.math.abs(otherAmount - amount))} 元",
                        grade = "HIGH",
                        refs = listOf(
                            MaterialRef(textMaterial.materialId, quote, null),
                            MaterialRef(otherMaterial.materialId, otherQuote, null),
                        ),
                    )
                }
            }
        }
        return out.take(MAX_CANDIDATES)
    }

    private fun amountOf(raw: String): Double? =
        AMOUNT.find(raw.replace(",", "").replace("，", ""))?.groupValues?.get(1)?.toDoubleOrNull()
            ?: raw.replace(",", "").replace("，", "").toDoubleOrNull()

    /** 「像成交价」的程度：带货币符号或「到手价/售价」这类词的分高，光秃秃一个数字分低。 */
    private fun priceScore(quote: String): Int = when {
        quote.contains("￥") || quote.contains("¥") -> 3
        DEAL_WORDS.containsMatchIn(quote) -> 2
        quote.contains("元") -> 1
        else -> 0
    }

    private val DEAL_WORDS = Regex("到手|售价|价格|报价|优惠后|成交|一口价")
}