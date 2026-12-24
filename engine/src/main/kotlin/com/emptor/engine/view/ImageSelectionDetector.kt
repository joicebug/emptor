package com.emptor.engine.view

import android.graphics.BitmapFactory
import com.emptor.engine.group.OptionFamily
import com.emptor.engine.group.PageFactsExtractor
import com.emptor.engine.group.PricedOption
import java.io.Closeable
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * 截图原图的像素访问接口：Android 端由 [BitmapFactory] 驱动，JVM 单测通过 `ImageIO` 驱动，
 * 两条路径跑完全相同的像素检测算法，不引入额外第三方视觉依赖。
 */
internal interface RasterImage : Closeable {
    val width: Int
    val height: Int
    fun argb(x: Int, y: Int): Int
    override fun close() {}
}

internal object ImageRasterDecoder {

    fun decode(file: File): RasterImage? {
        if (!file.isFile) return null
        decodeAndroid(file)?.let { return it }
        return decodeJvm(file)
    }

    private fun decodeAndroid(file: File): RasterImage? = runCatching {
        val bmp = BitmapFactory.decodeFile(file.absolutePath) ?: return@runCatching null
        if (bmp.width <= 0 || bmp.height <= 0) {
            bmp.recycle()
            return@runCatching null
        }
        object : RasterImage {
            override val width: Int = bmp.width
            override val height: Int = bmp.height
            override fun argb(x: Int, y: Int): Int = bmp.getPixel(x, y)
            override fun close() {
                if (!bmp.isRecycled) bmp.recycle()
            }
        }
    }.getOrNull()

    /** JVM 单测兜底（反射调用 `javax.imageio.ImageIO`，避免 Android 编译期依赖 `java.awt`）。 */
    private fun decodeJvm(file: File): RasterImage? = runCatching {
        val imageIo = Class.forName("javax.imageio.ImageIO")
        val read = imageIo.getMethod("read", File::class.java)
        val buffered = read.invoke(null, file) ?: return@runCatching null
        val cls = buffered.javaClass
        val w = cls.getMethod("getWidth").invoke(buffered) as Int
        val h = cls.getMethod("getHeight").invoke(buffered) as Int
        if (w <= 0 || h <= 0) return@runCatching null
        val pixels = IntArray(w * h)
        val getRgb = cls.getMethod(
            "getRGB",
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
            IntArray::class.java,
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
        )
        getRgb.invoke(buffered, 0, 0, w, h, pixels, 0, w)
        object : RasterImage {
            override val width: Int = w
            override val height: Int = h
            override fun argb(x: Int, y: Int): Int = pixels[y * w + x]
        }
    }.getOrNull()
}

/**
 * 截图单选/勾选视觉选档检测器（P1）。
 *
 * 原则：
 * - 只依据 OCR 候选项框定位其左邻区域，检测圆环+圆点（单选按钮）或实心勾选徽章；
 * - 纵向按行裁剪、横向按列裁剪，避免左右或上下候选项串扰；
 * - 仅在「至少两个同族候选项、恰好 1 个选中标记 + 至少 1 个对照未选空心环、分辨率与清晰度达标、
 *   且与 OCR 明写 `已选：` 不冲突」时产出 `UNIQUE`；
 * - 低清/模糊、仅卡片背景高亮、多处选中、无对照空心环、图文冲突全部保持待确认，绝不猜档；
 * - 只产出伴随证据 [VisualSelectionEvidence]，绝不改写 OCR 原文 `ViewItem.text`。
 */
internal object ImageSelectionDetector {

    private const val MIN_IMAGE_DIM = 320
    private const val MIN_LINE_HEIGHT = 16
    private const val MIN_MARKER_DIM = 12
    private const val FG_COLOR_DIST = 48.0
    private const val MIN_MARKER_CONTRAST = 65.0
    private const val MIN_EDGE_GRADIENT = 45.0

    private data class Candidate(
        val item: ViewItem,
        val option: PricedOption,
        val x1: Int,
        val y1: Int,
        val x2: Int,
        val y2: Int,
    )

