package com.emptor.engine.store

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TitlePickTest {

    private val store = MaterialStore(File(System.getProperty("java.io.tmpdir"), "title-pick-test"), { true })

    @Test
    fun taobaoDescWithPriceYieldsModelName() {
        // 真机树实测：标题在 desc 里，末尾拼着价格与付款人数。
        assertEquals(
            "iPhone 17",
            store.pickTitle(
                listOf(
                    "苹果iPhone 17 256GB 国行全新原封未激活 5771.00元 6人付款",
                    "语音搜索",
                    "参数规格",
                ),
            ),
        )
    }

    @Test
    fun promoPrefixAndPaidCountAreCut() {
        assertEquals(
            "iPhone 17 Pro",
            store.pickTitle(listOf("【下单立发/超长续航】Apple/苹果iPhone 17 Pro 手机 7858.56元 全网20万+人付款")),
        )
    }

    @Test
    fun pageNoiseBeforeModelDoesNotWin() {
        assertEquals(
            "联想y7000x",
            store.pickTitle(listOf("参数规格", "机构认证", "江西南昌", "联想y7000x")),
        )
    }

    @Test
    fun specSheetWithoutModelYieldsNull() {
        assertNull(store.pickTitle(listOf("参数规格", "机构认证", "江西南昌", "2kg(含)-2.5kg(不含)")))
    }

    @Test
    fun shopNameIsNoiseNotProduct() {
        assertNull(store.pickTitle(listOf("门店：Apple授权专营店-长沙洋湖店", "直播讲解", "参数规格")))
    }

    @Test
    fun pastedTextFallsBackToLongestCleanCandidate() {
        assertEquals("全新未拆封游戏笔记本", store.pickTitle(listOf("参数规格", "全新未拆封游戏笔记本")))
    }

    @Test
    fun promoBannersAreNoiseNotProducts() {
        assertNull(
            store.pickTitle(
                listOf("超级立减1%省", "120Hz高刷", "4号晚8开卖", "物流速度4.9高平均11小时发货", "识别到最新相册图"),
            ),
        )
    }

    @Test
    fun lowercaseModelBecomesCanonical() {
        assertEquals("iPhone 17 Pro", store.pickTitle(listOf("iphone17pro 超级爆款")))
    }

    @Test
    fun appleAliasBecomesIphone() {
        assertEquals("iPhone 17", store.pickTitle(listOf("苹果17 512gb 国行")))
    }

    @Test
    fun merchantNameAboveTitleIsNoise() {
        // 横向布局：商家名（松林夜校）在首行，真正标题「周末写作课」在第二行。
        // MERCHANT_SUFFIX 必须当标题噪声/降权，不能把商家名当组名。
        val lines = listOf(
            "松林夜校", "周末写作课", "周六直播 · 共 8 节", "请选择班型",
            "基础班 189 元", "支持回放", "进阶班 249 元", "回放 7 天",
            "清除选择", "分享", "模拟", "selected", "not selected",
        )
        assertEquals("周末写作课", store.pickTitle(lines))
        assertTrue(store.scoreTitle("松林夜校") < store.scoreTitle("周末写作课"))
    }
}
