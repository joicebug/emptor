package com.emptor.engine.view

import com.emptor.engine.store.EngineFailure
import com.emptor.engine.store.ErrorCode
import org.json.JSONArray
import org.json.JSONObject

/**
 * C 采集的读屏树（`source_kind = A11Y_TREE` 材料的 `raw_path` 指向的那个 `.json`）。
 *
 * 线格式由 C 定，D 只读不写，键名以 `collect/src/main/kotlin/com/emptor/collect/capture/CaptureNode.kt`
 * 的 `CaptureTreeJson` 为准：
 * ```
 * {"root": {"cls": "", "vid": "", "text": "", "desc": "", "box": [l,t,r,b], "click": false, "children": []},
 *  "truncated": false}
 * ```
 * `box` 已经是百分比（两位小数），上限 5000 节点 / 60 层，超限时 C 侧把 `truncated` 写 true。
 */
data class A11yNode(
    val cls: String,
    val vid: String,
    val text: String,
    val desc: String,
    val box: List<Double>?,
    val click: Boolean,
    val children: List<A11yNode>,
)

data class A11yTree(val root: A11yNode, val truncated: Boolean)

object A11yTreeParser {

    fun parse(json: String): A11yTree {
        val root = try {
            JSONObject(json)
        } catch (e: Exception) {
            throw EngineFailure(ErrorCode.SCHEMA_INVALID, "读屏树不是合法 JSON：${e.message}")
        }
        val node = root.optJSONObject("root")
            ?: throw EngineFailure(ErrorCode.SCHEMA_INVALID, "读屏树缺 root")
        return A11yTree(node.toNode(), root.optBoolean("truncated", false))
    }

    private fun JSONObject.toNode(): A11yNode = A11yNode(
        cls = optString("cls"),
        vid = optString("vid"),
        text = optString("text"),
        desc = optString("desc"),
        box = boxOf(optJSONArray("box")),
        click = optBoolean("click", false),
        children = childrenOf(optJSONArray("children")),
    )

    private fun childrenOf(array: JSONArray?): List<A11yNode> {
        if (array == null) return emptyList()
        return buildList(array.length()) {
            for (index in 0 until array.length()) {
                array.optJSONObject(index)?.let { add(it.toNode()) }
            }
        }
    }

    /** 只接受 4 个数、0–100；越界或残缺一律当没有位置，不许瞎猜。 */
    private fun boxOf(array: JSONArray?): List<Double>? {
        if (array == null || array.length() != 4) return null
        val values = buildList(4) {
            for (index in 0 until 4) add(array.optDouble(index, Double.NaN))
        }
        if (values.any { it.isNaN() || it < 0.0 || it > 100.0 }) return null
        val left = values[0]
        val top = values[1]
        val right = values[2]
        val bottom = values[3]
        if (right < left || bottom < top) return null
        return values.map(::percent)
    }
}

/**
 * 把读屏树压成 View 的 items。
 *
 * 三条规则，都只看数据不看暗示：
 * 1. **先序遍历**，父节点在前——① 的 `title` 必须在 `content` 前面，模型读起来才像一页。
 * 2. 节点自己没字、只有 `contentDescription` 时用 desc 顶上（图标按钮只有描述）；两者都空就跳过
 *    该节点本身，但**继续**下走子节点，否则会把整棵卡片丢掉。
 * 3. 与父节点文本完全相同的子节点跳过：Android 的容器常把自己和唯一子元素写成同一句，
 *    重复的 item 会让 ④ 的 quote 对上两处、让 A 画出两个重叠的框。
 *
 * `depth` 是节点在树里的真实层级（root 为 0）。没有 box 的节点仍然保留，`box = null` 只允许
 * 出现在 TEXT 材料上，所以这里对 A11Y 一律给 box（解析不出就按 0,0,100,100 兜底）。
 */
object A11yViewBuilder {

    fun build(materialId: String, pageKind: String?, width: Int, height: Int, tree: A11yTree): ViewDoc {
        val items = mutableListOf<ViewItem>()
        walk(tree.root, depth = 0, parentText = null, items = items)
        return ViewDoc(
            materialId = materialId,
            kind = Kind.A11Y_TREE,
            width = width,
            height = height,
            extractorVersion = ExtractorVersion.A11Y,
            pageKind = pageKind,
            items = items,
        )
    }

    private fun walk(node: A11yNode, depth: Int, parentText: String?, items: MutableList<ViewItem>) {
        val text = node.text.ifBlank { node.desc }.trim()
        val emitted = text.isNotEmpty() && text != parentText
        if (emitted) {
            items += ViewItem(
                text = text,
                box = node.box ?: FULL_BOX,
                align = if (node.box == null) Align.LEFT else AlignRule.of(node.box),
                depth = depth,
                vid = node.vid,
            )
        }
        val nextParent = if (emitted) text else parentText
        for (child in node.children) walk(child, depth + 1, nextParent, items)
    }

    private val FULL_BOX = listOf(0.0, 0.0, 100.0, 100.0)
}