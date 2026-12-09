package com.emptor.app.ui.products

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
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import com.emptor.app.ui.components.CalmMeta

/** The choices are supplied by D; the picker does not create groups or write materials. */
@Composable
internal fun ProductGroupPicker(
    choices: List<Pair<String, String>>,
    currentKey: String?,
    saving: Boolean,
    error: String?,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var selected by rememberSaveable(currentKey) { mutableStateOf(currentKey) }
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text("修改商品归属") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                CalmMeta("确认后将重新核对相关材料。")
                if (choices.none { it.first != "UNGROUPED" })
                    CalmMeta("尚无可选商品组。请保留未归类，补充能识别商品的材料后重新核对；当前接口不支持手动新建商品组。")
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
                error?.let { CalmMeta(it) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !saving && selected != currentKey && choices.any { it.first == selected },
                onClick = { selected?.let(onConfirm) },
            ) { Text(if (saving) "正在保存…" else "确认归属") }
        },
        dismissButton = { TextButton(enabled = !saving, onClick = onDismiss) { Text("取消") } },
    )
}
