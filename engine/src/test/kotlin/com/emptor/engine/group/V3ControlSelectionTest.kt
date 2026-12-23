package com.emptor.engine.group

import com.emptor.engine.store.MaterialStore
import com.emptor.engine.view.A11yControlState
import com.emptor.engine.view.A11yTreeParser
import com.emptor.engine.view.A11yViewBuilder
import com.emptor.engine.view.Fixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 2026-12-23 v3.0 T1 控件选档（PR #38 的 030→031→032）：
 *
 * 选中态在 CaptureBundle 原树节点的 desc/stateDescription 里；A11yViewBuilder 以前只在
 * text 为空时才读 desc，所以 View 只剩报价；归组读平铺原树字段时 PageFacts 也没把
 * "…，已选" / "selected" 当成 selected。验收是 AB-，清除选择后的第三页保持未归类。
 */
class V3ControlSelectionTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val evidenceDir = File(
        Fixtures.repoRoot,
        "collect/evaluation/results/20261223-t1-options/read-screen-evidence/materials/ses_20261223_zzcdnf",
    )

    private val verticalFiles = listOf(
        "cap_01a2a268-d653-7e9e-bfb4-4c34b57d82d8.json", // 030：基础班选中
        "cap_01a2a268-da32-7c6e-b051-7ebc474fa715.json", // 031：进阶班选中
        "cap_01a2a268-dde0-7acd-9fd2-19bc69768de9.json", // 032：清除选择
    )

    private fun stage(store: MaterialStore, sid: String, i: Int, raw: String): String =
        store.stageBytes(
            sessionId = sid,
            sourceApp = "com.emptor.app",
            sourceKind = MaterialStore.KIND_A11Y_TREE,
            extension = "json",
            bytes = raw.toByteArray(Charsets.UTF_8),
            trigger = "USER_CAPTURE",
            width = 1080,
            height = 2280,
            capturedAt = 1_797_919_300_000L + i * 1_000L,
        ).materialId

    @Test
    fun `030到032控件选档补进View与PageFacts_规则归组为AB减`() {
        val root = tmp.newFolder("engine-control-vertical")
        val store = MaterialStore(root) { true }
        val sid = "ses_control_030"
        val raws = verticalFiles.map { File(evidenceDir, it).readText(Charsets.UTF_8) }
        val ids = raws.mapIndexed { i, raw -> stage(store, sid, i, raw) }

        // View 对照：030 基础班、031 进阶班各自带出 desc 的选中态；032 清除后没有任何选中态。
        val views = raws.map { raw ->
            A11yViewBuilder.build("mt_0002", null, 1080, 2280, A11yTreeParser.parse(raw))
        }
        assertTrue(views[0].items.first { it.vid.endsWith("tier_basic") }.text.contains("已选"))
        assertTrue(views[1].items.first { it.vid.endsWith("tier_advanced") }.text.contains("已选"))
        assertTrue(views[2].items.none { it.text.contains("已选") || it.text.contains("selected") })
        assertEquals(
            "基础班",
            PageFactsExtractor.extract(views[0].items.map { it.text }).selected,
        )
        assertEquals(
            "进阶班",
            PageFactsExtractor.extract(views[1].items.map { it.text }).selected,
        )
        assertNull(PageFactsExtractor.extract(views[2].items.map { it.text }).selected)

        // 归组事实：平铺原树字段经 MaterialStore.linesOf 带上「已选：档位」，不是靠猜。
        val f0 = PageFactsExtractor.extract(store.linesOf(store.material(ids[0])!!))
        val f1 = PageFactsExtractor.extract(store.linesOf(store.material(ids[1])!!))
        val f2 = PageFactsExtractor.extract(store.linesOf(store.material(ids[2])!!))
        assertEquals("基础班", f0.selected)
        assertEquals("进阶班", f1.selected)
        assertNull(f2.selected)
        assertTrue(f2.awaitingSelection)

        val assigned = ProductGrouper(store, GroupStore(root)).assign(sid)
        val a = assigned.materialGroups[ids[0]]
        val b = assigned.materialGroups[ids[1]]
        assertNotNull(a)
        assertNotNull(b)
        assertTrue("基础班与进阶班必须分到不同组：$a / $b", a != b)
        assertFalse("清除选择后的 032 必须保持未归类", assigned.materialGroups.containsKey(ids[2]))
        assertEquals(2, assigned.groups.size)
        assertEquals(1, assigned.ungrouped)
        assertTrue(assigned.groups.all { it.title == "周末写作课" })
    }

    @Test
    fun `横向原生selected控件态也按选中档位归组为AB减`() {
        val root = tmp.newFolder("engine-control-horizontal")
        val store = MaterialStore(root) { true }
        val sid = "ses_control_034"
        val raws = listOf(
            horizontalTree("selected", "not selected"),
            horizontalTree("not selected", "selected"),
            horizontalTree("not selected", "not selected"),
        )
        val ids = raws.mapIndexed { i, raw -> stage(store, sid, i, raw) }

        val views = raws.map { raw ->
            A11yViewBuilder.build("mt_0002", null, 1080, 2280, A11yTreeParser.parse(raw))
        }
        assertTrue(views[0].items.first { it.vid.endsWith("tier_basic") }.text.contains("selected"))
        assertTrue(views[1].items.first { it.vid.endsWith("tier_advanced") }.text.contains("selected"))
        assertEquals(
            "基础班",
            PageFactsExtractor.extract(views[0].items.map { it.text }).selected,
        )
        assertEquals(
            "进阶班",
            PageFactsExtractor.extract(views[1].items.map { it.text }).selected,
        )
        assertEquals(
            "基础班",
            PageFactsExtractor.extract(store.linesOf(store.material(ids[0])!!)).selected,
        )
        assertEquals(
            "进阶班",
            PageFactsExtractor.extract(store.linesOf(store.material(ids[1])!!)).selected,
        )

        val assigned = ProductGrouper(store, GroupStore(root)).assign(sid)
        assertNotNull(assigned.materialGroups[ids[0]])
        assertNotNull(assigned.materialGroups[ids[1]])
        assertTrue(assigned.materialGroups[ids[0]] != assigned.materialGroups[ids[1]])
        assertFalse(assigned.materialGroups.containsKey(ids[2]))
        assertTrue(assigned.groups.all { it.title == "周末写作课" })
    }

    @Test
    fun `显式已选字段优先于控件态后缀且不依赖遍历顺序`() {
        assertEquals(
            "进阶班",
            PageFactsExtractor.extract(listOf("基础班，已选", "已选：进阶班")).selected,
        )
        assertEquals(
            "进阶班",
            PageFactsExtractor.extract(listOf("已选：进阶班", "基础班，已选")).selected,
        )
        assertEquals("基础班", PageFactsExtractor.extract(listOf("基础班，已选")).selected)
    }

    @Test
    fun `充值档位保留自身面额而不是都裁成充值`() {
        val a = PageFactsExtractor.extract(listOf("充值100元，已选"))
        val b = PageFactsExtractor.extract(listOf("充值200元，已选"))
        assertEquals("充值100元", a.selected)
        assertEquals("充值200元", b.selected)
        assertTrue("$a / $b", a.conflictsWith(b))
    }

    @Test
    fun `协议勾选和开关不是班型_多个候选取中号的单选`() {
        val unselectedTree = A11yTreeParser.parse(optionTree("not selected", "not selected"))
        assertNull(A11yControlState.selectedLabel(unselectedTree))
        val unselectedTexts = A11yViewBuilder.build("mt_0001", "PRODUCT", 1080, 2280, unselectedTree)
            .items.map { it.text }
        assertTrue(unselectedTexts.contains("同意服务协议"))
        assertTrue(unselectedTexts.contains("只看有货"))
        assertFalse(unselectedTexts.any { it.contains("checked") })
        val unselectedFacts = PageFactsExtractor.extract(unselectedTexts)
        assertNull(unselectedFacts.selected)
        assertTrue(unselectedFacts.awaitingSelection)

        val selectedTree = A11yTreeParser.parse(optionTree("selected", "not selected"))
        assertEquals("基础班", A11yControlState.selectedLabel(selectedTree))
        val selectedTexts = A11yViewBuilder.build("mt_0002", "PRODUCT", 1080, 2280, selectedTree)
            .items.map { it.text }
        assertTrue(selectedTexts.contains("基础班，selected"))
        assertFalse(selectedTexts.any { it.contains("checked") })
        assertEquals("基础班", PageFactsExtractor.extract(selectedTexts).selected)
    }

    private fun horizontalTree(basicDesc: String, advancedDesc: String): String = """
        {"root":{"cls":"Frame","vid":"","text":"","desc":"","box":[0,0,100,100],"click":false,"children":[
          {"cls":"android.widget.TextView","vid":"seller","text":"松林夜校","desc":"","box":[5,11,95,15],"click":false,"children":[]},
          {"cls":"android.widget.TextView","vid":"title","text":"周末写作课","desc":"","box":[5,5,95,10],"click":false,"children":[]},
          {"cls":"android.widget.TextView","vid":"prompt","text":"请选择班型","desc":"","box":[5,16,95,20],"click":false,"children":[]},
          {"cls":"android.widget.RadioButton","vid":"com.emptor.collect.preview:id/tier_basic","text":"基础班 189 元\n支持回放","desc":"$basicDesc","box":[5,25,49,33],"click":true,"children":[]},
          {"cls":"android.widget.RadioButton","vid":"com.emptor.collect.preview:id/tier_advanced","text":"进阶班 249 元\n回放 7 天","desc":"$advancedDesc","box":[51,25,94,33],"click":true,"children":[]}
        ]},"truncated":false}
    """.trimIndent()

    private fun optionTree(basicDesc: String, advancedDesc: String): String = """
        {"root":{"cls":"Frame","vid":"","text":"","desc":"","box":[0,0,100,100],"click":false,"children":[
          {"cls":"android.widget.TextView","vid":"prompt","text":"请选择班型","desc":"","box":[5,16,95,20],"click":false,"children":[]},
          {"cls":"android.widget.RadioButton","vid":"basic","text":"基础班","desc":"$basicDesc","box":[5,25,49,33],"click":true,"children":[]},
          {"cls":"android.widget.RadioButton","vid":"advanced","text":"进阶班","desc":"$advancedDesc","box":[51,25,94,33],"click":true,"children":[]},
          {"cls":"android.widget.CheckBox","vid":"agreement","text":"同意服务协议","desc":"checked","box":[5,55,95,60],"click":true,"children":[]},
          {"cls":"android.widget.Switch","vid":"filter","text":"只看有货","desc":"checked","box":[5,61,95,66],"click":true,"children":[]}
        ]},"truncated":false}
    """.trimIndent()
}
