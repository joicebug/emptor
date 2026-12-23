package com.emptor.engine.group

import com.emptor.engine.store.MaterialStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 2026-12-23 v3.0 复测的十行离线归组回归。
 *
 * 只读 `collect/evaluation/pages/NNN.txt` 的原文，每行新建空会话；不读 development.tsv，
 * 更不把预期字母、页号或文件名带进归组实现。这里覆盖 D 能独立复现的 TEXT 入口；
 * 授权读屏、分享文字、截图导入三种真实入口仍由 C 采集复测。
 */
class V3GroupingEvalTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val repoRoot: File by lazy {
        generateSequence(File(".").absoluteFile) { it.parentFile }
            .firstOrNull { File(it, "collect/evaluation/pages").isDirectory }
            ?: error("找不到 collect/evaluation/pages（当前目录 ${File(".").absolutePath}）")
    }

    private val pages: File get() = File(repoRoot, "collect/evaluation/pages")

    private fun scenario(pagesInOrder: List<String>, baseAt: Long = 1_797_919_300_000L): String {
        val store = MaterialStore(tmp.root) { true }
        val groups = GroupStore(tmp.root)
        val sid = "ses_eval_${pagesInOrder.joinToString("_")}_$baseAt"
        val staged = pagesInOrder.mapIndexed { i, page ->
            val text = File(pages, "$page.txt").readText(Charsets.UTF_8)
            store.stageBytes(
                sessionId = sid,
                sourceApp = "com.emptor.app",
                sourceKind = MaterialStore.KIND_TEXT,
                extension = "txt",
                bytes = text.toByteArray(Charsets.UTF_8),
                trigger = "USER_PASTE",
                capturedAt = baseAt + i * 1_000L,
            )
        }
        val assigned = ProductGrouper(store, groups).assign(sid)
        val letters = HashMap<String, Char>()
        return staged.joinToString("") { material ->
            val key = assigned.materialGroups[material.materialId]
            if (key == null) "-"
            else letters.getOrPut(key) { ('A' + letters.size) }.toString()
        }
    }

    @Test
    fun `v3 十行离线归组回归`() {
        val cases = listOf(
            Triple("两档、结算、开通", listOf("001", "002", "003", "004"), "ABBB"),
            Triple("基础到进阶", listOf("001", "002"), "AB"),
            Triple("进阶到基础", listOf("002", "001"), "AB"),
            Triple("同档跨店", listOf("002", "017"), "AB"),
            Triple("同页换档", listOf("023", "024"), "AB"),
            Triple("同店同档三页", listOf("002", "003", "004"), "AAA"),
            Triple("附未选档页", listOf("001", "002", "018"), "AB-"),
            Triple("六品类连续浏览", listOf("001", "007", "010", "012", "014", "016"), "ABCDEF"),
            Triple("到账、换区服", listOf("010", "011", "020"), "AAB"),
            Triple("无目标页", listOf("006", "015", "022"), "---"),
        )
        val failures = mutableListOf<String>()
        for ((name, input, expected) in cases) {
            val actual = scenario(input, baseAt = 1_797_919_300_000L + cases.indexOfFirst { it.first == name } * 100_000L)
            if (actual != expected) failures += "$name: 输入 ${input.joinToString(",")} 预期 $expected 实际 $actual"
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    @Test
    fun `v3 标题排除伪值与操作按钮_未选档和无目标可分层`() {
        val store = MaterialStore(tmp.root) { true }
        val sid = "ses_title_v3"
        val expected = mapOf(
            "001" to "周末写作基础班", "002" to "周末写作进阶班", "003" to "周末写作进阶班",
            "004" to "周末写作进阶班", "005" to "摄影用光直播课", "006" to "入门写作体验课",
            "007" to "原味蛋白粉", "008" to "原味蛋白粉", "009" to "可可蛋白粉",
            "010" to "星河点券", "011" to "星河点券", "012" to "游泳次卡", "013" to "游泳次卡",
            "014" to "云盘会员", "015" to null, "016" to "远帆 X6 微单", "017" to "周末写作进阶班",
            "018" to "周末写作课", "019" to "周末写作课", "020" to "星河点券",
            "021" to "云盘会员", "022" to null, "023" to "周末写作课", "024" to "周末写作课",
        )
        val lines = HashMap<String, List<String>>()
        for ((id, want) in expected) {
            val text = File(pages, "$id.txt").readText(Charsets.UTF_8)
            val material = store.stageBytes(
                sid, "com.emptor.app", MaterialStore.KIND_TEXT, "txt",
                text.toByteArray(Charsets.UTF_8), "USER_PASTE", capturedAt = id.toLong(),
            )
            assertEquals("$id 标题", want, store.titleOf(material))
            lines[id] = store.linesOf(material)
        }
        for (id in listOf("006", "015", "022")) {
            val f = PageFactsExtractor.extract(lines.getValue(id))
            assertTrue("$id 应识别为无目标", f.noTarget)
            assertFalse("$id 不应算待选档", f.awaitingSelection)
        }
        val pending = PageFactsExtractor.extract(lines.getValue("018"))
        assertTrue("018 是待选档页", pending.awaitingSelection)
        assertFalse("018 不是完全无目标页", pending.noTarget)
        assertEquals("基础班", PageFactsExtractor.extract(lines.getValue("023")).selected)
        assertEquals("进阶班", PageFactsExtractor.extract(lines.getValue("024")).selected)
        assertEquals("安卓星湾一区", PageFactsExtractor.extract(lines.getValue("010")).region)
        assertEquals("安卓山海二区", PageFactsExtractor.extract(lines.getValue("020")).region)
        assertEquals("清溪学堂", PageFactsExtractor.extract(lines.getValue("002")).merchant)
        assertEquals("松林夜校", PageFactsExtractor.extract(lines.getValue("017")).merchant)
        // 016 底部虽有「猜你喜欢」，但已选：单机身，不能把整页当推荐位。
        assertFalse(PageFactsExtractor.extract(lines.getValue("016")).noTarget)
    }
}
