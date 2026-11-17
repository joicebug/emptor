package com.emptor.engine.compare

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfirmRulesTest {

    private val rules = ConfirmRules(bannedWords = listOf("卖假货", "诈骗"))

    private val allowed = setOf(
        ConfirmRules.refKey("mt_0001", "4500包邮的", listOf(50.0, 63.5, 70.0, 67.2)),
        ConfirmRules.refKey("mt_0003", "运费到付", null),
    )

    private fun point(
        title: String = "包邮和运费到付两种说法对不上",
        dim: String = "MONEY",
        risk: String = "MONEY",
        severity: Int = 3,
        suggestion: String = "前面说 4500 包邮，后面又说运费到付，到底是哪一种？",
        anchors: List<DraftAnchor> = listOf(DraftAnchor("mt_0001", listOf(50.0, 63.5, 70.0, 67.2), "4500包邮的")),
    ) = DraftPoint(title, dim, risk, severity, suggestion, anchors)

    @Test
    fun `正常一条原样留下`() {
        val (kept, rejections) = rules.sanitize(listOf(point()), allowed)
        assertEquals(1, kept.size)
        assertTrue(rejections.isEmpty())
        assertEquals("MONEY", kept[0].dim)
    }

    @Test
    fun `标题超过 40 字丢掉`() {
        val (kept, rejections) = rules.sanitize(listOf(point(title = "很长".repeat(25))), allowed)
        assertTrue(kept.isEmpty())
        assertEquals(1, rejections.size)
        assertTrue(rejections[0].reason.contains("超过 40"))
    }

    @Test
    fun `锚点不在已验证出处里丢掉`() {
        val fake = DraftAnchor("mt_0001", listOf(1.0, 2.0, 3.0, 4.0), "4500包邮的")
        val (kept, rejections) = rules.sanitize(listOf(point(anchors = listOf(fake))), allowed)
        assertTrue(kept.isEmpty())
        assertTrue(rejections[0].reason.contains("锚点不在已验证出处里"))
    }

    @Test
    fun `同维度且共享出处才合并，severity 高的赢、锚点合并`() {
        val strong = point(severity = 3)
        val weak = point(
            severity = 2,
            title = "运费口径不明",
            anchors = listOf(
                DraftAnchor("mt_0003", null, "运费到付"),
                DraftAnchor("mt_0001", listOf(50.0, 63.5, 70.0, 67.2), "4500包邮的"),
            ),
        )
        val (kept, _) = rules.sanitize(listOf(weak, strong), allowed)
        assertEquals(1, kept.size)
        assertEquals(3, kept[0].severity)
        assertEquals(2, kept[0].anchors.size)
    }

    @Test
    fun `同维度但出处不重叠的两件事都留下`() {
        val a = point(severity = 3)
        val b = point(
            severity = 2,
            title = "运费到付谁来承担",
            anchors = listOf(DraftAnchor("mt_0003", null, "运费到付")),
        )
        val (kept, _) = rules.sanitize(listOf(a, b), allowed)
        assertEquals(2, kept.size)
    }

    @Test
    fun `超过十条按 severity 截断`() {
        val dims = ConfirmRules.DIMS
        val many = (1..12).map { i ->
            point(
                title = "第 $i 条待确认的事",
                dim = dims[(i - 1) % dims.size],
                severity = if (i % 2 == 0) 3 else 1,
                anchors = listOf(DraftAnchor("mt_0001", null, "原文 $i")),
            )
        }
        // 每条出处不同，才不会被合并；合并只发生在同维度且共享出处时
        val allowedMany = (1..12).map { ConfirmRules.refKey("mt_0001", "原文 $it", null) }.toSet()
        val (kept, _) = rules.sanitize(many, allowedMany)
        assertEquals(ConfirmRules.MAX_POINTS, kept.size)
        assertEquals(6, kept.count { it.severity == 3 })
    }

    @Test
    fun `命中违禁措辞丢掉`() {
        val (kept, rejections) = rules.sanitize(listOf(point(title = "卖家卖假货的可能性")), allowed)
        assertTrue(kept.isEmpty())
        assertTrue(rejections[0].reason.contains("违禁"))
    }

    @Test
    fun `标题里出现废话或内部术语丢掉`() {
        val noisy = rules.sanitize(listOf(point(title = "建议确认运费问题")), allowed)
        assertTrue(noisy.first.isEmpty())
        assertTrue(noisy.second[0].reason.contains("废话"))

        val internal = rules.sanitize(listOf(point(title = "severity 3 的缺口")), allowed)
        assertTrue(internal.first.isEmpty())
        assertTrue(internal.second[0].reason.contains("内部术语"))
    }

    @Test
    fun `severity 越界与非法维度都丢掉`() {
        assertTrue(rules.sanitize(listOf(point(severity = 4)), allowed).first.isEmpty())
        assertTrue(rules.sanitize(listOf(point(dim = "PRICE")), allowed).first.isEmpty())
        assertTrue(rules.sanitize(listOf(point(risk = "RISK")), allowed).first.isEmpty())
    }

    @Test
    fun `问法超过 40 字丢掉`() {
        val (kept, _) = rules.sanitize(listOf(point(suggestion = "请问".repeat(30))), allowed)
        assertTrue(kept.isEmpty())
    }

    @Test
    fun `没有锚点丢掉`() {
        val (kept, rejections) = rules.sanitize(listOf(point(anchors = emptyList())), allowed)
        assertTrue(kept.isEmpty())
        assertEquals("没有锚点", rejections[0].reason)
    }
}