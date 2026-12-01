package com.emptor.app.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.animation.animateColorAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** In-page task switcher: 48dp minimum hit target, visible label and selected semantics. */
@Composable
internal fun <T> LocalTaskTabs(items: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        items.forEach { item ->
            val active = item == selected
            val fill by animateColorAsState(if (active) EditPalette.Mint else Color.White, label = "tab-fill")
            Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp))
                .background(fill).border(1.dp, if (active) EditPalette.Forest.copy(alpha = .28f) else EditPalette.Outline, RoundedCornerShape(12.dp))
                .selectable(selected = active, role = Role.Tab, onClick = { onSelect(item) })
                .padding(horizontal = 6.dp, vertical = 12.dp),
                contentAlignment = Alignment.Center) {
                Text(label(item), color = EditPalette.Ink,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
    }
}
