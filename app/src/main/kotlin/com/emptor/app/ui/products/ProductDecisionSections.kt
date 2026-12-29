package com.emptor.app.ui.products

import com.emptor.app.ui.components.displayMaterialText
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.unit.dp
import com.emptor.app.ui.components.CalmMeta
import com.emptor.app.ui.components.CalmRow
import com.emptor.app.ui.theme.severityLabel
import com.emptor.engine.api.ConfirmPoint

/** Each section contains already-grouped findings from the engine, never locally classified. */
internal data class ProductDecisionSection(
    val groupKey: String,
    val title: String,
    val points: List<ConfirmPoint>,
)

@Composable
internal fun ProductDecisionSections(
    sections: List<ProductDecisionSection>,
    onOpenPoint: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (sections.isEmpty()) CalmMeta("暂无已归组商品")
        sections.forEach { section ->
            key(section.groupKey) {
                var expanded by rememberSaveable { mutableStateOf(false) }
                val pending = section.points.filter { it.status == "PENDING" }
                CalmRow(
                    section.title,
                    "${pending.size} 件待确认 · " + if (expanded) "收起" else "展开",
                    onClick = { expanded = !expanded },
                    leading = if (expanded) "⌄" else "›",
                )
                if (expanded) {
                    if (pending.isEmpty()) {
                        CalmMeta("暂无待确认事项，不代表交易安全。")
                    }
                    pending.forEach { point ->
                        key(point.pointId) {
                            val base = "${severityLabel(point.severity)} · ${displayMaterialText(point.suggestion)}"
                            CalmRow(displayMaterialText(point.title),
                                if (point.scope == "UNGROUPED") "未归类 · 跨商品需复核 · $base" else base,
                                onClick = { onOpenPoint(point.pointId) })
                        }
                    }
                }
            }
        }
    }
}