    private enum class MarkerState { SELECTED_RADIO, SELECTED_BADGE, UNSELECTED_HOLLOW, BLURRED }

    private data class MarkerHit(
        val state: MarkerState,
        val boxPct: List<Double>,
        val score: Double,
        val minX: Int = 0,
        val minY: Int = 0,
        val maxX: Int = 0,
        val maxY: Int = 0,
    )

    fun detect(materialId: String, imageFile: File, items: List<ViewItem>): VisualSelectionEvidence? {
        val candidatesRaw = extractCandidates(items)
        if (candidatesRaw.isEmpty()) return null
        val raster = ImageRasterDecoder.decode(imageFile) ?: return null
        return raster.use { detect(materialId, it, items) }
    }

    fun detect(materialId: String, image: RasterImage, items: List<ViewItem>): VisualSelectionEvidence? {
        val raw = extractCandidates(items)
        if (raw.isEmpty()) return null

        val w = image.width
        val h = image.height
        val candidates = raw.map { (item, opt) ->
            val box = item.box!!
            Candidate(
                item = item,
                option = opt,
                x1 = (box[0] * w / 100.0).toInt().coerceIn(0, w - 1),
                y1 = (box[1] * h / 100.0).toInt().coerceIn(0, h - 1),
                x2 = (box[2] * w / 100.0).toInt().coerceIn(1, w),
                y2 = (box[3] * h / 100.0).toInt().coerceIn(1, h),
            )
        }

        if (w < MIN_IMAGE_DIM || h < MIN_IMAGE_DIM || candidates.any { (it.y2 - it.y1) < MIN_LINE_HEIGHT }) {
            return VisualSelectionEvidence(
                materialId = materialId,
                status = VisualSelectionStatus.LOW_RES,
                candidateCount = candidates.size,
                reason = "原图或候选项文字分辨率过低，保持待确认",
            )
        }

        val selected = mutableListOf<Pair<Candidate, MarkerHit>>()
        val unselected = mutableListOf<Pair<Candidate, MarkerHit>>()
        var sawBlurred = false

        for (cand in candidates) {
            val hit = inspectLeftMarker(image, cand, candidates) ?: continue
            when (hit.state) {
                MarkerState.SELECTED_RADIO, MarkerState.SELECTED_BADGE -> selected += cand to hit
                MarkerState.UNSELECTED_HOLLOW -> unselected += cand to hit
                MarkerState.BLURRED -> sawBlurred = true
            }
        }

        if (sawBlurred) {
            return VisualSelectionEvidence(
                materialId = materialId,
                status = VisualSelectionStatus.LOW_RES,
                candidateCount = candidates.size,
                selectedCount = selected.size,
                unselectedCount = unselected.size,
                reason = "单选标记模糊或对比度不足，保持待确认",
            )
        }
        if (selected.size > 1) {
            return VisualSelectionEvidence(
                materialId = materialId,
                status = VisualSelectionStatus.CONFLICT,
                candidateCount = candidates.size,
                selectedCount = selected.size,
                unselectedCount = unselected.size,
                reason = "检测到多个选中标记，保持待确认",
            )
        }
        if (selected.isEmpty()) {
            return VisualSelectionEvidence(
                materialId = materialId,
                status = VisualSelectionStatus.NONE,
                candidateCount = candidates.size,
                selectedCount = 0,
                unselectedCount = unselected.size,
                reason = "未检测到已选单选或勾选标记",
            )
        }
        if (unselected.isEmpty()) {
            return VisualSelectionEvidence(
                materialId = materialId,
                status = VisualSelectionStatus.AMBIGUOUS,
                candidateCount = candidates.size,
                selectedCount = selected.size,
                unselectedCount = 0,
                reason = "缺少对照未选标记，无法确认互斥单选组",
            )
        }

        val (winner, hit) = selected.single()
        val textSelected = PageFactsExtractor.extract(items.map { it.text }).selected
        if (textSelected != null && textSelected != winner.option.normalized) {
            return VisualSelectionEvidence(
                materialId = materialId,
                status = VisualSelectionStatus.CONFLICT,
                optionText = winner.item.text,
                optionBox = winner.item.box,
                markerBox = hit.boxPct,
                markerKind = markerKindOf(hit.state),
                candidateCount = candidates.size,
                selectedCount = 1,
                unselectedCount = unselected.size,
                reason = "原图选中标记（${winner.option.label}）与 OCR 文本已选（$textSelected）冲突，保持待确认",
            )
        }

        return VisualSelectionEvidence(
            materialId = materialId,
            status = VisualSelectionStatus.UNIQUE,
            selectedLabel = winner.option.label,
            optionText = winner.item.text,
            optionBox = winner.item.box,
            markerBox = hit.boxPct,
            markerKind = markerKindOf(hit.state),
            candidateCount = candidates.size,
            selectedCount = 1,
            unselectedCount = unselected.size,
            reason = null,
        )
    }

