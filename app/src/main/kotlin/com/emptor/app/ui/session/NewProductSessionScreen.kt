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
import com.emptor.app.ui.components.VisualBanner
import com.emptor.app.ui.components.EvidenceMotif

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
        BackRow("交易目录", onBack)
        EditHeadline("新建交易")
        VisualBanner("整理一笔新的交易","先创建交易，再添加聊天、报价和商品页面。",EvidenceMotif.PACKAGE)
        OutlinedTextField(
            value = title,
            onValueChange = { title = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("交易名称（选填）") },
            singleLine = true,
            enabled = !changing,
        )
        EditAction(
            if (changing) "正在创建…" else "创建并添加材料",
            onClick = {
                submitted = true
                onCreate(title.trim())
            },
            modifier = Modifier.fillMaxWidth(),
            enabled = !changing,
        )
        if (submitted && !changing) notice?.let { CalmMeta(it) }
    }
}
