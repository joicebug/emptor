package com.emptor.engine.view

import java.util.Locale

/**
 * 读屏树里「控件选档」的选中态只写在节点的 contentDescription/stateDescription。
 *
 * 实测两种形式：纵向卡片的描述是「基础班 199 元\n支持回放，已选」/「not selected」，
 * 横向原生 RadioButton 的描述是「selected」/「not selected」。它和普通文本字段一样属于
 * 材料原文；[A11yViewBuilder] 用它把选中态补回 View，[com.emptor.engine.store.MaterialStore]
 * 则用它给归组事实提供 `已选：<档位>`。
 */
internal object A11yControlState {

    private val NOT_SELECTED = Regex(
        "(?:^|[\\s，,])(?:not\\s+selected|unselected|not\\s+checked)(?=$|[\\s，,])|未选中|未选择|^未选$",
    )
    private val SELECTED = Regex(
        "(?:^|[\\s，,])(?:selected|checked)(?=$|[\\s，,])|已选中|已选择|已选(?:$|[\\s，,])",
    )
    private val PRICE_TAIL = Regex(
        // 前面必须有空白才当作另列的报价尾部：`基础班 199 元` → 基础班；
        // `充值100元` 里的面额是档位本身，不能裁掉（否则 100/200 都变成「充值」）。
        "\\s+[¥￥]?\\s*\\d+(?:\\.\\d+)?\\s*(?:元|块|圆|人民币|CNY|RMB).*$",
        RegexOption.IGNORE_CASE,
    )

    /** true=明确选中，false=明确未选中，null=这段描述不是控件选中态。 */
    fun stateOf(description: String): Boolean? {
        val d = description.trim().lowercase(Locale.ROOT)
        if (d.isEmpty()) return null
        if (NOT_SELECTED.containsMatchIn(d)) return false
        if (SELECTED.containsMatchIn(d)) return true
        return null
    }

    /** 选项控件里被选中的那个档位标签；没有明确选中的选项控件时返回 null。 */
    fun selectedLabel(tree: A11yTree): String? {
        var found: String? = null
        fun visit(node: A11yNode) {
            if (found != null) return
            if (stateOf(node.desc) == true && isOptionControl(node)) {
                optionLabel(node)?.let { found = it; return }
            }
            node.children.forEach(::visit)
        }
        visit(tree.root)
        return found
    }

    private fun isOptionControl(node: A11yNode): Boolean {
        val cls = node.cls.lowercase(Locale.ROOT)
        // 只有互斥的单选控件才代表「选档」。CheckBox（服务协议、附加项）、Switch /
        // ToggleButton（开关）的 checked 并不是购买档位，不能把「同意服务协议」认成已选班型。
        return cls.contains("radiobutton")
    }

    /** `基础班 199 元\n支持回放` → `基础班`；拿不到档位标签时退回首个选择项文本。 */
    private fun optionLabel(node: A11yNode): String? {
        val source = node.text.trim().ifEmpty { withoutState(node.desc) }
        if (source.isEmpty()) return null
        val first = source.lineSequence().firstOrNull()?.trim().orEmpty()
        if (first.isEmpty()) return null
        val label = first.replace(PRICE_TAIL, "").trim()
        return (label.ifEmpty { first }).take(80)
    }

    private fun withoutState(description: String): String =
        description.replace(
            Regex("\\s*[，,]?\\s*(?:已选(?:中|择)?|selected|checked)\\s*$", RegexOption.IGNORE_CASE),
            "",
        ).trim()
}
