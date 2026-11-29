package com.emptor.app.ui.session

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.emptor.app.ui.components.BackRow
import com.emptor.app.ui.components.CalmMeta
import com.emptor.app.ui.components.CalmNote
import com.emptor.app.ui.components.EditAction
import com.emptor.app.ui.components.EditHeadline

/** Create an independent real session; never move or delete existing material. */
@Composable
internal fun NewProductSessionScreen(
    sessionId: String?,
    changing: Boolean,
    notice: String?,
    onCreate: (String) -> Unit,
    onCreated: () -> Unit,
    onBack: () -> Unit,
) {
    val originalSessionId = rememberSaveable { sessionId.orEmpty() }
    var title by rememberSaveable { mutableStateOf("") }
    var submitted by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(sessionId, changing) {
        if (submitted && !changing && sessionId != null && sessionId != originalSessionId) {
            onCreated()
        }
    }

    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        BackRow("会话", onBack)
        EditHeadline("按商品新建会话")
        CalmNote("每个商品单独核对", "原会话和材料均保留。新会话创建后，请添加该商品的材料。")
        OutlinedTextField(
            value = title,
            onValueChange = { title = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("商品名称或型号") },
            singleLine = true,
            enabled = !changing,
        )
        EditAction(
            if (changing) "正在创建…" else "创建商品会话",
            onClick = {
                submitted = true
                onCreate(title.trim())
            },
            modifier = Modifier.fillMaxWidth(),
            enabled = title.isNotBlank() && !changing,
        )
        if (submitted && !changing) notice?.let { CalmMeta(it) }
    }
}
