package com.emptor.engine.view

import com.emptor.engine.store.EngineFailure
import com.emptor.engine.store.ErrorCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** 三条路径各自对 golden：TEXT / A11Y 必须**逐字段等于**契约 fixture，IMAGE 走假 OCR。 */
class ViewBuildersTest {

    // ---------- TEXT ----------

    @Test
    fun `TEXT 材料压成一行一条，与 fixture 一致`() {
        val text = Fixtures.usedCamera("texts/mt_0003.txt").readText(Charsets.UTF_8)
        val doc = TextViewBuilder.build("mt_0003", "CHAT", text)

        assertEquals(Kind.TEXT, doc.kind)
        assertEquals(0, doc.width)
        assertEquals(0, doc.height)
        assertEquals(ExtractorVersion.TEXT, doc.extractorVersion)
        assertTrue("与 golden 不一致：${doc.toJson()}", doc.toJson().similar(Fixtures.goldenView("mt_0003")))
    }

    @Test
    fun `TEXT 空行丢掉，box 恒为 null`() {
        val doc = TextViewBuilder.build("mt_0009", null, "  第一行  \n\n   \n第二行\n")
        assertEquals(listOf("第一行", "第二行"), doc.items.map { it.text })
        assertTrue(doc.items.all { it.box == null })
        assertTrue(doc.items.all { it.align == Align.LEFT && it.depth == 0 && it.vid.isEmpty() })
        assertNull(doc.pageKind)
    }

    // ---------- A11Y_TREE ----------

    @Test
    fun `读屏树压平后与 fixture 一致`() {
        val json = Fixtures.classpathText("fixtures/mt_0001.tree.json")
        val tree = A11yTreeParser.parse(json)
        val doc = A11yViewBuilder.build("mt_0001", "CHAT", 1080, 2400, tree)

        assertEquals(Kind.A11Y_TREE, doc.kind)
        assertEquals(ExtractorVersion.A11Y, doc.extractorVersion)
        assertEquals(5, doc.items.size)
        assertTrue("与 golden 不一致：${doc.toJson()}", doc.toJson().similar(Fixtures.goldenView("mt_0001")))
    }

    @Test
    fun `没有文字的容器被跳过，但子节点保留真实层级`() {
        val tree = A11yTreeParser.parse(
            """
            {"root":{"cls":"Frame","vid":"","text":"","desc":"","box":[0,0,100,100],"click":false,"children":[
              {"cls":"Box","vid":"","text":"","desc":"","box":[0,0,100,50],"click":false,"children":[
                {"cls":"Text","vid":"a","text":"里面这句","desc":"","box":[5,5,40,9],"click":false,"children":[]}
              ]}
            ]},"truncated":false}
            """.trimIndent(),
        )
        val doc = A11yViewBuilder.build("mt_0002", null, 1080, 2400, tree)
        assertEquals(listOf("里面这句"), doc.items.map { it.text })
        assertEquals(2, doc.items.single().depth)
        assertEquals("a", doc.items.single().vid)
    }

    @Test
    fun `只有 contentDescription 的节点用 desc 顶上`() {
        val tree = A11yTreeParser.parse(
            """
            {"root":{"cls":"Frame","vid":"","text":"","desc":"","box":[0,0,100,100],"click":false,"children":[
              {"cls":"ImageButton","vid":"send","text":"","desc":"发送","box":[80,90,95,95],"click":true,"children":[]}
            ]},"truncated":false}
            """.trimIndent(),
        )
        val doc = A11yViewBuilder.build("mt_0003", null, 1080, 2400, tree)
        assertEquals("发送", doc.items.single().text)
        assertEquals("send", doc.items.single().vid)
    }

    @Test
    fun `与父节点同文的子节点不重复出现`() {
        val tree = A11yTreeParser.parse(
            """
            {"root":{"cls":"Frame","vid":"","text":"","desc":"","box":[0,0,100,100],"click":false,"children":[
              {"cls":"Box","vid":"row","text":"同一句","desc":"","box":[0,10,100,20],"click":false,"children":[
                {"cls":"Text","vid":"row_text","text":"同一句","desc":"","box":[0,10,100,20],"click":false,"children":[]}
              ]}
            ]},"truncated":false}
            """.trimIndent(),
        )
        val doc = A11yViewBuilder.build("mt_0004", null, 1080, 2400, tree)
        assertEquals(listOf("同一句"), doc.items.map { it.text })
        assertEquals("row", doc.items.single().vid)
    }

    @Test
    fun `box 越界当没有位置，兜底整屏且判 LEFT`() {
        val tree = A11yTreeParser.parse(
            """
            {"root":{"cls":"Frame","vid":"","text":"","desc":"","box":[0,0,100,100],"click":false,"children":[
              {"cls":"Text","vid":"x","text":"坏框","desc":"","box":[-5,0,120,10],"click":false,"children":[]}
            ]},"truncated":false}
            """.trimIndent(),
        )
        val item = A11yViewBuilder.build("mt_0005", null, 1080, 2400, tree).items.single()
        assertEquals(listOf(0.0, 0.0, 100.0, 100.0), item.box)
        assertEquals(Align.LEFT, item.align)
    }

