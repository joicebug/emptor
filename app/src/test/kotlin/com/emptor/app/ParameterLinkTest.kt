package com.emptor.app

import com.emptor.app.ui.products.*
import com.emptor.engine.api.Anchor
import org.junit.Assert.*
import org.junit.Test

class ParameterLinkTest {
    @Test fun conversationSharesFocusAndKeepsQuestionsTemporary() {
        val initial = initialInterests("我想买电脑，我关注重量和内存，必须有显卡")
        assertTrue(initial.keys.containsAll(listOf("重量","内存","价格","显卡")))
        assertEquals(setOf("显卡"),initial.required)
        val catalog = initial.keys + "屏幕"
        assertEquals(initial,initial.fromMessage("屏幕怎么样？",catalog))
        val changed = initial.fromMessage("取消关注显卡，想看屏幕",catalog)
        assertTrue("屏幕" in changed.keys)
        assertFalse("显卡" in changed.keys)
        assertTrue(changed.required.isEmpty())
    }

    @Test fun reloadingOneGroupCannotFillAnotherGroupsMissingValue() {
        val a = Anchor("a",null,"显卡 RTX 4060")
        val b = Anchor("b",null,"显卡 RTX 4050")
        val first = ParameterProduct("one","甲",emptyMap(),listOf(a))
        val second = ParameterProduct("two","乙",emptyMap(),emptyList())
        val focus = Interests().requireKey("显卡")
        val data = ParameterData(listOf(first,second))
        assertEquals(listOf("乙 · 显卡 待核实"),data.missing(focus))
        assertEquals(listOf(a),first.sources("显卡"))
        val revised = data.copy(products=listOf(first,second.copy(lines=listOf(b))))
        assertTrue(revised.missing(focus).isEmpty())
        assertEquals(listOf(b),revised.products.last().sources("显卡"))
        assertTrue(first.sources("显卡功耗").isEmpty())
    }

    @Test fun comparisonOnlyIncludesSelectedGroupsAndPreservesOriginalWords() {
        val group = ParameterProduct("one","甲",emptyMap(),listOf(Anchor("a",null,"净重约 1.3 kg")))
        assertEquals("净重约 1.3 kg",group.sources("重量").single().quote)
        assertTrue(group.sources("内存").isEmpty())
    }
}
