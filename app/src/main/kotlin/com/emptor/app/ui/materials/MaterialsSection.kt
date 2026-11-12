package com.emptor.app.ui.materials

import com.emptor.app.ui.components.FeatureNavItem

/** Materials-only submenu. Every selection renders a separate functional pane. */
enum class MaterialsSection(val label: String, val glyph: String, val hint: String) {
    ADD("添加", "+", "选择图片或从剪贴板导入"),
    TEXT("文字", "✎", "手动编辑并提交交易文字"),
    LIST("清单", "☷", "查看本次交易已提交的材料"),
    TASKS("进度", "◷", "查看任务状态与恢复入口");

    fun navItem() = FeatureNavItem(name, label, glyph, hint)
}
