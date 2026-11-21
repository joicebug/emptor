package com.emptor.engine.privacy

import com.emptor.engine.store.MaterialStore
import org.json.JSONObject
import java.io.File

/**
 * 把「遮过的引用」换回原文，只发生在**给 A 的出口**（P35）。
 *
 * 为什么需要它：模型看到的是遮过的 View，它引用的 `quote` 也就带 `█`——确认点卡片上写
 * 「电话 ███████████」，点「看全文」却是真号码，两处对不上；A 也没法拿遮过的字去原文里定位。
 *
 * 为什么不在 ④ 就把 quote 换成原文：那样 ⑤ 的请求会带上真号码，等于把隐私重新送回模型。
 * 所以**出站永远是遮的，回填只做在归 A 的那一层**。
 *
 * 数据来源是 [OutboundMasker] 落下的 `<materialId>.maskmap.json`。遮盖保长度，同一段文字的
 * 偏移在遮前遮后一致，所以回填只换字、不动位置；找不到对照就原样返回，不猜。
 */
class QuoteRestorer(private val materialsDir: File) {

    private val cache = HashMap<String, List<Pair<String, String>>>()

    /** @param quote 模型给出的、带 `█` 的引用；同一位置上的原文返回给 A。 */
    fun restore(sessionId: String, materialId: String, quote: String): String {
        if (quote.isEmpty()) return quote
        val pairs = pairsOf(sessionId, materialId)
        if (pairs.isEmpty()) return quote
        for ((masked, original) in pairs) {
            if (masked.length != original.length) continue
            val at = masked.indexOf(quote)
            if (at >= 0) return original.substring(at, at + quote.length)
        }
        return quote
    }

    /** 整段材料里有没有遮过的字——A 端据此决定要不要提示「这里做过隐私遮盖」。 */
    fun isMasked(sessionId: String, materialId: String): Boolean =
        pairsOf(sessionId, materialId).isNotEmpty()

    private fun pairsOf(sessionId: String, materialId: String): List<Pair<String, String>> {
        val key = "$sessionId/$materialId"
        cache[key]?.let { return it }
        val file = File(File(materialsDir, "$META_ROOT/$sessionId"), "$materialId.maskmap.json")
        val pairs = if (!file.isFile) {
            emptyList()
        } else {
            runCatching {
                val items = JSONObject(file.readText(Charsets.UTF_8)).optJSONArray("items")
                (0 until (items?.length() ?: 0)).map { i ->
                    val o = items!!.getJSONObject(i)
                    o.optString("masked") to o.optString("original")
                }
            }.getOrDefault(emptyList())
        }
        cache[key] = pairs
        return pairs
    }

    private companion object {
        const val META_ROOT = MaterialStore.META_ROOT
    }
}