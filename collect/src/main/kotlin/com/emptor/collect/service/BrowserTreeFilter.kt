package com.emptor.collect.service

import com.emptor.collect.capture.CaptureNode

/**
 * L1 采集源头噪声剪枝（四层防脏文本管道第一道闸）：
 * 1. 对 Chrome / 手机浏览器页只保留核心 WebView（多 WebView 时保守全留）；
 * 2. 剪枝已知浏览器搜索栏、固定导航按钮与纯追踪 URL 叶子节点（如「百度一下」「搜索精选」「用户头像」「tc?ref=」），
 *    绝不误删非叶子容器及包含价格、规格或商家承诺的商品正文节点。
 */
internal fun filterBrowserTree(sourceApp: String, root: CaptureNode): CaptureNode {
    val web = if (sourceApp == "com.android.chrome" || sourceApp.contains("browser", ignoreCase = true)) {
        val webViews = mutableListOf<CaptureNode>()
        fun find(node: CaptureNode) {
            if (node.cls == "android.webkit.WebView" && node.children.isNotEmpty()) webViews.add(node)
            node.children.forEach(::find)
        }
        find(root)
        if (webViews.size == 1) webViews.single() else root
    } else {
        root
    }
    val jdPage = web.text.contains("京东") && web.text.contains("价格")
    fun clean(node: CaptureNode): CaptureNode {
        val seen = mutableSetOf<Triple<String, String, com.emptor.collect.capture.CaptureBox>>()
        val children = node.children.filterNot { child ->
            (jdPage && child.vid in setOf("m_common_tip", "m_common_header")) ||
                (child.children.isEmpty() && isNoiseLeaf(child))
        }.map(::clean).filter { child ->
            // A non-leaf can contain distinct material even when its label is duplicated.
            child.children.isNotEmpty() || (child.text.isEmpty() && child.desc.isEmpty()) ||
                seen.add(Triple(child.text, child.desc, child.box))
        }
        val cleanedText = stripEmbeddedDataUri(node.text)
        val cleanedDesc = stripEmbeddedDataUri(node.desc)
        return node.copy(text = cleanedText, desc = cleanedDesc, children = children)
    }
    return clean(web)
}

private val NOISE_LEAF_EXACT = setOf(
    "百度一下", "百度一下,你就知道", "百度一下，你就知道", "搜索精选", "用户头像",
    "跳过广告", "打开app", "打开 app", "立即下载", "下载app", "登录/注册",
    "no internet connection", "网页无法打开", "网络未连接", "换一换",
)

private val NOISE_TRACKING_URL = Regex("""(?i)^(?:https?://\S+|tc\?ref=\S+|spm=\S+)$""")
private val NOISE_BASE64_SVG = Regex("""(?i)(?:data:image/[^;\s]+;base64,|svg\+xml;base64,)[A-Za-z0-9+/=]{16,}""")

private fun stripEmbeddedDataUri(raw: String): String =
    if (NOISE_BASE64_SVG.containsMatchIn(raw)) NOISE_BASE64_SVG.replace(raw, "").trim() else raw

private fun isNoiseLeaf(node: CaptureNode): Boolean {
    val combined = listOf(node.text, node.desc).map { it.trim() }.filter { it.isNotEmpty() }
    if (combined.isEmpty()) return false
    return combined.all { s ->
        val low = s.lowercase()
        low in NOISE_LEAF_EXACT || NOISE_TRACKING_URL.matches(s) ||
            (NOISE_BASE64_SVG.containsMatchIn(s) && stripEmbeddedDataUri(s).length < 2)
    }
}
