package com.emptor.engine.analyze

import com.emptor.engine.privacy.OutboundMasker
import com.emptor.engine.store.Material
import com.emptor.engine.view.ViewBuilder
import java.io.File

/**
 * ③ 在链路里的位置：**一份材料 → View → 点 → 落盘**。
 *
 * 与 [Analyzer] 的分工：`Analyzer` 只管「View 进、PointsDoc 出」，不碰磁盘；
 * 这里把 ② 建好的 View 接上，再把点写到材料旁边，供 ④ 校验与 ⑤ 比对复用。
 *
 * 出站：接了 [masker] 就先遮再发（模型只看得到遮过的字，`quote` 也就是遮过的），
 * 并把 L3 检查挂到 [Analyzer.outboundCheck] 上——遮盖与拦截是两道闸，不互相替代。
 *
 * 落盘位置与材料同目录：`materials/<session_id>/<material_id>.points.json`，
 * 与 `<material_id>.bundle.json` 并排；文件名带 material_id，跨会话不会撞。
 */
class AnalysisService(
    private val materialsDir: File,
    private val viewBuilder: ViewBuilder,
    private val analyzer: Analyzer,
    private val masker: OutboundMasker? = null,
    /**
     * 图片材料是否随请求带原图（多模态）。
     * 关掉后行为与 2026-12-06 之前完全一致：只发 OCR 文本。
     */
    private val visionEnabled: Boolean = true,
) {

    init {
        if (masker != null) analyzer.outboundCheck = masker::assertClean
    }

    /**
     * 出一份材料的点。
     *
     * **已经出过就直接复用**（P37）：`material_id` 是内容的 sha256，同一份材料重跑不该再扣一次模型钱，
     * 更不该用新结果覆盖旧点——旧点可能已经被 ④⑤ 引用过。要重算就显式 `force = true`（调试入口）。
     */
    suspend fun analyze(material: Material, force: Boolean = false): PointsDoc {
        if (!force) loadPoints(material)?.let { return it }
        val built = viewBuilder.build(material)
        // 出站前先遮：模型能看到的一切都来自这份 View
        val view = masker?.prepare(built, material) ?: built
        // 图片另带原图：OCR 会把「7天无理由」切成孤立的 7，模型只看文字会抽成金额。
        // 遮盖开启时图片遮不干净，只能退纯文本；masker 为 null / 关闭（测试期）时照发。
        val allowRawImages = masker?.isEnabled != true
        val image = if (visionEnabled) {
            ImagePrep.sourceOf(materialsDir, material, allowRawImages)?.let { ImagePrep.encode(it) }
        } else {
            null
        }
        val doc = analyzer.extract(view, image)
        val file = pointsFile(material)
        file.parentFile?.mkdirs()
        file.writeText(doc.toJsonString(), Charsets.UTF_8)
        return doc
    }

    /** 没分析过返回 null（而不是空文档）：空文档会让 ⑤ 以为「这份材料没有任何点」。 */
    fun loadPoints(material: Material): PointsDoc? {
        val file = pointsFile(material)
        if (!file.isFile) return null
        return PointsDoc.parse(file.readText(Charsets.UTF_8))
    }

    private fun pointsFile(material: Material): File {
        val raw = File(materialsDir, material.rawPath)
        val dir = raw.parentFile ?: materialsDir
        return File(dir, "${material.materialId}.points.json")
    }
}