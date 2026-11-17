package com.emptor.engine.verify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 归一化与子串命中：这里每个用例都对应一条「差一个字结论就相反」的真实场景。
 */
class CitationValidatorTest {

    private val v = CitationValidator()

    @Test
    fun `NFKC 把全角数字和字母折成半角`() {
        assertEquals("4500", v.normalize("４５００"))
        assertEquals("A7M3", v.normalize("Ａ７Ｍ３"))
    }

    @Test
    fun `去空白包括换行 制表 全角空格 零宽字符`() {
        assertEquals("4500包邮", v.normalize(" 4500 \n包\u3000邮\t\u200B"))
    }

    @Test
    fun `包邮不能拿不包邮当出处`() {
        // 纯子串会判「包邮」⊂「这个不包邮」，那样就把否定句当成了肯定出处。
        assertFalse(v.quoteExists("包邮", listOf("这个不包邮")))
        assertTrue(v.quoteExists("不包邮", listOf("这个不包邮")))
        // 同一句里只要有一处不是否定式，就照常命中。
        assertTrue(v.quoteExists("包邮", listOf("这个不包邮", "那台 4500 包邮")))
    }

    @Test
    fun `含包邮两个字的长引用不受影响`() {
        assertTrue(v.quoteExists("4500包邮的", listOf("4500包邮的，七天可退")))
        assertFalse(v.quoteExists("包邮", listOf("顺丰到付")))
    }

    @Test
    fun `换个标点就算不同出处`() {
        assertFalse(v.quoteExists("4500，包邮", listOf("4500包邮")))
        assertTrue(v.quoteExists("4500 包邮", listOf("4500包邮")))
    }

    @Test
    fun `空引用永远不命中`() {
        assertFalse(v.quoteExists("", listOf("任意正文")))
        assertFalse(v.quoteExists("   ", listOf("任意正文")))
    }

    @Test
    fun `indexOfQuote 给出承载引用的条目`() {
        val texts = listOf("标题", "4500包邮的，七天可退", "原装，带两电一充")
        assertEquals(1, v.indexOfQuote("七天可退", texts))
        assertEquals(-1, v.indexOfQuote("顺丰包邮", texts))
    }

    @Test
    fun `box 合法性`() {
        assertTrue(v.boxValid(null))
        assertTrue(v.boxValid(listOf(0.0, 0.0, 100.0, 100.0)))
        assertFalse(v.boxValid(listOf(0.0, 0.0, 0.0, 10.0)))
        assertFalse(v.boxValid(listOf(-1.0, 0.0, 10.0, 10.0)))
        assertFalse(v.boxValid(listOf(0.0, 0.0, 10.0)))
    }

    @Test
    fun `box 比较容忍两位小数的表示误差`() {
        assertTrue(v.boxSame(listOf(6.0, 8.0, 70.0, 11.0), listOf(6.0, 8.0, 70.0, 11.0)))
        assertTrue(v.boxSame(listOf(6.0), listOf(6.0 + 0.005)))
        assertFalse(v.boxSame(listOf(6.0, 8.0, 70.0, 11.0), listOf(6.0, 8.0, 70.0, 11.5)))
        assertFalse(v.boxSame(null, listOf(1.0, 1.0, 2.0, 2.0)))
    }

    @Test
    fun `违禁词按朴素子串拦`() {
        val banned = listOf("假货", "司法效力")
        assertFalse(v.wordingOk("这家店卖假货", banned))
        assertTrue(v.wordingOk("该店铺未出现在官方公布的授权名单中", banned))
        assertEquals("假货", v.firstBannedWord("疑似假货", banned))
    }
}