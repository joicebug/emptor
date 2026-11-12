package com.emptor.app.ui

/** Preview route identifiers only; they never stand for an EngineApi business result. */
enum class DesignPage(val title: String, val owner: String, val responsibility: String) {
    CATALOG("页面目录", "A", "由 A 组负责设计页面与交互，各业务模块由对应小组接入"),
    POINT_DETAIL("确认点详情", "D / B", "由 D 组负责添加确认点、风险和出处，由 B 组负责提供可发送问法"),
    IMAGE_ANCHOR("图片原文高亮", "C / D", "由 C 组负责添加原始截图，由 D 组负责提供图片位置和高亮坐标"),
    TEXT_ANCHOR("文字原文定位", "C / D", "由 C 组负责采集原文，由 D 组负责提供引用与定位"),
    MATERIAL_IMAGE("图片材料预览", "C / D", "由 C 组负责提供图片，由 D 组负责提供材料索引与状态"),
    MATERIAL_TEXT("文字材料预览", "C / D", "由 C 组负责提供文字，由 D 组负责提供材料读取接口"),
    JOB_STATUS("提交任务进度", "D", "由 D 组负责提供任务编号、进度和失败原因"),
    SCREEN_PERMISSION("读屏与授权", "C / D", "由 C 组负责读屏权限及采集，由 D 组负责读屏控制接口"),
    SESSION_RECOVERY("会话恢复", "A / D", "由 A 组负责恢复界面，D 组负责提供真实会话能力"),
    EMPTY_STATE("空态与未接入", "A / D", "由 A 组负责页面状态设计，由 D 组负责返回真实空态"),
    ERROR_STATE("错误与降级", "A / C / D", "由 A 组负责错误文案，C / D 组负责返回权限和接口错误"),
}