    @Test
    fun `读屏树坏掉报 E_SCHEMA_INVALID`() {
        try {
            A11yTreeParser.parse("{\"no_root\":true}")
            fail("应当抛 EngineFailure")
        } catch (e: EngineFailure) {
            assertEquals(ErrorCode.SCHEMA_INVALID, e.code)
        }
    }

    /** P47：网页把价格写成 `¥` 与 `1??9` 两个相邻节点，拼回一条 MONEY。 */
    @Test
    fun `被拆成两个节点的价格拼回一条`() {
        val tree = A11yTreeParser.parse(
            """
            {"root":{"cls":"Frame","vid":"","text":"","desc":"","box":[0,0,100,100],"click":false,"children":[
              {"cls":"Text","vid":"sym","text":"¥","desc":"","box":[30,20,33,23],"click":false,"children":[]},
              {"cls":"Text","vid":"num","text":"1??9","desc":"","box":[34,20,50,23],"click":false,"children":[]},
              {"cls":"Text","vid":"far","text":"1687人已预约","desc":"","box":[30,30,60,33],"click":false,"children":[]}
            ]},"truncated":false}
            """.trimIndent(),
        )
        val doc = A11yViewBuilder.build("mt_0007", null, 1080, 2400, tree)
        assertEquals(listOf("¥1??9", "1687人已预约"), doc.items.map { it.text })
        assertEquals(listOf(30.0, 20.0, 50.0, 23.0), doc.items[0].box)
    }

    /** P45：浏览器外壳与读屏提示语不算页面内容。 */
    @Test
    fun `浏览器外壳与读屏提示语被丢掉`() {
        val tree = A11yTreeParser.parse(
            """
            {"root":{"cls":"Frame","vid":"","text":"","desc":"","box":[0,0,100,100],"click":false,"children":[
              {"cls":"Text","vid":"a","text":"joy","desc":"","box":[2,2,8,4],"click":false,"children":[]},
              {"cls":"Text","vid":"b","text":"This image isn't labeled. Open the More Options menu at the top right.","desc":"","box":[0,4,100,6],"click":false,"children":[]},
              {"cls":"Text","vid":"c","text":"立即打开","desc":"","box":[75,8,98,10],"click":false,"children":[]},
              {"cls":"Text","vid":"d","text":"茅台飞天 53%vol 500ml","desc":"","box":[5,10,95,13],"click":false,"children":[]}
            ]},"truncated":false}
            """.trimIndent(),
        )
        val doc = A11yViewBuilder.build("mt_0008", null, 1080, 2400, tree)
        assertEquals(listOf("茅台飞天 53%vol 500ml"), doc.items.map { it.text })
    }

    // ---------- IMAGE ----------

    @Test
    fun `图片按 OCR 行组装，vid 与 depth 不编造`() {
        val ocr = OcrResult(
            width = 1080,
            height = 2400,
            lines = listOf(
                OcrLine("索尼 A7M3 全画幅微单 机身", listOf(5.0, 10.0, 95.0, 14.0)),
                OcrLine("¥4500", listOf(61.2, 22.4, 78.0, 26.1)),
                OcrLine("   ", listOf(0.0, 30.0, 10.0, 32.0)),
            ),
        )
        val doc = ImageViewBuilder.build("mt_0002", "PRODUCT", ocr)

        assertEquals(Kind.IMAGE, doc.kind)
        assertEquals(ExtractorVersion.OCR, doc.extractorVersion)
        assertEquals(1080, doc.width)
        assertEquals(listOf("索尼 A7M3 全画幅微单 机身", "¥4500"), doc.items.map { it.text })
        assertEquals(listOf(61.2, 22.4, 78.0, 26.1), doc.items[1].box)
        assertTrue(doc.items.all { it.vid.isEmpty() && it.depth == 0 })
        // 通栏第一行判 CENTER、从右半屏起笔的判 RIGHT —— golden 的 mt_0002 全写 LEFT，见 P19
        assertEquals(Align.CENTER, doc.items[0].align)
        assertEquals(Align.RIGHT, doc.items[1].align)
    }

    // ---------- 对齐规则 ----------

    @Test
    fun `对齐规则：通栏居中的判 CENTER，其余按中心点分左右`() {
        assertEquals(Align.CENTER, AlignRule.of(listOf(6.0, 8.0, 70.0, 11.0)))
        assertEquals(Align.RIGHT, AlignRule.of(listOf(50.0, 63.5, 96.0, 67.2)))
        assertEquals(Align.LEFT, AlignRule.of(listOf(4.0, 70.0, 45.0, 73.5)))
        assertEquals(Align.LEFT, AlignRule.of(null))
        // 窄但居中：不判 CENTER，避免把卡片中间的短价格判成标题
        assertEquals(Align.LEFT, AlignRule.of(listOf(40.0, 20.0, 60.0, 24.0)))
    }

    @Test
    fun `TEXT 的 box 序列化成 null 而不是省略`() {
        val doc = TextViewBuilder.build("mt_0006", null, "x")
        val item = doc.toJson().getJSONArray("items").getJSONObject(0)
        assertTrue(item.isNull("box"))
        assertEquals("LEFT", item.getString("align"))
    }
}