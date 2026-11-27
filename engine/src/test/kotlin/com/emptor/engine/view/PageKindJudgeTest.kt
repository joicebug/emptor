package com.emptor.engine.view

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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

    /** P50：京东商品页的读屏树里 48 个节点有 47 个带框短句、左右各占一半，结构判据必然命中。 */
    @Test
    fun `读屏网页的左右布局不算聊天`() {
        val items = listOf(
            item("joy", 1.0, Align.LEFT),
            item("京东购物，又好又便宜", 14.3, Align.LEFT),
            item("立即打开", 75.8, Align.RIGHT),
            item("商品", 16.8, Align.LEFT),
            item("评价", 33.2, Align.LEFT),
            item("详情", 50.0, Align.RIGHT),
            item("59元免基础运费", 16.8, Align.LEFT),
            item("不支持7天无理由退货", 16.8, Align.LEFT),
            item("名酒鉴真", 16.8, Align.LEFT),
        )
        // 结构判据开着会被判成 CHAT，这就是误判；A11Y 来源要关掉它
        assertEquals(PageKindJudge.CHAT, PageKindJudge.judge(items))
        assertEquals(PageKindJudge.PRODUCT, PageKindJudge.judge(items, allowStructural = false))
    }

    @Test
    fun `弱对话词不单独判聊天`() {
        val items = listOf(
            item("纯棉亲肤面料 T 恤", 5.0),
            item("规格：均码，库存 20 件", 5.0),
        )
        assertEquals(PageKindJudge.PRODUCT, PageKindJudge.judge(items))
    }

    /** P50：2026-11-27 模拟器上从京东商品页抓下来的真实读屏树（44 条文本、12 KB，含浏览器外壳）。 */
    @Test
    fun `真实京东商品页判成 PRODUCT`() {
        val json = javaClass.classLoader!!
            .getResourceAsStream("fixtures/jd_product.tree.json")!!
            .readBytes().decodeToString()
        val doc = A11yViewBuilder.build("mt_0009", null, 1080, 2400, A11yTreeParser.parse(json))
        val texts = doc.items.map { it.text }
        assertEquals(PageKindJudge.PRODUCT, PageKindJudge.judge(doc.items, allowStructural = false))
        // 浏览器外壳被丢掉，商品内容留下
        assertTrue(texts.toString(), texts.none { it == "joy" })
        assertTrue(texts.toString(), texts.none { it == "立即打开" })
        assertTrue(texts.toString(), texts.any { it.contains("茅台") })
        assertTrue(texts.toString(), texts.any { it.contains("59元免基础运费") })
    }

    private fun item(text: String, x1: Double, align: String = Align.LEFT) =
        ViewItem(text = text, box = listOf(x1, 1.0, x1 + 10.0, 5.0), align = align, depth = 0, vid = "")
}