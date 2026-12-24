package com.emptor.engine.group

import com.emptor.engine.store.MaterialStore
import com.emptor.engine.view.Fixtures
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 2026-12-24 D5 · OCR 噪声与错字抗干扰。
 *
 * 真实 View 取自 `collect/evaluation/results/20261223-c-review/candidate-2d7afdb/image/{07,08}`，
 * 原样复制在 `engine/src/test/resources/d5/` 下——单测不依赖 collect 留档，可单独稳定复跑。
 * - 07/mt_0037（030）OCR 首行是状态栏时间「615」，「周末写作课」排在第二行；
 * - 07/mt_0038、mt_0039（031、032）与 08/mt_0040、mt_0041、mt_0042（034、033、035）
 *   把「请选择班型」读成「靖选择班型」「靖选擇班型」「靖选译班型」，
 *   清除按钮读成「清除选择」「请除选择」。
 */
class V3OcrNoiseTest {

    @get:Rule
    val tmp = TemporaryFolder()

    /** 复刻 MaterialStore.linesOf(IMAGE)：按 View.items 顺序取非空 text（不重跑 OCR）。 */
    private fun viewTexts(name: String): List<String> =
        JSONObject(Fixtures.classpathText("d5/$name.view.json"))
            .getJSONArray("items")
            .let { items ->
                (0 until items.length()).mapNotNull { i ->
                    items.optJSONObject(i)?.optString("text")?.trim()?.takeIf { it.isNotEmpty() }
                }
            }

    /** 走真实入口：IMAGE 材料入库，再把真实 View 写到 linesOf 约定的 views/<session>/<id>.view.json。 */
    private fun stageView(store: MaterialStore, root: File, sid: String, viewName: String, at: Long): String {
        val material = store.stageBytes(
            sessionId = sid,
            sourceApp = "com.emptor.app",
            sourceKind = MaterialStore.KIND_IMAGE,
            extension = "png",
            bytes = "d5-$viewName".toByteArray(Charsets.UTF_8),
            trigger = "USER_CAPTURE",
            width = 1080,
            height = 2280,
            capturedAt = at,
        )
        val dir = File(root, "views/$sid").apply { mkdirs() }
        File(dir, "${material.materialId}.view.json")
            .writeText(Fixtures.classpathText("d5/$viewName.view.json"), Charsets.UTF_8)
        return material.materialId
    }

    // ---- 030：首行状态栏时间「615」不能占首行先验 ----

    @Test
    fun `030 真实 View_状态栏时间不占首行_标题是周末写作课`() {
        val root = tmp.newFolder("d5-title-030")
        val store = MaterialStore(root) { true }
        val id = stageView(store, root, "ses_d5_title_030", "mt_0037", 1_797_919_300_000L)
        val material = store.material(id)!!
        val lines = store.linesOf(material)
        // 资源确实还是真实 View：首行是 OCR 的状态栏时间，不是清洗过的样本。
        assertEquals("615", lines.first())
        assertEquals("周末写作课", store.titleOf(material))

        // 冒号没被吞掉 / 补了前导零：同样只剥首部时间，结果一样。
        assertEquals("周末写作课", store.pickTitle(lines.toMutableList().also { it[0] = "6:15" }))
        assertEquals("周末写作课", store.pickTitle(lines.toMutableList().also { it[0] = "06:15" }))
    }

    @Test
    fun `030 到 032 真实 OCR View_三页标题都是周末写作课`() {
        val root = tmp.newFolder("d5-title-07")
        val store = MaterialStore(root) { true }
        val sid = "ses_d5_title_07"
        val views = listOf("mt_0037" to "030", "mt_0038" to "031", "mt_0039" to "032")
        views.forEachIndexed { i, (view, page) ->
            val id = stageView(store, root, sid, view, 1_797_919_300_000L + i * 1_000L)
            assertEquals("$page($view) 标题", "周末写作课", store.titleOf(store.material(id)!!))
        }
    }

    // ---- 034/035：提示行 OCR 错字 / 繁体也要触发 awaitingSelection ----

