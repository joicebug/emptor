package com.emptor.engine.group

import com.emptor.engine.pipeline.Pipeline
import com.emptor.engine.store.MaterialStore
import com.emptor.engine.store.SOURCE_MANUAL
import com.emptor.engine.view.Fixtures
import com.emptor.engine.view.ImageRasterDecoder
import com.emptor.engine.view.ImageSelectionDetector
import com.emptor.engine.view.OcrEngine
import com.emptor.engine.view.OcrLine
import com.emptor.engine.view.OcrResult
import com.emptor.engine.view.RasterImage
import com.emptor.engine.view.ViewBuilder
import com.emptor.engine.view.ViewItem
import com.emptor.engine.view.VisualMarkerKind
import com.emptor.engine.view.VisualSelectionStatus
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * 2026-12-25 C 组联调反馈回归（P0 分享多档未选档误归组 + P1 截图原图单选视觉识别）。
 *
 * - P0：真实分享文本 `share/07`（030/031/032）正序/反序均为 `AB-`，单导 032 为 `-`；
 *   单规格、组合单、订阅分期、连续结算页与人工组均不误拦。
 * - P1：使用 6 张真实原图（07 纵向 + 08 横向）配真实 OCR 框，走完整 `Pipeline → ViewBuilder →
 *   ImageSelectionDetector → ProductGrouper`，验证 `AB-` 与 4/4 选档命中，且不污染 OCR `.view.json`；
 *   并覆盖低清、模糊、仅高亮、多选冲突、图文冲突与实心勾选徽章边界。
 */
