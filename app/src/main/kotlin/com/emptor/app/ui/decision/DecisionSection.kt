package com.emptor.app.ui.decision

import com.emptor.app.ui.components.FeatureNavItem

/** Decision-only submenu. No material or session navigation state is shared. */
enum class DecisionSection(val label: String, val glyph: String, val hint: String) {
    OVERVIEW("总览", "◈", "查看目前还有几件待确认"),
    CHECKLIST("清单", "☷", "逐条查看需要核对的问题"),
    EVIDENCE("依据", "▧", "从确认点进入原文或截图"),
    FEEDBACK("处理", "✓", "打开确认点并记录处理方式");

    fun navItem() = FeatureNavItem(name, label, glyph, hint)
}
