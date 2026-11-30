package com.emptor.engine.group

import com.emptor.engine.verify.Finding
import com.emptor.engine.verify.MaterialRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 跨组硬过滤：一条结论只要引用了两个商品的材料，就不许留下。
 *
 * 用 A 的价格 vs B 的保修举例——这是多商品会话里最会出现的「看起来像矛盾、其实跨了商品」。
 */
class GroupScopeTest {

    private fun finding(seq: Int, vararg refs: Pair<String, String>): Finding = Finding(
        findingId = Finding.id(seq),
        sessionId = "ses_test",
        version = 1,
        type = "CONTRADICTION",
        statement = "价格与材料不一致",
        impact = "LOW",
        refs = refs.map { (materialId, quote) -> MaterialRef(materialId, quote, null) },
    )

    private val groups = mapOf(
        "a_page" to "g_phone_a",
        "a_chat" to "g_phone_a",
        "b_page" to "g_phone_b",
        "loose" to null,
    )

    @Test
    fun `同一商品内的结论保留`() {
        val result = GroupScope.keepIntraGroup(
            listOf(finding(1, "a_page" to "￥4500", "a_chat" to "￥4500")),
            groups,
        )

        assertEquals(1, result.findings.size)
        assertEquals(0, result.dropped)
    }

    @Test
    fun `引用了两个商品的结论丢弃并留痕`() {
        val result = GroupScope.keepIntraGroup(
            listOf(finding(1, "a_page" to "￥4500", "b_page" to "￥7991")),
            groups,
        )

        assertEquals(0, result.findings.size)
        assertEquals(1, result.rejections.size)
        assertEquals("CROSS_GROUP", result.rejections.single().reason)
        assertEquals(1, result.dropped)
    }

    @Test
    fun `一条结论里同时有网页出处不影响同组判断`() {
        val finding = Finding(
            findingId = Finding.id(1),
            sessionId = "ses_test",
            version = 1,
            type = "CONTRADICTION",
            statement = "页面写 4500，聊天说 4300",
            impact = "LOW",
            refs = listOf(
                MaterialRef("a_page", "￥4500", null),
                MaterialRef("a_chat", "4300", null),
                com.emptor.engine.verify.WebRef(
                    url = "https://example.com/p",
                    fetchedAt = 1L,
                    snapshotSha256 = "abc",
                    quote = "4500",
                ),
            ),
        )

        val result = GroupScope.keepIntraGroup(listOf(finding), groups)

        assertEquals(1, result.findings.size)
        assertEquals(0, result.dropped)
    }

    @Test
    fun `未归类之间仍按老逻辑互比`() {
        val result = GroupScope.keepIntraGroup(
            listOf(finding(1, "loose" to "包邮", "a_page" to "不包邮")),
            groups,
        )

        // 未归类 vs 已归组：跨组，丢弃
        assertEquals(0, result.findings.size)
        assertEquals(1, result.dropped)

        val sameLoose = GroupScope.keepIntraGroup(
            listOf(finding(2, "loose" to "包邮", "loose" to "包邮")),
            groups,
        )
        assertTrue(sameLoose.findings.isNotEmpty())
    }
}