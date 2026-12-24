package com.emptor.engine.view

import org.json.JSONArray
import org.json.JSONObject

/**
 * 截图原图视觉选档证据（引擎内部伴随文件 `views/<session>/<id>.selection.json`）。
 *
 * 严禁把视觉推断出的「已选」写回 OCR 原文 `view.json` 的 `items[].text` 或冒充原文引句；
 * 本对象仅记录原图材料号、候选选项文字/坐标、检测到的单选或勾选标记坐标与判定结论，
 * 供归组层在无冲突时识别已选档位，也便于审计与追溯。
 */
data class VisualSelectionEvidence(
    val materialId: String,
    val status: String,
    val selectedLabel: String? = null,
    val optionText: String? = null,
    val optionBox: List<Double>? = null,
    val markerBox: List<Double>? = null,
    val markerKind: String? = null,
    val candidateCount: Int = 0,
    val selectedCount: Int = 0,
    val unselectedCount: Int = 0,
    val reason: String? = null,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("material_id", materialId)
        put("status", status)
        put("selected_label", selectedLabel ?: JSONObject.NULL)
        put("option_text", optionText ?: JSONObject.NULL)
        put("option_box", optionBox?.let { JSONArray(it) } ?: JSONObject.NULL)
        put("marker_box", markerBox?.let { JSONArray(it) } ?: JSONObject.NULL)
        put("marker_kind", markerKind ?: JSONObject.NULL)
        put("candidate_count", candidateCount)
        put("selected_count", selectedCount)
        put("unselected_count", unselectedCount)
        put("reason", reason ?: JSONObject.NULL)
    }

    fun toJsonString(): String = toJson().toString(2)

    companion object {
        fun fromJson(json: JSONObject): VisualSelectionEvidence? {
            val materialId = json.optString("material_id", "").trim()
            val status = json.optString("status", "").trim()
            if (materialId.isEmpty() || status.isEmpty()) return null
            return VisualSelectionEvidence(
                materialId = materialId,
                status = status,
                selectedLabel = json.optNullableString("selected_label"),
                optionText = json.optNullableString("option_text"),
                optionBox = json.optBox("option_box"),
                markerBox = json.optBox("marker_box"),
                markerKind = json.optNullableString("marker_kind"),
                candidateCount = json.optInt("candidate_count", 0),
                selectedCount = json.optInt("selected_count", 0),
                unselectedCount = json.optInt("unselected_count", 0),
                reason = json.optNullableString("reason"),
            )
        }

        private fun JSONObject.optNullableString(key: String): String? {
            if (!has(key) || isNull(key)) return null
            return optString(key, "").trim().takeIf { it.isNotEmpty() }
        }

        private fun JSONObject.optBox(key: String): List<Double>? {
            val arr = optJSONArray(key) ?: return null
            if (arr.length() != 4) return null
            return List(4) { i -> arr.optDouble(i) }.takeIf { box -> box.all { it.isFinite() } }
        }
    }
}

object VisualSelectionStatus {
    const val UNIQUE = "UNIQUE"
    const val NONE = "NONE"
    const val AMBIGUOUS = "AMBIGUOUS"
    const val LOW_RES = "LOW_RES"
    const val CONFLICT = "CONFLICT"
}

object VisualMarkerKind {
    const val RADIO_DOT = "RADIO_DOT"
    const val CHECK_BADGE = "CHECK_BADGE"
}
