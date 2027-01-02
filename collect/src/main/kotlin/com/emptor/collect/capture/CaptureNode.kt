package com.emptor.collect.capture

import com.emptor.collect.service.ReadRound
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

data class CaptureNode(
    val cls: String,
    val vid: String,
    val text: String,
    val desc: String,
    val box: CaptureBox,
    val click: Boolean,
    val children: List<CaptureNode> = emptyList(),
    // Equality and local de-duplication only. Never synthesize selected text in JSON.
    internal val selectionState: Int = 0,
)

data class CaptureTree(val root: CaptureNode, val truncated: Boolean = false) {
    /** In-memory handoff from the sampler to the writer. The bundle schema is unchanged. */
    internal var round: ReadRound? = null
    internal var mayPublish: (() -> Boolean)? = null
    @Volatile internal var readScreenshot: ReadScreenshot? = null

    /** 只读快照预览字节（供 UI 展示缩略图与区分“截图+文本”与“纯文本”，不改变落盘协议）。 */
    val previewScreenshotPng: ByteArray?
        get() = readScreenshot?.png
}

internal enum class ReadScreenshotStatus(val category: String, val retryable: Boolean = false) {
    READY("available"),
    API_UNAVAILABLE("missing"),
    WINDOW_UNAVAILABLE("missing", retryable = true),
    CONTENT_CHANGED("missing", retryable = true),
    PROTECTED_WINDOW("missing"),
    BLANK_REGION("missing"),
    TIMEOUT("failed", retryable = true),
    RATE_LIMITED("failed", retryable = true),
    SYSTEM_REJECTED("failed"),
    ENCODE_FAILED("failed", retryable = true),
    TOO_LARGE("failed"),
    BUNDLE_WRITE_FAILED("failed"),
}

internal data class ReadScreenshot(val status: ReadScreenshotStatus, val png: ByteArray? = null)

internal const val MAX_TREE_NODES = 5000
internal const val MAX_TREE_DEPTH = 60

/** Coordinates use the same image space as the optional screenshot. */
data class CaptureBox(val left: Double, val top: Double, val right: Double, val bottom: Double) {
    init {
        require(left in 0.0..100.0 && right in left..100.0)
        require(top in 0.0..100.0 && bottom in top..100.0)
    }

    companion object {
        fun fromPixels(left: Int, top: Int, right: Int, bottom: Int, width: Int, height: Int): CaptureBox {
            require(width > 0 && height > 0)
            fun percent(pixel: Int, size: Int): Double =
                (pixel.coerceIn(0, size) * 10000.0 / size).roundToInt() / 100.0
            return CaptureBox(percent(left, width), percent(top, height), percent(right, width), percent(bottom, height))
        }
    }
}

internal class CaptureTreeJson {
    private var nodeCount = 0
    private var truncated = false

    fun serialize(root: CaptureNode): JSONObject {
        val node = serializeNode(root, 0)
        return JSONObject().put("root", node).put("truncated", truncated)
    }

    private fun serializeNode(node: CaptureNode, depth: Int): JSONObject {
        nodeCount++
        val children = JSONArray()
        for (child in node.children) {
            if (nodeCount >= MAX_TREE_NODES || depth >= MAX_TREE_DEPTH) {
                truncated = true
                break
            }
            children.put(serializeNode(child, depth + 1))
        }
        val box = node.box
        val coordinates = listOf(box.left, box.top, box.right, box.bottom).map { (it * 100).roundToInt() / 100.0 }
        return JSONObject()
            .put("cls", node.cls)
            .put("vid", node.vid)
            .put("text", node.text)
            .put("desc", node.desc)
            .put("box", JSONArray(coordinates))
            .put("click", node.click)
            .put("children", children)
    }
}
