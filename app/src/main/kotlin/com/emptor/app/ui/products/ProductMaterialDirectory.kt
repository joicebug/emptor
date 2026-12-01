package com.emptor.app.ui.products

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.emptor.app.ui.components.CalmMeta
import com.emptor.app.ui.components.CalmRow
import com.emptor.app.ui.components.EditCard
import com.emptor.engine.api.MaterialInfo

/** Presentation-only section, populated by the real grouping response when available. */
internal data class ProductMaterialSection(
    val groupKey: String?,
    val title: String,
    val materials: List<MaterialInfo>,
)

internal fun productDirectoryOrder(sections: List<ProductMaterialSection>): List<ProductMaterialSection> =
    sections.sortedWith(compareBy<ProductMaterialSection> { it.groupKey == null || it.groupKey == "UNGROUPED" }.thenBy { it.title })

/** The caller owns loading, mutations and refresh. This UI never guesses a product identity. */
@Composable
internal fun ProductMaterialDirectory(
    sections: List<ProductMaterialSection>,
    canEdit: Boolean,
    onOpenMaterial: (MaterialInfo) -> Unit,
    onChangeGroup: (MaterialInfo) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (sections.all { it.materials.isEmpty() }) {
            CalmMeta("暂无商品材料")
        }
        productDirectoryOrder(sections).filter { it.materials.isNotEmpty() }.forEach { section ->
            key(section.groupKey) {
                var expanded by rememberSaveable { mutableStateOf(section.groupKey == null || section.groupKey == "UNGROUPED") }
                EditCard(Modifier.fillMaxWidth()) {
                    val title = if (section.groupKey == null || section.groupKey == "UNGROUPED") "未归类" else section.title
                    CalmRow(
                        title,
                        "${section.materials.size} 份材料 · " + if (expanded) "收起" else "展开",
                        onClick = { expanded = !expanded },
                        leading = if (expanded) "⌄" else "›",
                    )
                    if (expanded) {
                        if (section.groupKey == null || section.groupKey == "UNGROUPED") {
                            CalmMeta("这些材料尚未归组，因此未参与组内核对。")
                        }
                        section.materials.forEach { material ->
                            key(material.materialId) {
                                val kind = when (material.kind) {
                                    "IMAGE" -> "截图 / 图片"
                                    "TEXT" -> "文字材料"
                                    else -> "读屏抓取"
                                }
                                CalmRow(
                                    kind,
                                    "第 ${material.seq} 份 · 归属：$title",
                                    onClick = { onOpenMaterial(material) },
                                    leading = if (material.kind == "IMAGE") "▧" else "≡",
                                )
                                if (canEdit) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End,
                                        verticalAlignment = Alignment.CenterVertically) {
                                        TextButton(onClick = { onChangeGroup(material) }) {
                                            Text("修改归属")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
