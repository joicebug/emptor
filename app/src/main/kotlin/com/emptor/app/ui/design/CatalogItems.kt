package com.emptor.app.ui.design

import androidx.compose.foundation.lazy.LazyListScope
import com.emptor.app.ui.DesignPage
import com.emptor.app.ui.components.CalmRow
import com.emptor.app.ui.components.CalmSection

/** Design-only entry index. Never renders or owns any domain data. */
fun LazyListScope.catalogItems(
    onOpen: (DesignPage) -> Unit,
    onMaterials: () -> Unit,
    onSession: () -> Unit,
) {
    item {
        CalmSection("决策与依据", "3 个页面")
        CalmRow("确认点详情", "问题、问法、出处、反馈",
            { onOpen(DesignPage.POINT_DETAIL) }, leading = "01")
        CalmRow("图片原文高亮", "截图来源与坐标",
            { onOpen(DesignPage.IMAGE_ANCHOR) }, leading = "02")
        CalmRow("文字原文定位", "文字引用与原文",
            { onOpen(DesignPage.TEXT_ANCHOR) }, leading = "03")
    }
    item {
        CalmSection("材料与分析", "3 个页面")
        CalmRow("图片材料预览", "图片与材料信息",
            { onOpen(DesignPage.MATERIAL_IMAGE) }, leading = "04")
        CalmRow("文字材料预览", "文本和来源信息",
            { onOpen(DesignPage.MATERIAL_TEXT) }, leading = "05")
        CalmRow("提交任务进度", "任务状态的组件预览",
            { onOpen(DesignPage.JOB_STATUS) }, leading = "06")
    }
    item {
        CalmSection("系统状态", "4 个页面")
        CalmRow("读屏与授权", "权限说明、启停控制",
            { onOpen(DesignPage.SCREEN_PERMISSION) }, leading = "07")
        CalmRow("空态与未接入", "没有数据时的页面",
            { onOpen(DesignPage.EMPTY_STATE) }, leading = "08")
        CalmRow("错误与降级", "权限、网络、接口失败",
            { onOpen(DesignPage.ERROR_STATE) }, leading = "09")
        CalmRow("会话恢复", "恢复上次本机会话编号的界面",
            { onOpen(DesignPage.SESSION_RECOVERY) }, leading = "10")
    }
    item {
        CalmSection("三个主模块")
        CalmRow("材料", "前往材料输入与材料列表", onMaterials, leading = "▧")
        CalmRow("会话", "前往会话与读屏控制", onSession, leading = "▤")
    }
}
