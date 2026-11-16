package com.emptor.engine.analyze

import com.emptor.engine.store.Material
import com.emptor.engine.view.ViewBuilder
import java.io.File

/**
 * ③ 在链路里的位置：**一份材料 → View → 点 → 落盘**。
 *
 * 与 [Analyzer] 的分工：`Analyzer` 只管「View 进、PointsDoc 出」，不碰磁盘；
 * 这里把 ② 建好的 View 接上，再把点写到材料旁边，供 ④ 校验与 ⑤ 比对复用。
 *
 * 落盘位置与材料同目录：`materials/<session_id>/<material_id>.points.json`，
 * 与 `<material_id>.bundle.json` 并排；文件名带 material_id，跨会话不会撞。
 */
class AnalysisService(
    private val materialsDir: File,
    private val viewBuilder: ViewBuilder,
    private val analyzer: Analyzer,
) {

    suspend fun analyze(material: Material): PointsDoc {
        val view = viewBuilder.build(material)
        val doc = analyzer.extract(view)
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