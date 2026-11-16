package com.emptor.engine.view

/**
 * 把 OCR 结果压成 View 的 items。
 *
 * 与 A11Y_TREE 的差别：OCR 拿不到 `viewIdResourceName`，也拿不到层级，所以 `vid` 恒为空串、
 * `depth` 恒为 0。**不要**为了让 fixture 好看去编一个 vid——④ 的引用靠的是 `text`，
 * 编出来的字段只会在 A 侧显示成错误的“结构”。
 */
object ImageViewBuilder {

    fun build(materialId: String, pageKind: String?, ocr: OcrResult): ViewDoc {
        val items = ocr.lines
            .map { OcrLine(it.text.trim(), it.box) }
            .filter { it.text.isNotEmpty() }
            .map { line ->
                ViewItem(
                    text = line.text,
                    box = line.box,
                    align = AlignRule.of(line.box),
                    depth = 0,
                    vid = "",
                )
            }
        return ViewDoc(
            materialId = materialId,
            kind = Kind.IMAGE,
            width = if (ocr.width > 0) ocr.width else 0,
            height = if (ocr.height > 0) ocr.height else 0,
            extractorVersion = ExtractorVersion.OCR,
            pageKind = pageKind,
            items = items,
        )
    }
}