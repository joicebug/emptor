package com.emptor.engine.store

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    @Test
    fun statusBarClockAboveTitleGivesTitleFirstLineBonus() {
        // 030 截图 OCR（image/07/mt_0037.view.json）首行「615」是状态栏时间（原图 6:15），
        // 不是页面内容。剥掉后「周末写作课」才是首行，拿得到首行先验，压过带数字的错读行。
        val lines = listOf(
            "615", "周末写作课", "清溪学堂", "周六直播擇·共8节", "靖选译班型",
            "基础班 199元", "支持回放", "进阶班 259 元", "回放 90天", "请除选择", "分亨",
        )
        assertEquals("周末写作课", store.pickTitle(lines))
        for (clock in listOf("6:15", "06:15", "6：15", " 6:15 ")) {
            val withColon = lines.toMutableList().also { it[0] = clock }
            assertEquals("带冒号的时间：$clock", "周末写作课", store.pickTitle(withColon))
        }
    }

    @Test
    fun ordinaryNumericLinesAreNotTreatedAsStatusBarClock() {
        // 首行是普通纯数字「1999」（不是合法时刻）时照旧占第 0 行：后面的短标题拿不到首行加分。
        // 过滤的是「首部状态栏样式时间」，不是把所有纯数字行一律删掉。
        assertNull(store.pickTitle(listOf("1999", "周末写作课")))
        // 正文里的纯数字 / 时间样式内容不参与首部过滤，结果与未加过滤时一致。
        assertEquals("周末写作课", store.pickTitle(listOf("周末写作课", "615", "6:15", "1999")))
        assertFalse(store.isStatusBarTime("1999"))
        assertFalse(store.isStatusBarTime("12345"))
        assertFalse(store.isStatusBarTime("615元"))
        assertFalse(store.isStatusBarTime("价格 615"))
        assertFalse(store.isStatusBarTime("周末写作课"))
        assertTrue(store.isStatusBarTime("615"))
        assertTrue(store.isStatusBarTime("6:15"))
        assertTrue(store.isStatusBarTime("23:59"))
    }
}
