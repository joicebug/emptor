package com.emptor.app.ui.components

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.unit.dp

/** Only navigation: this component has no access to any feature state or API. */
@Composable
fun BackRow(label: String, onBack: () -> Unit) {
    TextButton(onClick = onBack, modifier = Modifier.heightIn(min = 48.dp).padding(start = 12.dp, top = 4.dp)) {
        Text("←  返回" + label, color = EditPalette.Forest)
    }
}
