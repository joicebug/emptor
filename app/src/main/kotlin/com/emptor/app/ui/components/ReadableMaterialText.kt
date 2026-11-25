package com.emptor.app.ui.components

/** D returns A11Y_TREE as JSON. Keep original node strings and order, without inventing text. */
internal fun readableMaterialText(raw: String): String {
    if (!raw.trimStart().startsWith("{")) return raw
    return runCatching {
        val root = org.json.JSONObject(raw).optJSONObject("root") ?: return raw
        if (!root.has("cls") || !root.has("children")) return raw
        buildList<String> {
            fun visit(node: org.json.JSONObject) {
                listOf(node.optString("text"), node.optString("desc")).filter { it.isNotBlank() }
                    .distinct().forEach { add(it) }
                val children = node.optJSONArray("children") ?: return
                for (i in 0 until children.length()) children.optJSONObject(i)?.let(::visit)
            }
            visit(root)
        }.joinToString("\n").ifBlank { raw }
    }.getOrDefault(raw)
}
