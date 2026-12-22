package com.emptor.app.ui.journey

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.Alignment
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
    options: List<Pair<String?, String>>,
    selected: String?,
    onSelect: (String) -> Unit,
    enabled: Boolean = true,
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { (value, label) ->
            JourneyChoiceChip(
                label = label,
                selected = value != null && value == selected,
                enabled = enabled,
                onClick = { value?.let(onSelect) },
            )
        }
    }
}

/**
 * 单个可选项：选中用深松绿描边 + 薄荷底，未选只用中性描边——
 * 只靠底色深浅区分在强光下和色觉差异下都读不出来，所以同时给描边与字重。
 * 高度不小于 48dp，达到触控下限。
 */
@Composable
internal fun JourneyChoiceChip(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier
            .heightIn(min = 48.dp)
            .clip(shape)
            .background(if (selected) EditPalette.Mint else EditPalette.Cream)
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) EditPalette.Forest else EditPalette.Outline,
                shape = shape,
            )
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            fontSize = 14.sp,
            lineHeight = 19.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (enabled) EditPalette.Ink else EditPalette.Subtext,
        )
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
                    ChoiceChips(
                        options = list.map {
                            it.materialId to "${it.seq}. ${it.title?.takeIf { t -> t.isNotBlank() } ?: it.kind}"
                        },
                        selected = selectedMaterialId.orEmpty(),
                        onSelect = { selectedMaterialId = it },
                        enabled = enabled,
                    )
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
