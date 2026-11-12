package com.emptor.app.ui.decision

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.emptor.app.ui.DesignPage
import com.emptor.app.ui.components.CalmMeta
import com.emptor.app.ui.components.CalmNote
import com.emptor.app.ui.components.CalmRow
import com.emptor.app.ui.components.CalmSection
import com.emptor.app.ui.components.EditAction

/** Decision preview content only: point, question, action and evidence. */
fun LazyListScope.decisionPreviewItems(
    page: DesignPage,
    onOpen: (DesignPage) -> Unit,
    onMaterials: () -> Unit,
) {
    when (page) {
        DesignPage.POINT_DETAIL -> {
            item {
                CalmSection("确认点")
                CalmNote("待添加确认点标题", "由 D 组提供风险等级、确认维度、状态与内容。")
            }
            item {
                CalmSection("建议问法", "由 B 组提供")
                CalmNote("待添加可发送的问法", "收到 B / D 的正式内容后，可以复制建议问法。")
                EditAction("复制问法 · 待接入", {}, Modifier.fillMaxWidth(), enabled = false)
            }
            item {
                CalmSection("原文依据", "可查看页面布局")
                CalmRow("查看图片原文", "由 C 组添加截图、D 组添加高亮坐标",
                    { onOpen(DesignPage.IMAGE_ANCHOR) }, leading = "▧")
                CalmRow("查看文字原文", "由 C 组采集文字、D 组提供引用",
                    { onOpen(DesignPage.TEXT_ANCHOR) }, leading = "≡")
            }
            item {
                CalmSection("处理这条问题")
                CalmMeta("确认、跳过、误报等动作由 D 组负责记录；无正式确认点时不可提交。")
                EditAction("确认 / 跳过 / 误报 · 待接入", {}, Modifier.fillMaxWidth(), enabled = false)
                CalmRow("补充新材料", "继续完善这笔交易的信息", onMaterials, leading = "+")
            }
        }
        DesignPage.IMAGE_ANCHOR -> {
            item {
                CalmSection("原始截图")
                CalmNote("由 C 组负责提供截图", "D 组负责提供原文依据与高亮坐标。")
            }
            item {
                CalmNote("图片定位尚未接入",
                    "D 的 getAnchorImage 返回真实坐标后显示高亮框；这里不绘制虚构标记。")
                CalmRow("查看文字版本", "切换到文字出处页面",
                    { onOpen(DesignPage.TEXT_ANCHOR) }, leading = "≡")
            }
        }
        DesignPage.TEXT_ANCHOR -> {
            item {
                CalmSection("引用原文")
                CalmNote("由 C 组负责添加文字材料",
                    "由 D 组负责提供引用原句与来源。TEXT 材料没有图片坐标。")
            }
            item {
                CalmRow("查看图片版本", "切换到原图查看页面",
                    { onOpen(DesignPage.IMAGE_ANCHOR) }, leading = "▧")
            }
        }
        else -> Unit
    }
}