class V3SelectionAndVisualTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val evidenceRoot: File
        get() = File(Fixtures.repoRoot, "collect/evaluation/results/20261223-c-review")

    private val sprintInputs: File
        get() = File(Fixtures.repoRoot, "collect/evaluation/sprint24/inputs")

    // ------------------------------------------------------------------ P0: 分享多档未选档

    @Test
    fun `P0 分享07正序反序均为AB减_单独导入032保持未归类`() {
        val share07 = File(evidenceRoot, "candidate-2d7afdb/share/07")
        val t030 = File(share07, "mt_0030.txt").readText(Charsets.UTF_8)
        val t031 = File(share07, "mt_0031.txt").readText(Charsets.UTF_8)
        val t032 = File(share07, "mt_0032.txt").readText(Charsets.UTF_8)

        assertEquals("AB-", runTextGrouping("p0-fwd", listOf(t030, t031, t032)))
        assertEquals("AB-", runTextGrouping("p0-rev", listOf(t031, t030, t032)))
        assertEquals("-", runTextGrouping("p0-solo", listOf(t032)))

        // 032 自身事实明确为 awaitingSelection=true、selected=null。
        val f032 = PageFactsExtractor.extract(t032.lines())
        assertNull(f032.selected)
        assertTrue(f032.awaitingSelection)
        assertTrue(f032.nonTarget)
    }

    @Test
    fun `P0 方案A_分享09中033因缺选档文本诚实落未归类_读屏001到004仍ABBB`() {
        val share09 = File(evidenceRoot, "candidate-2d7afdb/share/09")
        val s031 = File(share09, "mt_0034.txt").readText(Charsets.UTF_8)
        val s033 = File(share09, "mt_0035.txt").readText(Charsets.UTF_8)
        // 方案 A：033 分享原文不含「已选：…」，与 032 结构同构，不能猜档，诚实落 A-。
        assertEquals("A-", runTextGrouping("p0-share09", listOf(s031, s033)))

        // 读屏 001→002→003→004 仍保持 ABBB。
        val readDir = File(evidenceRoot, "candidate-2d7afdb/read/materials/ses_20261223_03vf9m")
        val readFiles = listOf(
            "cap_01a2a2dc-e90c-7cb7-9f93-5dabad7967ba.json",
            "cap_01a2a2dc-ed3e-7fe6-a984-e3d1e4a66893.json",
            "cap_01a2a2dc-f127-750f-9c85-748357477097.json",
            "cap_01a2a2dc-f576-7a64-b9c9-9c825259f9ef.json",
        )
        val root = tmp.newFolder("p0-read01")
        val store = MaterialStore(root) { true }
        val sid = "ses_p0_read01"
        val ids = readFiles.mapIndexed { i, name ->
            store.stageBytes(
                sid, "com.emptor.app", MaterialStore.KIND_A11Y_TREE, "json",
                File(readDir, name).readBytes(), "USER_CAPTURE",
                capturedAt = 1_797_919_300_000L + i * 1_000L,
            ).materialId
        }
        val assigned = ProductGrouper(store, GroupStore(root)).assign(sid)
        assertEquals("ABBB", patternOf(ids, assigned.materialGroups))
    }

    @Test
    fun `P0 不误拦单规格_组合单_订阅分期_连续结算页与人工指定组`() {
        // 1) 单规格详情页（无已选行）正常成组。
        val singleSpec = listOf(
            "周末写作进阶班\n清溪学堂\n进阶班 259 元\n回放 90 天",
            "周末写作进阶班\n清溪学堂\n周六直播 · 共 8 节\n课后作业批改",
        )
        assertEquals("AA", runTextGrouping("p0-single", singleSpec))

        // 2) 组合单（含 C2 合成样例 415/416 与多品目合计清单）正常成组，不误判待选。
        val combo415 = File(sprintInputs, "415.txt").readText(Charsets.UTF_8)
        val combo416 = File(sprintInputs, "416.txt").readText(Charsets.UTF_8)
        assertFalse(PageFactsExtractor.extract(combo415.lines()).nonTarget)
        assertFalse(PageFactsExtractor.extract(combo416.lines()).nonTarget)
        assertEquals("AA", runTextGrouping("p0-combo", listOf(combo415, combo416)))

        // 3) 订阅分期价格（首月 6 元 + 次月续费 18 元，即使没有「已选：」）不是互斥多档。
        val subNoSelected = "山海云盘会员\n首月 6 元\n次月起每月自动续费 18 元"
        assertFalse(PageFactsExtractor.extract(subNoSelected.lines()).awaitingSelection)
        assertEquals("A", runTextGrouping("p0-sub", listOf(subNoSelected)))

        // 4) 无档位的连续结算/订单页（即使同时列出基础班和进阶班明细）因含结算/实付信号不被拦。
        val checkoutPages = listOf(
            "周末写作课\n清溪学堂\n确认订单\n基础班 199 元\n进阶班 259 元\n合计 458 元",
            "周末写作课\n清溪学堂\n订单号：20261224001\n实付 458 元\n已付款",
        )
        assertEquals("AA", runTextGrouping("p0-checkout", checkoutPages))

        // 5) 人工指定组（MANUAL）绝不被重算覆盖，哪怕材料是 032。
        val root = tmp.newFolder("p0-manual")
        val store = MaterialStore(root) { true }
        val grouper = ProductGrouper(store, GroupStore(root))
        val sid = "ses_p0_manual"
        val share07 = File(evidenceRoot, "candidate-2d7afdb/share/07")
        val m032 = store.stageBytes(
            sid, "com.emptor.app", MaterialStore.KIND_TEXT, "txt",
            File(share07, "mt_0032.txt").readBytes(), "USER_SHARE",
            capturedAt = 1_797_919_300_000L,
        )
        assertEquals(1, grouper.assign(sid).ungrouped)
        store.setProductGroups(sid, mapOf(m032.materialId to "g_0009"), SOURCE_MANUAL)
        val after = grouper.assign(sid)
        assertEquals("g_0009", after.materialGroups[m032.materialId])
        assertEquals(0, after.ungrouped)
    }

    // ------------------------------------------------------------------ P1: 截图原图视觉选档

    @Test
    fun `P1 纵向07三张真实原图走Pipeline识别选档_归组AB减且不污染View原文`() = runBlocking {
        val imgDir = File(evidenceRoot, "candidate-2d7afdb/image/07")
        val cases = listOf(
            Triple("030", File(imgDir, "mt_0037.png"), "d5/mt_0037.view.json"),
            Triple("031", File(imgDir, "mt_0038.png"), "d5/mt_0038.view.json"),
            Triple("032", File(imgDir, "mt_0039.png"), "d5/mt_0039.view.json"),
        )
        val result = runImagePipeline("p1-vertical-07", cases)
        assertEquals("AB-", result.pattern)
        assertEquals(listOf("基础班", "进阶班", null), result.selected)
        assertEquals(
            listOf(VisualSelectionStatus.UNIQUE, VisualSelectionStatus.UNIQUE, VisualSelectionStatus.NONE),
            result.evidences.map { it?.status },
        )
        // 证据完整：记录原图材料号、标记坐标、选项坐标与选项文字，且 View 原文不含推断的「已选」。
        val ev0 = result.evidences[0]!!
        assertEquals(result.materialIds[0], ev0.materialId)
        assertEquals(VisualMarkerKind.RADIO_DOT, ev0.markerKind)
        assertEquals("基础班 199元", ev0.optionText)
        assertNotNull(ev0.optionBox)
        assertNotNull(ev0.markerBox)
        assertTrue(ev0.markerBox!![0] < ev0.optionBox!![0])
        result.viewJsons.forEach { json ->
            assertFalse("不得把视觉推断写进 OCR 原文：$json", json.contains("已选"))
        }
    }

    @Test
    fun `P1 横向08三张真实原图走Pipeline识别选档_归组AB减且不污染View原文`() = runBlocking {
        val imgDir = File(evidenceRoot, "baseline-735f449/image/08")
        val cases = listOf(
            Triple("034", File(imgDir, "mt_0027.png"), "d5/mt_0040.view.json"),
            Triple("033", File(imgDir, "mt_0028.png"), "d5/mt_0041.view.json"),
            Triple("035", File(imgDir, "mt_0029.png"), "d5/mt_0042.view.json"),
        )
        val result = runImagePipeline("p1-horizontal-08", cases)
        assertEquals("AB-", result.pattern)
        assertEquals(listOf("基础班", "进阶班", null), result.selected)
        assertEquals(
            listOf(VisualSelectionStatus.UNIQUE, VisualSelectionStatus.UNIQUE, VisualSelectionStatus.NONE),
            result.evidences.map { it?.status },
        )
        val ev1 = result.evidences[1]!!
        assertEquals(VisualMarkerKind.RADIO_DOT, ev1.markerKind)
        assertEquals("进阶班 249 元", ev1.optionText)
        // 横向右列标记必须落在右半屏（> 45%），证明未串扰左列。
        assertTrue("右列单选框应在右半屏：${ev1.markerBox}", ev1.markerBox!![0] > 45.0)
        result.viewJsons.forEach { json ->
            assertFalse("不得把视觉推断写进 OCR 原文：$json", json.contains("已选"))
        }
    }

    @Test
    fun `P1 低清_模糊_仅高亮_多选冲突与图文冲突一律不猜档_勾选徽章可识别`() {
        val realBasicFile = File(evidenceRoot, "candidate-2d7afdb/image/07/mt_0037.png")
        val realAdvFile = File(evidenceRoot, "candidate-2d7afdb/image/07/mt_0038.png")
        val realNoneFile = File(evidenceRoot, "candidate-2d7afdb/image/07/mt_0039.png")
        val items = loadViewItems("d5/mt_0037.view.json")
        val lines = items.map { it.text }

        val basicImg = toArrayRaster(ImageRasterDecoder.decode(realBasicFile)!!)
        val advImg = toArrayRaster(ImageRasterDecoder.decode(realAdvFile)!!)
        val noneImg = toArrayRaster(ImageRasterDecoder.decode(realNoneFile)!!)

        // 1) 低清缩小图（216x456）→ LOW_RES，不猜档。
        val lowRes = basicImg.downscale(5)
        val evLow = ImageSelectionDetector.detect("mt_low", lowRes, items)!!
        assertEquals(VisualSelectionStatus.LOW_RES, evLow.status)
        assertNull(evLow.selectedLabel)
        assertTrue(PageFactsExtractor.extract(lines, evLow).awaitingSelection)

        // 2) 重度模糊图（在单选区域做 7x7 盒式模糊）→ 不猜档。
        val blurred = basicImg.boxBlurRegion(60, 590, 155, 900, radius = 7)
        val evBlur = ImageSelectionDetector.detect("mt_blur", blurred, items)!!
        assertTrue("模糊图不应判 UNIQUE：${evBlur.status}", evBlur.status != VisualSelectionStatus.UNIQUE)
        assertNull(evBlur.selectedLabel)
        assertTrue(PageFactsExtractor.extract(lines, evBlur).awaitingSelection)

        // 3) 仅有背景高亮（在未选图第一张卡片铺淡蓝色底，没有实心单选点）→ NONE，不猜档。
        val highlightOnly = noneImg.copy()
        for (y in 545..730) {
            for (x in 65..1015) {
                if (highlightOnly.argb(x, y) == 0xFFFFFFFF.toInt()) {
                    highlightOnly.set(x, y, 0xFFE6F2FF.toInt())
                }
            }
        }
        val evHigh = ImageSelectionDetector.detect("mt_high", highlightOnly, items)!!
        assertEquals(VisualSelectionStatus.NONE, evHigh.status)
        assertNull(evHigh.selectedLabel)

        // 4) 多处选中冲突（两行同时画上实心圆点）→ CONFLICT，不猜档。
        val doubleSelected = basicImg.copy()
        for (y in 815..885) {
            for (x in 70..145) {
                doubleSelected.set(x, y, advImg.argb(x, y))
            }
        }
        val evDup = ImageSelectionDetector.detect("mt_dup", doubleSelected, items)!!
        assertEquals(VisualSelectionStatus.CONFLICT, evDup.status)
        assertNull(evDup.selectedLabel)
        assertTrue(PageFactsExtractor.extract(lines, evDup).awaitingSelection)

        // 5) 图文冲突（原图选中基础班，但 OCR 文本含「已选：进阶班」）→ CONFLICT，保持待确认。
        val conflictItems = items + ViewItem(
            text = "已选：进阶班",
            box = listOf(15.0, 41.0, 40.0, 43.0),
            align = "LEFT",
            depth = 0,
            vid = "",
        )
        val evConflict = ImageSelectionDetector.detect("mt_conflict", basicImg, conflictItems)!!
        assertEquals(VisualSelectionStatus.CONFLICT, evConflict.status)
        assertNull(evConflict.selectedLabel)
        val conflictFacts = PageFactsExtractor.extract(conflictItems.map { it.text }, evConflict)
        assertNull(conflictFacts.selected)
        assertTrue(conflictFacts.awaitingSelection)

        // 6) 实心勾选徽章（第一行改成实心圆内嵌白色勾，第二行保持空心圆）→ UNIQUE + CHECK_BADGE。
        val checkBadge = noneImg.copy()
        val cx = 105
        val cy = 638
        val rad = 25
        for (y in (cy - rad)..(cy + rad)) {
            for (x in (cx - rad)..(cx + rad)) {
                val d = sqrt(((x - cx) * (x - cx) + (y - cy) * (y - cy)).toDouble())
                if (d <= rad) checkBadge.set(x, y, 0xFF0F594A.toInt())
            }
        }
        // 在圆心画一条白色对勾。
        for (t in 0..8) {
            checkBadge.fillSquare(cx - 10 + t, cy + t - 1, 2, 0xFFFFFFFF.toInt())
        }
        for (t in 0..14) {
            checkBadge.fillSquare(cx - 2 + t, cy + 7 - t, 2, 0xFFFFFFFF.toInt())
        }
        val evCheck = ImageSelectionDetector.detect("mt_check", checkBadge, items)!!
        assertEquals(VisualSelectionStatus.UNIQUE, evCheck.status)
        assertEquals("基础班", evCheck.selectedLabel)
        assertEquals(VisualMarkerKind.CHECK_BADGE, evCheck.markerKind)
    }

    // ------------------------------------------------------------------ helpers

    private data class ImagePipelineSummary(
        val pattern: String,
        val materialIds: List<String>,
        val selected: List<String?>,
        val evidences: List<com.emptor.engine.view.VisualSelectionEvidence?>,
        val viewJsons: List<String>,
    )

    private suspend fun runImagePipeline(
        name: String,
        cases: List<Triple<String, File, String>>,
    ): ImagePipelineSummary {
        val root = tmp.newFolder(name)
        val store = MaterialStore(root) { true }
        val sid = "ses_$name"
        val ocrByPath = HashMap<String, OcrResult>()
        val ids = cases.mapIndexed { i, (_, pngFile, viewRes) ->
            val material = store.stageBytes(
                sessionId = sid,
                sourceApp = "com.emptor.app",
                sourceKind = MaterialStore.KIND_IMAGE,
                extension = "png",
                bytes = pngFile.readBytes(),
                trigger = "USER_CAPTURE",
                width = 1080,
                height = 2280,
                capturedAt = 1_797_919_300_000L + i * 1_000L,
            )
            ocrByPath[File(root, material.rawPath).canonicalPath] = loadOcrResult(viewRes)
            material.materialId
        }
        val ocr = OcrEngine { file ->
            ocrByPath[file.canonicalPath] ?: error("未找到模拟 OCR：${file.canonicalPath}")
        }
        val pipeline = Pipeline(
            viewBuilder = ViewBuilder(root, ocr = ocr),
            materialsOf = { store.bySession(it) },
            reportDir = root,
            fallbackGrouper = ProductGrouper(store, GroupStore(root)),
        )
        val report = pipeline.run(sid, "job_$name")
        assertTrue("Pipeline 应成功：${report.failures}", report.ok)

        val mats = ids.map { store.material(it)!! }
        val groups = mats.mapNotNull { m -> m.productKey?.let { m.materialId to it } }.toMap()
        val evidences = mats.map { store.visualSelectionOf(it) }
        val selected = mats.map { m ->
            PageFactsExtractor.extract(store.linesOf(m), store.visualSelectionOf(m)).selected
        }
        val viewJsons = ids.map { id ->
            File(root, "views/$sid/$id.view.json").readText(Charsets.UTF_8)
        }
        return ImagePipelineSummary(
            pattern = patternOf(ids, groups),
            materialIds = ids,
            selected = selected,
            evidences = evidences,
            viewJsons = viewJsons,
        )
    }

    private fun runTextGrouping(name: String, texts: List<String>): String {
        val root = tmp.newFolder(name)
        val store = MaterialStore(root) { true }
        val sid = "ses_$name"
        val ids = texts.mapIndexed { i, text ->
            store.stageBytes(
                sessionId = sid,
                sourceApp = "com.emptor.app",
                sourceKind = MaterialStore.KIND_TEXT,
                extension = "txt",
                bytes = text.toByteArray(Charsets.UTF_8),
                trigger = "USER_SHARE",
                capturedAt = 1_797_919_300_000L + i * 1_000L,
            ).materialId
        }
        val assigned = ProductGrouper(store, GroupStore(root)).assign(sid)
        return patternOf(ids, assigned.materialGroups)
    }

    private fun patternOf(ids: List<String>, materialGroups: Map<String, String>): String {
        val letters = LinkedHashMap<String, Char>()
        return ids.joinToString("") { id ->
            val key = materialGroups[id]
            if (key == null) "-"
            else letters.getOrPut(key) { ('A' + letters.size) }.toString()
        }
    }

    private fun loadOcrResult(classpath: String): OcrResult {
        val root = JSONObject(Fixtures.classpathText(classpath))
        val items = root.getJSONArray("items")
        val lines = (0 until items.length()).map { i ->
            val o = items.getJSONObject(i)
            val boxArr = o.getJSONArray("box")
            OcrLine(
                text = o.getString("text"),
                box = List(4) { j -> boxArr.getDouble(j) },
            )
        }
        return OcrResult(root.getInt("width"), root.getInt("height"), lines)
    }

    private fun loadViewItems(classpath: String): List<ViewItem> =
        loadOcrResult(classpath).lines.map { ViewItem(it.text, it.box, "LEFT", 0, "") }

    private class ArrayRaster(
        override val width: Int,
        override val height: Int,
        private val pixels: IntArray,
    ) : RasterImage {
        override fun argb(x: Int, y: Int): Int = pixels[y * width + x]
        fun set(x: Int, y: Int, argb: Int) {
            if (x in 0 until width && y in 0 until height) pixels[y * width + x] = argb
        }
        fun fillSquare(cx: Int, cy: Int, r: Int, argb: Int) {
            for (y in (cy - r)..(cy + r)) for (x in (cx - r)..(cx + r)) set(x, y, argb)
        }
        fun copy(): ArrayRaster = ArrayRaster(width, height, pixels.copyOf())
        fun downscale(factor: Int): ArrayRaster {
            val nw = width / factor
            val nh = height / factor
            val out = IntArray(nw * nh)
            for (y in 0 until nh) {
                for (x in 0 until nw) {
                    out[y * nw + x] = argb(x * factor, y * factor)
                }
            }
            return ArrayRaster(nw, nh, out)
        }
        fun boxBlurRegion(x0: Int, y0: Int, x1: Int, y1: Int, radius: Int): ArrayRaster {
            val out = copy()
            for (y in max(0, y0)..min(height - 1, y1)) {
                for (x in max(0, x0)..min(width - 1, x1)) {
                    var rs = 0
                    var gs = 0
                    var bs = 0
                    var cnt = 0
                    for (dy in -radius..radius) {
                        val ny = (y + dy).coerceIn(0, height - 1)
                        for (dx in -radius..radius) {
                            val nx = (x + dx).coerceIn(0, width - 1)
                            val p = argb(nx, ny)
                            rs += (p ushr 16) and 0xFF
                            gs += (p ushr 8) and 0xFF
                            bs += p and 0xFF
                            cnt++
                        }
                    }
                    out.set(x, y, (0xFF shl 24) or ((rs / cnt) shl 16) or ((gs / cnt) shl 8) or (bs / cnt))
                }
            }
            return out
        }
    }

    private fun toArrayRaster(src: RasterImage): ArrayRaster = src.use { r ->
        val arr = IntArray(r.width * r.height)
        for (y in 0 until r.height) {
            for (x in 0 until r.width) {
                arr[y * r.width + x] = r.argb(x, y)
            }
        }
        ArrayRaster(r.width, r.height, arr)
    }
}
