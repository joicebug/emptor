package com.emptor.engine.view

import org.junit.Assert.assertEquals
import org.junit.Test

/** 页型判定：只做「看得出就判、看不出就 OTHER」，不许猜。 */
class PageKindJudgeTest {

    @Test
    fun `付款页先判出来`() {
        val items = listOf(
            item("订单号 202611180001", 1.0),
            item("实付款 ¥4500.00", 40.0),
            item("支付成功", 80.0),
        )
        assertEquals(PageKindJudge.PAYMENT, PageKindJudge.judge(items))
    }

    @Test
    fun `左右气泡的短句判聊天`() {
        val items = listOf(
            item("在吗，这个还在吗", 1.0, Align.LEFT),
            item("在的，4500包邮", 60.0, Align.RIGHT),
            item("能便宜点吗", 1.0, Align.LEFT),
            item("最低4300", 60.0, Align.RIGHT),
            item("保修还剩多久", 1.0, Align.LEFT),
        )
        assertEquals(PageKindJudge.CHAT, PageKindJudge.judge(items))
    }

    @Test
    fun `商品描述判商品页`() {
        val items = listOf(
            item("iPhone 13 Pro 256G", 20.0),
            item("成色：95新", 20.0),
            item("配件：原装，带两电一充", 20.0),
        )
        assertEquals(PageKindJudge.PRODUCT, PageKindJudge.judge(items))
    }

    @Test
    fun `什么都看不出来就是 OTHER`() {
        val items = listOf(item("嗯", 1.0))
        assertEquals(PageKindJudge.OTHER, PageKindJudge.judge(items))
    }

    private fun item(text: String, x1: Double, align: String = Align.LEFT) =
        ViewItem(text = text, box = listOf(x1, 1.0, x1 + 10.0, 5.0), align = align, depth = 0, vid = "")
}