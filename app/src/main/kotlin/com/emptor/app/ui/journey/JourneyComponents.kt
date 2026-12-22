package com.emptor.app.ui.journey

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.emptor.app.ui.DataState
import com.emptor.app.ui.UiStatus
import com.emptor.app.ui.components.CalmMeta
import com.emptor.app.ui.components.CalmNote
import com.emptor.app.ui.components.EditPalette
import com.emptor.engine.api.Anchor
import com.emptor.engine.api.MaterialInfo

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChoiceChips(
    options: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
    enabled: Boolean = true,
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { (value, label) ->
            val active = value == selected
            Box(
                Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (active) EditPalette.Mint else EditPalette.Cream)
                    .clickable(enabled = enabled, role = Role.Button) { onSelect(value) }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Text(
                    label,
                    fontSize = 13.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    color = EditPalette.Ink,
                )
            }
        }
    }
}

@Composable
internal fun JourneyLoading(message: String) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        CalmMeta(message)
    }
}

@Composable
internal fun JourneyErrorCard(message: String, onRetry: () -> Unit, retryLabel: String = "重新读取") {
    CalmNote("暂时读不到记录", message) {
        TextButton(onClick = onRetry) { Text(retryLabel) }
    }
}

@Composable
internal fun AnchorLinks(
    anchors: List<Anchor>,
    onAnchor: (Anchor) -> Unit,
    label: String = "查看原文依据",
) {
    if (anchors.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        CalmMeta(label)
        anchors.forEachIndexed { index, anchor ->
            val quote = anchor.quote.trim().replace('\n', ' ')
            val preview = if (quote.length > 42) quote.take(42) + "…" else quote.ifBlank { "字位引用" }
            TextButton(onClick = { onAnchor(anchor) }) {
                Text(
                    "“$preview”",
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = EditPalette.Forest,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AnchorEditor(
    materials: DataState<List<MaterialInfo>>,
    anchors: List<Anchor>,
    onAnchorsChange: (List<Anchor>) -> Unit,
    enabled: Boolean = true,
    title: String = "原文依据（选填）",
) {
    val list = materials.value.orEmpty().filter { it.state != "DELETED" }
    var selectedMaterialId by rememberSaveable { mutableStateOf<String?>(null) }
    var quote by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(materials.value) {
        if (selectedMaterialId != null && list.none { it.materialId == selectedMaterialId }) {
            selectedMaterialId = null
        }
        if (selectedMaterialId == null && list.isNotEmpty()) selectedMaterialId = list.first().materialId
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        CalmMeta(title)
        when (materials.status) {
            UiStatus.LOADING -> JourneyLoading("正在读取本会话材料…")
            UiStatus.ERROR -> CalmMeta(materials.message ?: "材料列表暂不可用，可先不附原文依据。")
            UiStatus.EMPTY -> CalmMeta("本会话还没有可引用的材料，可先不附原文依据。")
            UiStatus.READY -> {
                if (list.isEmpty()) {
                    CalmMeta("本会话还没有可引用的材料，可先不附原文依据。")
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        list.forEach { material ->
                            val selected = material.materialId == selectedMaterialId
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (selected) EditPalette.Mint else EditPalette.Cream)
                                    .clickable(enabled = enabled, role = Role.Button) {
                                        selectedMaterialId = material.materialId
                                    }
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                            ) {
                                Text(
                                    "${material.seq}. ${material.title?.takeIf { it.isNotBlank() } ?: material.kind}",
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = EditPalette.Ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = quote,
                        onValueChange = { quote = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("引用原句") },
                        placeholder = { Text("从上面的材料里逐字摘录一句") },
                        minLines = 2,
                        maxLines = 4,
                        enabled = enabled,
                    )
                    TextButton(
                        onClick = {
                            val materialId = selectedMaterialId ?: return@TextButton
                            val text = quote.trim()
                            if (text.isNotEmpty() && anchors.none { it.materialId == materialId && it.quote == text }) {
                                onAnchorsChange(anchors + Anchor(materialId = materialId, box = null, quote = text))
                            }
                            quote = ""
                        },
                        enabled = enabled && selectedMaterialId != null && quote.trim().isNotEmpty(),
                    ) { Text("添加原文依据") }
                    CalmMeta("引用的原句必须能在所选材料原文中逐字找到，保存时由引擎核验。")
                }
            }
        }
        anchors.forEachIndexed { index, anchor ->
            val material = list.firstOrNull { it.materialId == anchor.materialId }
            val where = material?.let { "${it.seq}. ${it.title?.takeIf { it.isNotBlank() } ?: it.kind}" } ?: anchor.materialId
            CalmNote("已附依据 ${index + 1} · $where", "“${anchor.quote.trim()}”") {
                TextButton(onClick = { onAnchorsChange(anchors.filterIndexed { i, _ -> i != index }) }, enabled = enabled) {
                    Text("移除这条依据")
                }
            }
        }
    }
}
