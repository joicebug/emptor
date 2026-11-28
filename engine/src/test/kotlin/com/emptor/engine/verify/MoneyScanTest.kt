package com.emptor.engine.verify

import com.emptor.engine.analyze.Point
import com.emptor.engine.analyze.PointsDoc
import com.emptor.engine.store.Material
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 金额矛盾不该再靠模型「愿意说」——这一层是确定性的，所以直接用单测钉住口径。 */
class MoneyScanTest {

    private fun material(id: String, kind: String) = Material(
        materialId = id,
        sessionId = "ses_test",
        rawPath = "materials/ses_test/$id.txt",
        sourceKind = kind,
        state = "PROMOTED",
        seq = 1,
        sha256 = "0".repeat(64),
    )

    private fun doc(id: String, vararg points: Point) = PointsDoc(
        materialId = id,
        pageKind = "OTHER",
        points = points.toList(),
        unreadable = emptyList(),
    )

    private fun money(value: String, quote: String) =
        Point(dim = "MONEY", state = "VALUE", valueRaw = value, quote = quote, box = null)

    @Test
    fun `用户贴的报价与页面价不同就报一条`() {
        val text = material("mt_0001", "TEXT") to doc("mt_0001", money("1000元", "只要1000元"))
        val page = material("mt_0002", "A11Y_TREE") to doc("mt_0002", money("6399", "店铺优惠后￥6399起"))

        val out = MoneyScan.candidates(listOf(text, page))

        assertEquals(1, out.size)
        assertEquals("CONTRADICTION", out[0].type)
        assertEquals(2, out[0].refs.size)
        assertTrue("标题要带两处原话", out[0].statement.contains("只要1000元"))
        assertTrue(out[0].statement.contains("￥6399"))
    }

    @Test
    fun `金额相同不报`() {
        val text = material("mt_0001", "TEXT") to doc("mt_0001", money("6399元", "6399 元拿走"))
        val page = material("mt_0002", "A11Y_TREE") to doc("mt_0002", money("6399", "￥6399"))
        assertTrue(MoneyScan.candidates(listOf(text, page)).isEmpty())
    }

    @Test
    fun `原价优惠这类修饰数字不参与比较`() {
        val text = material("mt_0001", "TEXT") to doc("mt_0001", money("1000元", "只要1000元"))
        val page = material("mt_0002", "A11Y_TREE") to doc("mt_0002", money("8999", "优惠前￥8999"))
        assertTrue(MoneyScan.candidates(listOf(text, page)).isEmpty())
    }

    @Test
    fun `两份页面之间不互相比价`() {
        val a = material("mt_0001", "A11Y_TREE") to doc("mt_0001", money("6399", "￥6399"))
        val b = material("mt_0002", "A11Y_TREE") to doc("mt_0002", money("6999", "￥6999"))
        assertTrue(MoneyScan.candidates(listOf(a, b)).isEmpty())
    }

    @Test
    fun `一处有多个数字时挑像成交价的那句`() {
        val text = material("mt_0001", "TEXT") to doc("mt_0001", money("1000元", "只要1000元"))
        val page = material("mt_0002", "A11Y_TREE") to doc(
            "mt_0002",
            money("6999", ",6999"),
            money("6399", "店铺优惠后￥6399起"),
        )

        val out = MoneyScan.candidates(listOf(text, page))

        assertEquals(1, out.size)
        assertTrue("该挑带货币符号的成交价", out[0].statement.contains("店铺优惠后￥6399起"))
    }
}