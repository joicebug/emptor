package com.emptor.engine.group

import com.emptor.engine.pipeline.Pipeline
import com.emptor.engine.store.MaterialStore
import com.emptor.engine.view.Fixtures
import com.emptor.engine.view.OcrEngine
import com.emptor.engine.view.OcrLine
import com.emptor.engine.view.OcrResult
import com.emptor.engine.view.ViewBuilder
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 2026-12-23 v3.0 P1-01：截图 OCR 有文字却全部未归类。
 *
 * 原因链：`MaterialStore.titleOf` 只读 TEXT/A11Y_TREE；IMAGE 的 OCR 文字只在 ② 落盘的 View 里。
 * 这里用假 OCR 走真实 Pipeline（② 建 View → 写盘 → ⑥ 归组），证明归组能看到同一份 OCR 文字，
 * 并且仍按已选档位把 023/024 分开、把 004 接回 024。
 */
class V3OcrGroupingTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun pageLines(id: String): List<String> =
        File(Fixtures.repoRoot, "collect/evaluation/pages/$id.txt").readText(Charsets.UTF_8)
            .lines().map { it.trim() }.filter { it.isNotEmpty() }

    @Test
    fun `截图 OCR 文本进入 View 后可按同一套事实归组`() = runBlocking {
        val root = tmp.newFolder("engine-ocr")
        val store = MaterialStore(root) { true }
        val sid = "ses_ocr_v3"
        val expected = linkedMapOf(
            "023" to pageLines("023"),
            "024" to pageLines("024"),
            "004" to pageLines("004"),
        )
        val queue = ArrayDeque(expected.values.toList())
        val ocr = OcrEngine { _ ->
            val lines = queue.removeFirst()
            OcrResult(
                width = 1080,
                height = 2280,
                lines = lines.mapIndexed { i, text ->
                    OcrLine(text, listOf(4.0, 4.0 + i * 6.0, 96.0, 8.0 + i * 6.0))
                },
            )
        }
        val images = expected.keys.map { id ->
            store.stageImage(
                sessionId = sid,
                sourceApp = "com.emptor.app",
                bytes = "fake-image-$id".toByteArray(Charsets.UTF_8),
                trigger = "USER_CAPTURE",
            ).materialId
        }
        assertNull("归组前没有 View 时图片没有标题", store.titleOf(store.material(images[0])!!))

        val pipeline = Pipeline(
            viewBuilder = ViewBuilder(root, ocr = ocr),
            materialsOf = { store.bySession(it) },
            reportDir = root,
            fallbackGrouper = ProductGrouper(store, GroupStore(root)),
        )
        val report = pipeline.run(sid, "job_ocr_v3")
        assertTrue(report.failures.toString(), report.ok)
        assertTrue("OCR 文本要落成 View", File(root, "views/$sid/${images[0]}.view.json").isFile)

        val mats = store.bySession(sid)
        assertEquals(3, mats.size)
        assertEquals(
            listOf("周末写作课", "周末写作课", "周末写作进阶班"),
            mats.map { store.titleOf(it) },
        )
        val assigned = GroupStore(root).load(sid)
        assertEquals(2, assigned.size)
        val groups = store.bySession(sid).associate { it.materialId to it.productKey }
        assertTrue(groups.getValue(images[1]) == groups.getValue(images[2]))
        assertTrue(groups.getValue(images[0]) != groups.getValue(images[1]))
        assertEquals("g_0001", groups.getValue(images[0]))
        assertEquals("g_0002", groups.getValue(images[1]))
        assertEquals("g_0002", groups.getValue(images[2]))
    }
}
