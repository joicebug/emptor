package com.emptor.engine.group

import com.emptor.engine.store.MaterialStore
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
}
