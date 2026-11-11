package com.emptor.collect.service

/**
 * 读屏开关的宿主：只做「读屏开 / 关」，不做后台常驻、不做开机自启。
 * 真实实现继承 AccessibilityService（首日由 C 补），这里先固定状态位与回调形状。
 */
class ScreenCaptureService {

    var screenReadEnabled: Boolean = false
        private set

    /** 用户点「开启读屏」：注册事件，按 D 给的 session_id 采节点树。 */
    fun start() {
        screenReadEnabled = true
        TODO("C：注册 TYPE_WINDOW_CONTENT_CHANGED / TYPE_VIEW_SCROLLED")
    }

    /** 关掉后会话仍在，只是不再从屏幕读取。 */
    fun stop() {
        screenReadEnabled = false
    }

    fun onTreeCaptured(sessionId: String, nodesJson: String) {
        // TODO(C)：白名单 7 字段序列化；节点 > 5000 或深度 > 60 写 truncated: true
    }
}