    @Test
    fun `034 到 035 真实 OCR View_错字提示行也触发 awaitingSelection`() {
        val root = tmp.newFolder("d5-facts-08")
        val store = MaterialStore(root) { true }
        val sid = "ses_d5_facts_08"
        // 材料号来自 page-facts.tsv：mt_0040=034、mt_0041=033、mt_0042=035。
        val views = listOf(
            Triple("mt_0040", "034", "靖选择班型"),
            Triple("mt_0041", "033", "靖选择班型"),
            Triple("mt_0042", "035", "靖选擇班型"),
        )
        views.forEachIndexed { i, (view, page, prompt) ->
            val id = stageView(store, root, sid, view, 1_797_919_300_000L + i * 1_000L)
            val lines = store.linesOf(store.material(id)!!)
            assertTrue("$page($view) 真实 View 应含错字提示行 $prompt", lines.contains(prompt))
            val facts = PageFactsExtractor.extract(lines)
            assertNull("$page 的 OCR 行没有选中态", facts.selected)
            assertTrue("$page awaitingSelection 应由错字提示行触发", facts.awaitingSelection)
            assertTrue("$page 应算非目标页 nonTarget", facts.nonTarget)
            assertFalse("$page 不是无目标页", facts.noTarget)
        }
    }

    @Test
    fun `034 到 035 真实 OCR View_待选页不再被误并成同一组`() {
        val root = tmp.newFolder("d5-group-08")
        val store = MaterialStore(root) { true }
        val sid = "ses_d5_group_08"
        listOf("mt_0040", "mt_0041", "mt_0042").forEachIndexed { i, view ->
            stageView(store, root, sid, view, 1_797_919_300_000L + i * 1_000L)
        }
        val assigned = ProductGrouper(store, GroupStore(root)).assign(sid)
        assertTrue(
            "OCR 无选中态且提示行待选的页不能归组：${assigned.materialGroups}",
            assigned.materialGroups.isEmpty(),
        )
        assertEquals(3, assigned.ungrouped)
        assertTrue(assigned.groups.isEmpty())
    }

    @Test
    fun `030 到 032 真实 OCR View_错读的提示行同样按待选处理不再误并`() {
        // 030 的提示行被读成「靖选译班型」、031/032 是「靖选擇班型」，三页 OCR 都没有选中态；
        // 待选事实要一致，否则 030 会被单独归组、031/032 被并成另一组（旧行为 ABB）。
        val root = tmp.newFolder("d5-group-07")
        val store = MaterialStore(root) { true }
        val sid = "ses_d5_group_07"
        listOf("mt_0037", "mt_0038", "mt_0039").forEachIndexed { i, view ->
            stageView(store, root, sid, view, 1_797_919_300_000L + i * 1_000L)
        }
        val facts = store.bySession(sid).map { PageFactsExtractor.extract(store.linesOf(it)) }
        assertTrue("三页 OCR 提示行都应判为待选", facts.all { it.awaitingSelection })
        val assigned = ProductGrouper(store, GroupStore(root)).assign(sid)
        assertTrue("待选 OCR 页不能归到任何商品组：${assigned.materialGroups}", assigned.materialGroups.isEmpty())
        assertEquals(3, assigned.ungrouped)
    }

    // ---- 边界：清除选择不是待选；错字提示只在无 selected 时生效；正常文本不命中 ----

    @Test
    fun `清除选择与请除选择都不算待选提示`() {
        // 单规格正文 + 操作按钮「清除选择」/ OCR 错读「请除选择」：按钮文案本身不得触发 awaitingSelection。
        val base = listOf("周末写作课", "清溪学堂", "基础班 199 元", "支持回放", "分享")
        val clear = PageFactsExtractor.extract(base + listOf("清除选择"))
        assertNull(clear.selected)
        assertFalse("清除选择是操作按钮，不是待选提示", clear.awaitingSelection)

        val clearOcr = PageFactsExtractor.extract(base + listOf("请除选择"))
        assertFalse("请除选择是清除选择的 OCR 错读，不是待选提示", clearOcr.awaitingSelection)

        // 繁体同理：清→请、選→选、擇→择 之后仍是「请除选择」，隔着「除」不命中「请选择」。
        assertFalse(PageFactsExtractor.extract(base + listOf("清除選擇")).awaitingSelection)
        assertFalse(PageFactsExtractor.extract(base + listOf("請除選擇")).awaitingSelection)

        // 两种清除文案同时出现也不触发。
        assertFalse(PageFactsExtractor.extract(listOf("清除选择", "请除选择")).awaitingSelection)

        // 对照：同一页把提示行换成错字「请选择」，才判待选。
        assertTrue(PageFactsExtractor.extract(base + listOf("靖选择班型")).awaitingSelection)
    }

