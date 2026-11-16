package com.emptor.collect.service

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo

/** Inspect only the top of an already identified mini-program window to match an opted-in name. */
internal class MiniProgramHeader(
    private val screen: Rect,
    private val names: Set<String>,
    private val stillActive: () -> Boolean,
) {
    private var remaining = 200
    private val bottom = screen.top + screen.height() / 5

    @Suppress("DEPRECATION")
    fun match(node: AccessibilityNodeInfo): String? {
        if (!stillActive() || node.packageName?.toString() != WECHAT ||
            !node.isVisibleToUser || node.isEditable || node.isPassword
        ) return null
        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        if (bounds.top >= bottom || bounds.bottom <= screen.top) return null
        if (bounds.height() <= screen.height() / 5) {
            for (label in listOf(node.text, node.contentDescription)) {
                val name = label?.toString()?.trim()
                if (name != null && name in names) return name
            }
        }
        for (index in 0 until node.childCount) {
            if (remaining == 0 || !stillActive()) break
            remaining--
            val child = node.getChild(index) ?: continue
            try {
                match(child)?.let { return it }
            } finally {
                child.recycle()
            }
        }
        return null
    }
}
