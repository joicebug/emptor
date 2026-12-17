package com.emptor.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.emptor.app.ui.DataState
import com.emptor.app.ui.UiStatus
import com.emptor.engine.api.Anchor
import com.emptor.engine.api.UnverifiedLead

internal fun leadScopeLabel(scope: String): String? = when (scope) {
    "CROSS_GROUP" -> "跨商品，需人工复核"
    "UNGROUPED" -> "未归类材料"
    else -> null
}

@Composable
internal fun UnverifiedLeadsSection(
    sessionId: String?,
    state: DataState<List<UnverifiedLead>>,
    onAnchor: (Anchor) -> Unit,
    onRetry: () -> Unit,
) {
    if (sessionId == null) return
    if (state.status == UiStatus.ERROR) {
        CalmNote("未核实线索暂不可用", "请刷新后重试。")
        TextButton(onClick = onRetry) { Text("刷新线索") }
        return
    }
    if (state.status != UiStatus.READY) return
    val leads = state.value.orEmpty()
    if (leads.isEmpty()) return
    var expanded by rememberSaveable(sessionId) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        CalmSection("模型提到但未核实的线索", "${leads.size} 条")
        CalmMeta("以下不是已核实结论，不计入待确认事项。")
        TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "收起线索" else "展开线索") }
        if (expanded) leads.forEach { lead ->
            key(lead.leadId, lead.createdAt) {
                var detail by rememberSaveable { mutableStateOf(lead.scope != "CROSS_GROUP") }
                EditCard(Modifier.fillMaxWidth()) {
                    leadScopeLabel(lead.scope)?.let { CalmMeta(it) }
                    CalmMeta("模型转述（未逐字核对）")
                    Text(lead.statement, color = EditPalette.Ink)
                    if (lead.scope == "CROSS_GROUP") TextButton(onClick = { detail = !detail }) {
                        Text(if (detail) "收起详情" else "展开详情")
                    }
                    if (detail) {
                        lead.impact.takeIf { it.isNotBlank() }?.let { CalmMeta("模型提示：$it") }
                        lead.refs.forEach { ref ->
                            if (ref.quote.isNotBlank()) Text(ref.quote, color = EditPalette.Subtext)
                            if (ref.materialId.isNotBlank()) TextButton(onClick = {
                                onAnchor(Anchor(ref.materialId, null, ref.quote))
                            }) { Text("查看材料（未核实）") }
                            else if (ref.url.isNotBlank()) {
                                CalmMeta("网页来源（未核实）")
                                ExternalSourceLink(ref.url)
                            }
                        }
                    }
                }
            }
        }
    }
}
