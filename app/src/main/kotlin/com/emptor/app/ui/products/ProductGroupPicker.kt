package com.emptor.app.ui.products

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import com.emptor.app.ui.components.CalmMeta

private const val NEW_GROUP = "__NEW_GROUP__"

/**
 * 选已有组 / 未归类，或新建商品组拆出当前材料；写入都由 ViewModel 交给引擎。
 * 显示当前材料摘要与组内档位/商家，撤销最近一次人工拆组或改归属。
 */
@Composable
internal fun ProductGroupPicker(
    choices: List<Pair<String, String>>,
    currentKey: String?,
    saving: Boolean,
    error: String?,
    onConfirm: (String) -> Unit,
    onCreate: (String?) -> Unit,
    onDismiss: () -> Unit,
    materialSummary: String? = null,
    offerSummary: String? = null,
    onUndo: (() -> Unit)? = null,
) {
    var selected by rememberSaveable(currentKey) { mutableStateOf(currentKey) }
    var newTitle by rememberSaveable(currentKey) { mutableStateOf("") }
    var lastActionWasUndo by remember(currentKey) { mutableStateOf(false) }
    val creatingNew = selected == NEW_GROUP
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text("修改商品归属") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()).selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                materialSummary?.takeIf { it.isNotBlank() }?.let { CalmMeta("当前材料：$it") }
                offerSummary?.takeIf { it.isNotBlank() }?.let { CalmMeta("当前档位：$it") }
                CalmMeta("确认后将重新读取商品组、材料与当前报价。")
                CalmMeta("误合并了商品？选「新建商品组」并填写组名，可把这份材料从当前组单独拆出。")
                choices.forEach { (key, label) ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(
                            selected = key == selected,
                            enabled = !saving,
                            role = Role.RadioButton,
                            onClick = { selected = key },
                        ),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = key == selected, onClick = null, enabled = !saving)
                        Text(label)
                    }
                }
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(
                        selected = creatingNew,
                        enabled = !saving,
                        role = Role.RadioButton,
                        onClick = { selected = NEW_GROUP },
                    ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = creatingNew, onClick = null, enabled = !saving)
                    Text("新建商品组…")
                }
                if (creatingNew) {
                    OutlinedTextField(
                        value = newTitle,
                        onValueChange = { if (it.length <= 24) newTitle = it },
                        label = { Text("新商品组名（可留空，用材料标题）") },
                        singleLine = true,
                        enabled = !saving,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                error?.let { CalmMeta("失败原因：$it") }
            }
        },
        confirmButton = {
            val canConfirm = !saving && if (creatingNew) {
                true
            } else {
                selected != currentKey && choices.any { it.first == selected }
            }
            TextButton(
                enabled = canConfirm,
                onClick = {
                    lastActionWasUndo = false
                    if (creatingNew) onCreate(newTitle.trim().takeIf { it.isNotEmpty() })
                    else selected?.let(onConfirm)
                },
            ) {
                Text(
                    when {
                        saving -> "正在保存…"
                        error != null && !lastActionWasUndo -> "重试保存"
                        creatingNew -> "新建并拆出"
                        else -> "确认归属"
                    },
                )
            }
        },
        dismissButton = {
            Row {
                if (onUndo != null) {
                    TextButton(
                        enabled = !saving,
                        onClick = {
                            lastActionWasUndo = true
                            onUndo()
                        },
                    ) { Text(if (error != null && lastActionWasUndo) "重试撤销" else "撤销上一步") }
                }
                TextButton(enabled = !saving, onClick = onDismiss) { Text("取消") }
            }
        },
    )
}
