package com.emptor.app.ui.materials

import com.emptor.app.ui.components.FeatureNavItem

/**
 * Materials-only submenu. Every selection renders a separate functional pane.
 *
 * 只剩两格（用户 2026-12-17 反馈）：「文字」与「添加」重合、「进度」多余，
 * 三种输入方式（图片 / 文字 / 无障碍树）都收进「添加」，处理进度也回到「添加」页底部，
 * 不再单开一页。
 */
enum class MaterialsSection(val label: String, val glyph: String, val hint: String) {
    ADD("添加", "＋", "图片、文字或读取页面"),
    LIST("清单", "☷", "查看本次交易已提交的材料");

    fun navItem() = FeatureNavItem(name, label, glyph, hint)
}
