package com.emptor.app.ui.products

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.emptor.app.ui.UiStatus
import com.emptor.app.ui.components.CalmMeta
import com.emptor.app.ui.components.CalmNote
import com.emptor.app.ui.components.CalmSection
import com.emptor.app.ui.components.EditAction
import com.emptor.app.ui.journey.formatMoney
import com.emptor.engine.api.MaterialInfo
import com.emptor.engine.api.Offer
import com.emptor.engine.api.ProductGroup

private const val UNGROUPED_TARGET = "__UNGROUPED__"

/** 只在决策状态归属当前交易时读取其报价，避免切换交易后把旧交易的商家/档位串到当前弹窗。 */
internal fun scopedOffersForSession(
    decisionSessionId: String,
    activeSessionId: String?,
    offers: List<Offer>,
): List<Offer> = if (!activeSessionId.isNullOrBlank() && decisionSessionId == activeSessionId) offers else emptyList()

/**
 * 选档页的人工拆组与撤销入口：
 * - 列出组（含迁空的旧组）、材料摘要、当前报价的商家与档位；
 * - 选材料后可新建组拆出或移动到已有组，也可撤销上一步；
 * - 失败留在原处显示原因，并可原样重试。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ManualGroupDialog(
    groups: List<ProductGroup>,
    groupsStatus: UiStatus,
    groupsError: String?,
    materials: List<MaterialInfo>,
    offers: List<Offer>,
    saving: Boolean,
    processing: Boolean,
    historical: Boolean,
    error: String?,
    onMove: (List<String>, String?, () -> Unit) -> Unit,
    onCreate: (List<String>, String?, () -> Unit) -> Unit,
    onUndo: (() -> Unit) -> Unit,
    onReload: () -> Unit,
    onDismiss: () -> Unit,
) {
    val activeMaterials = materials.filter { it.state != "DELETED" }
    val namedGroups = groups.filter { it.groupKey.isNotBlank() && it.groupKey != "UNGROUPED" }
        .sortedBy { it.title }
    val canEdit = !saving && !processing && !historical && groupsStatus == UiStatus.READY
    var selectedMaterials by remember { mutableStateOf(setOf<String>()) }
    var newTitle by remember { mutableStateOf("") }
    var targetGroup by remember { mutableStateOf(UNGROUPED_TARGET) }
    var lastAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    LaunchedEffect(activeMaterials.map { it.materialId }) {
        val alive = activeMaterials.map { it.materialId }.toSet()
        selectedMaterials = selectedMaterials.filter { it in alive }.toSet()
    }
    LaunchedEffect(namedGroups.map { it.groupKey }) {
        if (targetGroup != UNGROUPED_TARGET && namedGroups.none { it.groupKey == targetGroup }) {
            targetGroup = UNGROUPED_TARGET
        }
    }

    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text("拆组与撤销") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CalmMeta("误合并后的材料可拆到新组或移动到别的组；操作后重新读取组、材料和当前报价，关闭弹窗后按需重算。")
                if (historical) {
                    CalmNote("历史交易 · 只读", "该交易已结束，不能再修改商品归属或撤销。")
                } else if (processing) {
                    CalmMeta("正在核对中，完成后可继续拆组或撤销。")
                } else if (groupsStatus == UiStatus.LOADING) {
                    CalmMeta("正在读取商品组与材料…")
                } else if (groupsStatus == UiStatus.ERROR) {
                    CalmNote("商品组读取失败", groupsError ?: "请重新读取后再试。") {
                        TextButton(enabled = !saving, onClick = onReload) { Text("重新读取") }
                    }
                }
                CalmSection("商品组与档位", "${namedGroups.size} 组")
                if (namedGroups.isEmpty()) {
                    CalmMeta("还没有商品组。先在材料核对里归组，或从下面选材料新建商品组。")
                }
                namedGroups.forEach { group ->
                    val offer = offers.firstOrNull { it.groupKey == group.groupKey }
                    val groupMaterials = activeMaterials.filter {
                        materialGroupKey(it.groupKey) == group.groupKey
                    }
                    CalmNote(
                        group.title,
                        when {
                            group.materialCount == 0 -> "0 份材料 · 空组：旧组保留，但不能再确认报价或下单"
                            offer != null -> "${group.materialCount} 份材料 · 商家 ${offer.merchant?.takeIf { it.isNotBlank() } ?: "未填写"}" +
                                " · 档位 ${offer.selectedSpec.takeIf { it.isNotBlank() } ?: "未填写"}" +
                                " · 应付 ${formatMoney(offer.payableMinor, offer.currency)}"
                            else -> "${group.materialCount} 份材料 · 尚未确认档位"
                        },
                    ) {
                        if (groupMaterials.isNotEmpty()) {
                            CalmMeta("材料摘要：" + groupMaterials.joinToString("、") { materialLabel(it) })
                        } else {
                            CalmMeta("材料摘要：无（迁空后仍保留组号）")
                        }
                    }
                }

                CalmSection("材料与归属", "可多选")
                if (activeMaterials.isEmpty()) {
                    CalmMeta("当前交易没有可移动的材料。")
                } else {
                    activeMaterials.forEach { material ->
                        val checked = material.materialId in selectedMaterials
                        val currentGroup = namedGroups.firstOrNull {
                            it.groupKey == materialGroupKey(material.groupKey)
                        }?.title ?: "未归类"
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(
                                enabled = canEdit,
                                onClick = {
                                    selectedMaterials = if (checked) selectedMaterials - material.materialId
                                    else selectedMaterials + material.materialId
                                },
                            ),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = null,
                                enabled = canEdit,
                            )
                            Column(Modifier.weight(1f)) {
                                Text(materialLabel(material), fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                CalmMeta("当前：$currentGroup")
                            }
                        }
                    }
                    OutlinedTextField(
                        value = newTitle,
                        onValueChange = { if (it.length <= 24) newTitle = it },
                        label = { Text("新商品组名（可留空，用材料标题）") },
                        singleLine = true,
                        enabled = canEdit,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    EditAction(
                        if (saving) "正在保存…" else "新建商品组并拆出",
                        onClick = {
                            val ids = activeMaterials.map { it.materialId }.filter { it in selectedMaterials }
                            val title = newTitle.trim().takeIf { it.isNotEmpty() }
                            val action = {
                                onCreate(ids, title) {
                                    selectedMaterials = emptySet()
                                    newTitle = ""
                                }
                            }
                            lastAction = action
                            action()
                        },
                        enabled = canEdit && selectedMaterials.isNotEmpty(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    CalmMeta("或移动到已有组：")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = targetGroup == UNGROUPED_TARGET,
                            onClick = { targetGroup = UNGROUPED_TARGET },
                            enabled = canEdit,
                            label = { Text("未归类") },
                        )
                        namedGroups.forEach { group ->
                            FilterChip(
                                selected = targetGroup == group.groupKey,
                                onClick = { targetGroup = group.groupKey },
                                enabled = canEdit,
                                label = { Text(group.title) },
                            )
                        }
                    }
                    EditAction(
                        "移动到所选组",
                        onClick = {
                            val ids = activeMaterials.map { it.materialId }.filter { it in selectedMaterials }
                            val target = targetGroup.takeUnless { it == UNGROUPED_TARGET }
                            val action = {
                                onMove(ids, target) {
                                    selectedMaterials = emptySet()
                                }
                            }
                            lastAction = action
                            action()
                        },
                        enabled = canEdit && selectedMaterials.isNotEmpty(),
                        secondary = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                error?.let { reason ->
                    CalmNote("操作未成功", reason) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(
                                enabled = canEdit && lastAction != null,
                                onClick = { lastAction?.invoke() },
                            ) { Text("重试上一步") }
                            TextButton(enabled = !saving, onClick = onReload) { Text("重新读取") }
                        }
                    }
                }
                if (error == null) {
                    TextButton(enabled = !saving, onClick = onReload) { Text("重新读取当前组与报价") }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !saving, onClick = onDismiss) { Text("关闭") }
        },
        dismissButton = {
            TextButton(
                enabled = canEdit,
                onClick = {
                    val action = {
                        onUndo {
                            selectedMaterials = emptySet()
                        }
                    }
                    lastAction = action
                    action()
                },
            ) { Text("撤销上一步") }
        },
    )
}

private fun materialLabel(material: MaterialInfo): String {
    val title = material.title?.takeIf { it.isNotBlank() } ?: material.kind
    return "${material.seq}. $title"
}
