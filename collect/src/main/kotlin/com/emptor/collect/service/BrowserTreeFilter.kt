package com.emptor.collect.service

import com.emptor.collect.capture.CaptureNode

/** Only remove chrome and the identified JD page controls, leaving product text untouched. */
internal fun filterBrowserTree(sourceApp: String, root: CaptureNode): CaptureNode {
    if (sourceApp != "com.android.chrome") return root
    val webViews = mutableListOf<CaptureNode>()
    fun find(node: CaptureNode) {
        if (node.cls == "android.webkit.WebView" && node.children.isNotEmpty()) webViews.add(node)
        node.children.forEach(::find)
    }
    find(root)
    // Multiple web views may contain separate material, so retain the full tree in that case.
    if (webViews.size != 1) return root
    val web = webViews.single()
    val jdPage = web.text.contains("京东") && web.text.contains("价格")
    fun clean(node: CaptureNode): CaptureNode {
        val seen = mutableSetOf<Triple<String, String, com.emptor.collect.capture.CaptureBox>>()
        val children = node.children.filterNot { child ->
            jdPage && child.vid in setOf("m_common_tip", "m_common_header")
        }.map(::clean).filter { child ->
            // A non-leaf can contain distinct material even when its label is duplicated.
            child.children.isNotEmpty() || (child.text.isEmpty() && child.desc.isEmpty()) ||
                seen.add(Triple(child.text, child.desc, child.box))
        }
        return node.copy(children = children)
    }
    return clean(web)
}
