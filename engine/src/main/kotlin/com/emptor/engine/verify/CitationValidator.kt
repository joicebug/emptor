package com.emptor.engine.verify

/**
 * 引用校验器：纯代码，不许出现任何模型调用（《技术框架》S10）。
 * 归一化只允许去空白 + 全半角统一；命中用严格子串，禁止编辑距离。
 */
class CitationValidator {

    fun normalize(text: String): String = TODO("NFKC + 去空白")

    fun quoteExists(quote: String, viewTexts: List<String>): Boolean =
        viewTexts.any { normalize(it).contains(normalize(quote)) }

    fun boxValid(box: List<Double>?): Boolean =
        box == null ||
            (box.size == 4 && box.all { it in 0.0..100.0 } && box[0] < box[2] && box[1] < box[3])

    fun wordingOk(text: String, banned: List<String>): Boolean = banned.none { it.isNotEmpty() && it in text }
}