    @Test
    fun `错字提示行只在没有 selected 时算待选_显式选中优先`() {
        // 没有 selected：三种真实错字提示行都触发 awaitingSelection。
        for (prompt in listOf("请选择班型", "靖选择班型", "靖选擇班型", "靖选译班型")) {
            val facts = PageFactsExtractor.extract(listOf("周末写作课", prompt, "基础班 199 元"))
            assertNull(prompt, facts.selected)
            assertTrue("提示行「$prompt」应触发 awaitingSelection", facts.awaitingSelection)
        }

        // 有显式「已选：…」：即使提示行还在，也不算待选（原逻辑 selected==null 才判 awaiting）。
        val explicit = PageFactsExtractor.extract(listOf("周末写作课", "靖选择班型", "已选：基础班"))
        assertEquals("基础班", explicit.selected)
        assertFalse(explicit.awaitingSelection)
        assertFalse(explicit.nonTarget)

        // 控件态的「…，已选」/「…，selected」同样压过错字提示行。
        val chosen = PageFactsExtractor.extract(
            listOf("周末写作课", "靖选擇班型", "基础班 189 元\n支持回放，selected"),
        )
        assertEquals("基础班", chosen.selected)
        assertFalse(chosen.awaitingSelection)

        // 原有显式字段优先于控件态、且不依赖遍历顺序（Review38 回归）。
        assertEquals("进阶班", PageFactsExtractor.extract(listOf("基础班，已选", "已选：进阶班")).selected)
        assertEquals("进阶班", PageFactsExtractor.extract(listOf("已选：进阶班", "基础班，已选")).selected)
    }

    @Test
    fun `提示行常见形近错字与繁体变体都算待选`() {
        val variants = listOf(
            "请选择班型", "请选擇班型", "請選擇班型", "請选择班型",
            "靖选择班型", "靖选擇班型", "靖选译班型", "请选译班型",
            "請先選擇", "选择后继续", "選擇後繼續",
        )
        for (prompt in variants) {
            val facts = PageFactsExtractor.extract(listOf("周末写作课", prompt, "基础班 199 元", "进阶班 259 元"))
            assertNull(prompt, facts.selected)
            assertTrue("提示行「$prompt」应触发 awaitingSelection", facts.awaitingSelection)
        }
    }

    @Test
    fun `普通正文没有待选提示行时不触发 awaitingSelection`() {
        // 单规格正常文案（没有「请选择…」提示，也不是多档互斥列价）：没有 selected 也不该判待选。
        val facts = PageFactsExtractor.extract(
            listOf("周末写作课", "清溪学堂", "周六直播 · 共 8 节", "进阶班 259 元，回放 90 天"),
        )
        assertNull(facts.selected)
        assertFalse(facts.awaitingSelection)
        assertFalse(facts.nonTarget)
    }

    @Test
    fun `真实 View 的 OCR 行数与非空文本与资源一致`() {
        // 防止复制资源时被清洗/截断：六个真实 View 的关键行都还在，回归测的是原始 OCR 噪声。
        assertEquals("615", viewTexts("mt_0037").first())
        assertTrue(viewTexts("mt_0037").contains("靖选译班型"))
        assertTrue(viewTexts("mt_0037").contains("请除选择"))
        assertTrue(viewTexts("mt_0038").contains("靖选擇班型"))
        assertTrue(viewTexts("mt_0039").contains("靖选擇班型"))
        assertTrue(viewTexts("mt_0040").contains("靖选择班型"))
        assertTrue(viewTexts("mt_0040").contains("清除选择"))
        assertTrue(viewTexts("mt_0041").contains("靖选择班型"))
        assertTrue(viewTexts("mt_0041").contains("请除选择"))
        assertTrue(viewTexts("mt_0042").contains("靖选擇班型"))
        assertTrue(viewTexts("mt_0042").contains("清除选择"))
    }
}
