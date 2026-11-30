package com.emptor.collect.service

import com.emptor.collect.capture.CaptureBox
import com.emptor.collect.capture.CaptureNode
import org.junit.Assert.assertEquals
import org.junit.Test

class BrowserTreeFilterTest {
    private val box = CaptureBox(0.0, 0.0, 100.0, 100.0)
    private fun node(
        text: String = "", vid: String = "", cls: String = "android.view.View",
        children: List<CaptureNode> = emptyList(),
    ) = CaptureNode(cls, vid, text, "", box, false, children)

    @Test fun chromeKeepsProductAndRemovesKnownPageControlsAndDuplicateLeaves() {
        val product = node("59元免基础运费")
        val web = node("茅台【价格】-京东", cls = "android.webkit.WebView", children = listOf(
            node(vid = "m_common_tip", children = listOf(node("京东购物，又好又便宜"))),
            node(vid = "m_common_header", children = listOf(node("商品"))),
            product, product,
        ))
        val root = node(children = listOf(node("浏览器地址栏"), web))
        val result = filterBrowserTree("com.android.chrome", root)
        assertEquals(web.cls, result.cls)
        assertEquals(listOf(product), result.children)
    }

    @Test fun otherAppsAndAmbiguousBrowserWindowsKeepTheirFullTree() {
        val web = node(cls = "android.webkit.WebView", children = listOf(node("价格")))
        val root = node(children = listOf(node("地址"), web))
        assertEquals(root, filterBrowserTree("other.app", root))
        assertEquals(node(children = listOf(web, web)), filterBrowserTree("com.android.chrome", node(children = listOf(web, web))))
        assertEquals(node("原文"), filterBrowserTree("com.android.chrome", node("原文")))
    }

    @Test fun otherSitesKeepSimilarlyNamedNodes() {
        val control = node(vid = "m_common_tip", children = listOf(node("重要条款")))
        val web = node("其他商店价格", cls = "android.webkit.WebView", children = listOf(control))
        assertEquals(web, filterBrowserTree("com.android.chrome", web))
    }
}
