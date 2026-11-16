package com.emptor.engine.view

/**
 * `TEXT` 材料的 View：一行一条 item。
 *
 * 一条 item 的字段是固定的：`box = null`（契约强制，见 view.schema.json 的 allOf）、
 * `align = LEFT`、`depth = 0`、`vid = ""`。不做分段、不改写——④ 要拿 `text` 做严格子串校验，
 * 任何“顺手整理”都会让引文对不上原文。
 *
 * 空行直接丢掉：模型引用一段空白没有意义，反而会让 ④ 的丢弃计数虚高。
 */
object TextViewBuilder {

    fun build(materialId: String, pageKind: String?, text: String): ViewDoc {
        val items = text.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { line ->
                ViewItem(text = line, box = null, align = Align.LEFT, depth = 0, vid = "")
            }
            .toList()
        return ViewDoc(
            materialId = materialId,
            kind = Kind.TEXT,
            width = 0,
            height = 0,
            extractorVersion = ExtractorVersion.TEXT,
            pageKind = pageKind,
            items = items,
        )
    }
}