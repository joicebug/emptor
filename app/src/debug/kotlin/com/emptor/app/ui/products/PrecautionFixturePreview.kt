package com.emptor.app.ui.products

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.emptor.app.ui.DataState
import com.emptor.app.ui.UiStatus
import com.emptor.app.ui.theme.EmptorTheme
import com.emptor.engine.api.Anchor
import org.json.JSONArray
import org.json.JSONObject

// Debug-only rendering of the canonical used-camera fixture. Not an engine adapter.
internal fun parsePrecautionPreview(text: String): PrecautionReport {
    val root = JSONObject(text)
    fun JSONObject.string(key: String): String? = optString(key).takeIf { has(key) && !isNull(key) && it.isNotBlank() }
    fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }
    fun JSONObject.source() = ParameterSource(getString("kind"), string("tier"), string("url"),
        string("title"), string("quote"), string("fetched_at"))
    fun JSONObject.requirement() = ParameterRequirement(getString("metric"), getString("required_value"),
        string("actual_value"), getString("verdict"), string("note"))
    fun JSONObject.check(): ParameterCheck {
        val material = string("material_id")
        val quote = string("quote")
        val anchor = if (material != null && quote != null) Anchor(material,
            optJSONArray("box")?.let { box -> (0 until box.length()).map { box.getDouble(it) } }, quote) else null
        fun JSONObject.externalParam() = optJSONObject("external")?.let { ext ->
            ParameterExternal(
                ext.getString("value"),
                ext.getJSONObject("source").source(),
                ext.optString("match", "UNKNOWN"),
                ext.string("matched_title"),
                ext.string("note"),
            )
        }
        return ParameterCheck(
            dimensionId = string("dim_id"), name = string("name"), status = getString("status"),
            actualValue = string("actual_value"), issue = string("issue"), anchor = anchor,
            requirement = optJSONObject("requirement")?.requirement(),
            external = externalParam(),
            why = string("why"), source = optJSONObject("source")?.source(),
        )
    }
    return PrecautionReport(
        root.getString("session_id"),
        root.optJSONObject("use_case")?.let {
            val tags = it.getJSONArray("tags")
            PurchaseUseCase(it.getString("raw"), (0 until tags.length()).map(tags::getString))
        },
        root.getJSONArray("session_dimensions").objects().map {
            ParameterDimension(it.getString("dim_id"), it.getString("name"), it.getString("why"),
                it.string("ask"), it.getJSONObject("source").source())
        },
        root.getJSONArray("groups").objects().map {
            ProductParameterChecks(it.getString("group_key"), it.getJSONArray("checks").objects().map { c -> c.check() },
                it.optJSONArray("extra_checks")?.objects().orEmpty().map { c -> c.check() })
        },
    )
}

@Composable
private fun rememberPreviewReport(): PrecautionReport {
    val context = LocalContext.current
    return remember(context) {
        parsePrecautionPreview(context.assets.open("precaution_preview.json").bufferedReader().use { it.readText() })
    }
}

@Preview(name = "购前提示 · 会话", showBackground = true, heightDp = 1000, widthDp = 393)
@Composable
private fun SessionPrecautionPreview() {
    val report = rememberPreviewReport()
    EmptorTheme {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
            SessionPrecautionSection(report.sessionId,
                PrecautionState(PrecautionScope(report.sessionId, null), true, DataState(UiStatus.READY, report)),
                readOnly = false, processing = false, retry = {}, onSave = {})
        }
    }
}

@Preview(name = "购前提示 · 商品", showBackground = true, heightDp = 1100, widthDp = 393)
@Composable
private fun ProductPrecautionPreview() {
    val report = rememberPreviewReport()
    val group = report.groups.first()
    EmptorTheme {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
            ProductPrecautionSection(PrecautionState(PrecautionScope(report.sessionId, group.groupKey), true,
                DataState(UiStatus.READY, report)), group.groupKey, setOf("mt_0001", "mt_0002"),
                retry = {}, onAnchor = {})
        }
    }
}
