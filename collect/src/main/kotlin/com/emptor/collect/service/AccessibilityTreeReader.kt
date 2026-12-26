package com.emptor.collect.service

import android.graphics.Rect
import android.os.Build
import android.view.accessibility.AccessibilityNodeInfo
import com.emptor.collect.capture.CaptureBox
import com.emptor.collect.capture.CaptureNode
import com.emptor.collect.capture.CaptureTree
import com.emptor.collect.capture.MAX_TREE_DEPTH
import com.emptor.collect.capture.MAX_TREE_NODES

/** Reads only the visible nodes from the app selected by the host. The caller owns the root. */
class AccessibilityTreeReader(
    private val sourceApp: String,
    private val screen: Rect,
    private val skipPasswordWindows: Boolean = false,
    private val windowCoordinates: Boolean = false,
) {
    // Charge the root and each child lookup, including inaccessible children.
    private var remainingLookups = MAX_TREE_NODES - 1
    private var remainingChars = 96_000
    private var truncated = false
    internal var containsPassword = false
        private set

    internal var sensitive = false
        private set

    fun read(root: AccessibilityNodeInfo, isActive: () -> Boolean = { true }): CaptureTree? {
        if (screen.isEmpty) return null
        val node = visit(root, 0, isActive) ?: return null
        if (skipPasswordWindows && containsPassword) return null
        return CaptureTree(filterBrowserTree(sourceApp, node), truncated)
    }

    @Suppress("DEPRECATION")
    private fun visit(node: AccessibilityNodeInfo, depth: Int, isActive: () -> Boolean): CaptureNode? {
        if (!isActive() || node.packageName?.toString() != sourceApp || !node.isVisibleToUser) return null
        if (node.isPassword) {
            containsPassword = true
            return null
        }
        if (privateText(node.contentDescription) || (!node.isEditable && privateText(node.text)) ||
            privateText(node.hintText) || privateClass(node.viewIdResourceName.orEmpty().substringAfterLast('/'))
        ) {
            sensitive = true
            return null
        }
        if (node.isEditable) return null

        val bounds = Rect()
        if (windowCoordinates && Build.VERSION.SDK_INT >= 34) {
            node.getBoundsInWindow(bounds)
            if (!bounds.isEmpty) bounds.offset(screen.left, screen.top)
        }
        // Older custom accessibility providers may not supply a window-local rectangle.
        if (bounds.isEmpty) node.getBoundsInScreen(bounds)
        if (bounds.isEmpty || !bounds.intersect(screen)) return null

        val cls = retain(node.className)
        val vid = retain(node.viewIdResourceName)
        val text = retain(node.text)
        // A custom selector may publish its current option only as a state description.
        // Keep the original wording. Never turn isChecked/isSelected into a claim.
        val desc = retain(node.contentDescription?.takeUnless { it.isBlank() }
            ?: if (Build.VERSION.SDK_INT >= 30) node.stateDescription else null)
        val children = mutableListOf<CaptureNode>()
        for (index in 0 until node.childCount) {
            if (sensitive || !isActive() || (skipPasswordWindows && containsPassword)) return null
            if (depth >= MAX_TREE_DEPTH || remainingLookups == 0 || remainingChars == 0) {
                truncated = true
                break
            }
            remainingLookups--
            val child = node.getChild(index) ?: continue
            try {
                visit(child, depth + 1, isActive)?.let(children::add)
            } finally {
                child.recycle()
            }
        }

        val box = CaptureBox.fromPixels(
            bounds.left - screen.left, bounds.top - screen.top,
            bounds.right - screen.left, bounds.bottom - screen.top,
            screen.width(), screen.height(),
        )
        val state = (if (node.isSelected) 1 else 0) + (if (node.isChecked) 2 else 0)
        return CaptureNode(cls, vid, text, desc, box, node.isClickable, children, state)
    }

    private fun retain(value: CharSequence?): String {
        if (value == null) return ""
        if (value.length > remainingChars) {
            truncated = true
            return ""
        }
        remainingChars -= value.length
        return value.toString()
    }
}
