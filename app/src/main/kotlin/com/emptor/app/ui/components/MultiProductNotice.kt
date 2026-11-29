package com.emptor.app.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** P66 stage 0: count is a reminder, never evidence that multiple products exist. */
internal fun shouldSuggestSeparateSessions(materialCount: Int): Boolean = materialCount > 8

@Composable
internal fun MultiProductNotice(materialCount: Int, onOpenSession: () -> Unit) {
    if (!shouldSuggestSeparateSessions(materialCount)) return
    CalmNote(
        "材料较多 · 建议按商品分会话",
        "当前已有 ${materialCount} 份材料。若包含不同商品，价格与条款可能被放在一起核对。建议每个商品单独创建会话。",
        content = {
            CalmMeta("原会话与已保存材料会保留；请将新商品的材料添加到新会话。暂不支持自动移动或归类。")
            EditAction("按商品新建会话", onOpenSession, Modifier.fillMaxWidth(), secondary = true)
        },
    )
}
