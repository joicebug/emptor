package com.emptor.engine.verify

import java.text.Normalizer

/**
 * 引用校验器：纯代码，不许出现任何模型调用（《技术框架》S10）。
 * 归一化只允许去空白 + 全半角统一；命中用严格子串，禁止编辑距离。
 *
 * 为什么不许用相似度：「包邮」和「不包邮」差一个字，结论相反。编辑距离会把它们判成同一句。
 */
class CitationValidator {

    private companion object {
        /** 紧贴引文前的否定词；只在「全部命中点都被否定」时才判歧义，不做任何语义解析。 */
        const val NEGATIONS = "不无没未非免勿莫"
    }

    /**
     * NFKC（全半角统一、兼容字符归一）后去掉所有空白。
     *
     * 去空白是为了容忍换行、缩进、全角空格这些排版差异；除此之外一个字都不许动，
     * 不改标点、不改大小写、不做同义词替换。
     */
    fun normalize(text: String): String {
        val folded = Normalizer.normalize(text, Normalizer.Form.NFKC)
        val out = StringBuilder(folded.length)
        for (c in folded) {
            if (Character.isWhitespace(c) || Character.isSpaceChar(c)) continue
            if (c == '\u200B' || c == '\u200C' || c == '\u200D' || c == '\uFEFF') continue
            out.append(c)
        }
        return out.toString()
    }

    /** 引用是否存在于某一页的文本里：严格子串，命中任意一条即可。 */
    fun quoteExists(quote: String, viewTexts: List<String>): Boolean {
        val q = normalize(quote)
        if (q.isEmpty()) return false
        return viewTexts.any { quoteIn(q, normalize(it)) }
    }

    /** 在页里找承载这句引用的条目下标（多条命中取第一条），找不到返回 -1。 */
    fun indexOfQuote(quote: String, viewTexts: List<String>): Int {
        val q = normalize(quote)
        if (q.isEmpty()) return -1
        return viewTexts.indexOfFirst { quoteIn(q, normalize(it)) }
    }

    /**
     * 严格子串命中，但排除「引文只是否定式残片」这一种歧义。
     *
     * 「包邮」确实是「不包邮」的子串——纯子串规则会把它判成命中，而两者结论相反。
     * 这里只做一件事：如果**所有**命中点前面都紧挨着否定词（不/无/没/未/非/免/勿/莫），
     * 就认为这句引用无法确定是不是被否定的那一半，判为不命中。
     * 宁可丢一条候选，也不能把「不包邮」当成「包邮」的出处。
     */
    private fun quoteIn(q: String, text: String): Boolean {
        var from = 0
        while (true) {
            val at = text.indexOf(q, from)
            if (at < 0) return false
            if (at == 0 || text[at - 1] !in NEGATIONS) return true
            from = at + 1
        }
    }

    fun boxValid(box: List<Double>?): Boolean =
        box == null ||
            (box.size == 4 && box.all { it in 0.0..100.0 } && box[0] < box[2] && box[1] < box[3])

    /** 两个 box 是否指同一处（允许两位小数的表示误差，比如 6.0 与 6.00）。 */
    fun boxSame(a: List<Double>?, b: List<Double>?): Boolean {
        if (a == null && b == null) return true
        if (a == null || b == null) return false
        if (a.size != b.size) return false
        return a.indices.all { kotlin.math.abs(a[it] - b[it]) <= 0.01 }
    }

    fun wordingOk(text: String, banned: List<String>): Boolean {
        val t = normalize(text)
        return banned.none { it.isNotEmpty() && t.contains(normalize(it)) }
    }

    /** 命中的违禁词（给日志用），没命中返回 null。 */
    fun firstBannedWord(text: String, banned: List<String>): String? {
        val t = normalize(text)
        return banned.firstOrNull { it.isNotEmpty() && t.contains(normalize(it)) }
    }
}