    private fun markerKindOf(state: MarkerState): String = when (state) {
        MarkerState.SELECTED_RADIO -> VisualMarkerKind.RADIO_DOT
        MarkerState.SELECTED_BADGE -> VisualMarkerKind.CHECK_BADGE
        else -> VisualMarkerKind.RADIO_DOT
    }

    /** 只保留同族下出现 ≥2 个不同带价选项的候选，且必须有有效 OCR 框。 */
    private fun extractCandidates(items: List<ViewItem>): List<Pair<ViewItem, PricedOption>> {
        val parsed = items.mapNotNull { item ->
            val box = item.box
            if (box == null || box.size < 4) return@mapNotNull null
            val opt = PageFactsExtractor.extractPricedOption(item.text) ?: return@mapNotNull null
            item to opt
        }
        val validFamilies: Set<OptionFamily> = parsed
            .groupBy { it.second.family }
            .filterValues { group -> group.map { it.second.normalized }.toSet().size >= 2 }
            .keys
        if (validFamilies.isEmpty()) return emptyList()
        return parsed.filter { it.second.family in validFamilies }
    }

    private fun inspectLeftMarker(
        image: RasterImage,
        cand: Candidate,
        all: List<Candidate>,
    ): MarkerHit? {
        val lineH = max(1, cand.y2 - cand.y1)
        // 横向并列时，左边界截在左侧相邻选项的右边缘之后，绝不越界读到左边卡片。
        val leftNeighborMaxX = all
            .filter { it !== cand && abs(it.y1 - cand.y1) < (1.5 * lineH).toInt() && it.x2 <= cand.x1 }
            .maxOfOrNull { it.x2 }
        val leftLimit = if (leftNeighborMaxX != null) leftNeighborMaxX + 4 else 0
        val rx1 = max(leftLimit, cand.x1 - (3.2 * lineH).toInt()).coerceIn(0, image.width - 1)
        val rx2 = (cand.x1 - 2).coerceIn(rx1, image.width)

        // 纵向堆叠时，下边界截在同列下一候选项的上边缘之前。
        val nextRowMinY = all
            .filter { it !== cand && it.x1 < cand.x2 && it.x2 > rx1 && it.y1 > cand.y1 }
            .minOfOrNull { it.y1 }
        val bottomLimit = if (nextRowMinY != null) nextRowMinY - 4 else image.height
        val ry1 = max(0, cand.y1 - (0.35 * lineH).toInt())
        val ry2 = min(image.height, min(bottomLimit, cand.y2 + (1.8 * lineH).toInt()))

        val rw = rx2 - rx1
        val rh = ry2 - ry1
        if (rw < MIN_MARKER_DIM || rh < MIN_MARKER_DIM) return null

        // 用 ROI 内最亮的 30% 像素估算卡片局部背景色：纯底色高亮卡片背景距离接近 0，不误触发前景。
        val total = rw * rh
        val rgbs = IntArray(total)
        val lums = FloatArray(total)
        var idx = 0
        for (y in ry1 until ry2) {
            for (x in rx1 until rx2) {
                val p = image.argb(x, y)
                rgbs[idx] = p
                lums[idx] = luminance(p)
                idx++
            }
        }
        val sortedLums = lums.copyOf().apply { sort() }
        val brightCutoff = sortedLums[(total * 0.70).toInt().coerceIn(0, total - 1)]
        var bgR = 0.0
        var bgG = 0.0
        var bgB = 0.0
        var bgCount = 0
        for (i in 0 until total) {
            if (lums[i] >= brightCutoff) {
                val p = rgbs[i]
                bgR += (p ushr 16) and 0xFF
                bgG += (p ushr 8) and 0xFF
                bgB += p and 0xFF
                bgCount++
            }
        }
        if (bgCount == 0) return null
        bgR /= bgCount
        bgG /= bgCount
        bgB /= bgCount

        val fg = BooleanArray(total)
        val dists = DoubleArray(total)
        for (i in 0 until total) {
            val p = rgbs[i]
            val dr = ((p ushr 16) and 0xFF) - bgR
            val dg = ((p ushr 8) and 0xFF) - bgG
            val db = (p and 0xFF) - bgB
            val d = sqrt(dr * dr + dg * dg + db * db)
            dists[i] = d
            fg[i] = d >= FG_COLOR_DIST
        }

        // 8-邻域连通域提取紧凑的圆形单选/勾选图标。
        val visited = BooleanArray(total)
        val queue = IntArray(total)
        val maxDim = max(120, (2.2 * lineH).toInt())
        val hits = mutableListOf<MarkerHit>()
        var sawBlurred = false

        for (start in 0 until total) {
            if (!fg[start] || visited[start]) continue
            var head = 0
            var tail = 0
            queue[tail++] = start
            visited[start] = true
            var minX = rw
            var maxX = 0
            var minY = rh
            var maxY = 0
            var fgCount = 0
            var distSum = 0.0

            while (head < tail) {
                val cur = queue[head++]
                val lx = cur % rw
                val ly = cur / rw
                if (lx < minX) minX = lx
                if (lx > maxX) maxX = lx
                if (ly < minY) minY = ly
                if (ly > maxY) maxY = ly
                fgCount++
                distSum += dists[cur]

                for (dy in -1..1) {
                    val ny = ly + dy
                    if (ny !in 0 until rh) continue
                    for (dx in -1..1) {
                        if (dx == 0 && dy == 0) continue
                        val nx = lx + dx
                        if (nx !in 0 until rw) continue
                        val nIdx = ny * rw + nx
                        if (fg[nIdx] && !visited[nIdx]) {
                            visited[nIdx] = true
                            queue[tail++] = nIdx
                        }
                    }
                }
            }

            if (fgCount < 24) continue
            val cw = maxX - minX + 1
            val ch = maxY - minY + 1
            if (cw < MIN_MARKER_DIM || ch < MIN_MARKER_DIM) continue
            if (cw > maxDim || ch > maxDim) continue
            val aspect = cw.toDouble() / ch.toDouble()
            if (aspect < 0.72 || aspect > 1.38) continue
            val touchedEdges = (if (minX == 0) 1 else 0) + (if (maxX == rw - 1) 1 else 0) +
                (if (minY == 0) 1 else 0) + (if (maxY == rh - 1) 1 else 0)
            if (touchedEdges >= 3) continue

            val cx = (minX + maxX) / 2.0
            val cy = (minY + maxY) / 2.0
            val rad = min(cw, ch) / 2.0
            var centerFg = 0
            var centerTot = 0
            var midFg = 0
            var midTot = 0
            var ringFg = 0
            var ringTot = 0
            var innerFg = 0
            var innerTot = 0
            val quadFg = IntArray(4)
            val quadTot = IntArray(4)

            for (ly in minY..maxY) {
                for (lx in minX..maxX) {
                    val dx = lx - cx
                    val dy = ly - cy
                    val r = sqrt(dx * dx + dy * dy) / rad
                    val isFg = fg[ly * rw + lx]
                    if (r <= 0.42) {
                        centerTot++
                        if (isFg) centerFg++
                    } else if (r in 0.52..0.72) {
                        midTot++
                        if (isFg) midFg++
                    } else if (r in 0.76..1.08) {
                        ringTot++
                        if (isFg) ringFg++
                        val q = (if (dx >= 0) 1 else 0) + (if (dy >= 0) 2 else 0)
                        quadTot[q]++
                        if (isFg) quadFg[q]++
                    }
                    if (r <= 0.85) {
                        innerTot++
                        if (isFg) innerFg++
                    }
                }
            }

            if (ringTot == 0 || centerTot == 0) continue
            val ringRatio = ringFg.toDouble() / ringTot
            val minQuad = (0..3).minOf { q -> if (quadTot[q] == 0) 0.0 else quadFg[q].toDouble() / quadTot[q] }
            if (ringRatio < 0.52 || minQuad < 0.35) continue

            val centerRatio = centerFg.toDouble() / centerTot
            val midRatio = if (midTot == 0) 0.0 else midFg.toDouble() / midTot
            val innerRatio = if (innerTot == 0) 0.0 else innerFg.toDouble() / innerTot
            val meanDist = distSum / fgCount
            val maxGrad = maxLocalGradient(lums, rw, rh, minX, minY, maxX, maxY)
            if (meanDist < MIN_MARKER_CONTRAST || maxGrad < MIN_EDGE_GRADIENT) {
                sawBlurred = true
                continue
            }

            val state = when {
                centerRatio >= 0.55 && midRatio <= 0.38 -> MarkerState.SELECTED_RADIO
                centerRatio <= 0.15 && midRatio <= 0.25 -> MarkerState.UNSELECTED_HOLLOW
                ringRatio >= 0.60 && minQuad >= 0.45 && innerRatio >= 0.55 -> MarkerState.SELECTED_BADGE
                else -> continue
            }

            val boxPct = listOf(
                percent((rx1 + minX) * 100.0 / image.width),
                percent((ry1 + minY) * 100.0 / image.height),
                percent((rx1 + maxX + 1) * 100.0 / image.width),
                percent((ry1 + maxY + 1) * 100.0 / image.height),
            )
            // 优先选更靠近文字左缘、外环更完整的单选图标。
            val distToText = (rw - maxX).toDouble() / rw
            val score = ringRatio * 2.0 - distToText * 0.5
            hits += MarkerHit(
                state = state,
                boxPct = boxPct,
                score = score,
                minX = minX,
                minY = minY,
                maxX = maxX,
                maxY = maxY,
            )
        }

        // 同心圆单选按钮的内圆点是外环内部的独立连通域：剔除严格嵌套在另一圆形外环内的子连通域，
        // 避免内圆点被误判为 CHECK_BADGE 并覆盖外环的 RADIO_DOT。
        val topLevel = hits.filterNot { inner ->
            hits.any { outer ->
                outer !== inner &&
                    outer.minX <= inner.minX && outer.minY <= inner.minY &&
                    outer.maxX >= inner.maxX && outer.maxY >= inner.maxY &&
                    (outer.maxX - outer.minX) > (inner.maxX - inner.minX)
            }
        }
        val best = topLevel.maxByOrNull { it.score }
        if (best != null) return best
        return if (sawBlurred) MarkerHit(MarkerState.BLURRED, listOf(0.0, 0.0, 0.0, 0.0), 0.0) else null
    }

    private fun maxLocalGradient(
        lums: FloatArray,
        rw: Int,
        rh: Int,
        minX: Int,
        minY: Int,
        maxX: Int,
        maxY: Int,
    ): Double {
        val x0 = max(1, minX - 1)
        val x1 = min(rw - 1, maxX + 1)
        val y0 = max(1, minY - 1)
        val y1 = min(rh - 1, maxY + 1)
        var maxG = 0.0
        for (y in y0..y1) {
            for (x in x0..x1) {
                val cur = lums[y * rw + x]
                val gx = abs(cur - lums[y * rw + (x - 1)]).toDouble()
                val gy = abs(cur - lums[(y - 1) * rw + x]).toDouble()
                if (gx > maxG) maxG = gx
                if (gy > maxG) maxG = gy
            }
        }
        return maxG
    }

    private fun luminance(argb: Int): Float {
        val r = (argb ushr 16) and 0xFF
        val g = (argb ushr 8) and 0xFF
        val b = argb and 0xFF
        return 0.299f * r + 0.587f * g + 0.114f * b
    }
}
