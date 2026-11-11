package com.emptor.app.entry

/**
 * 三个送料入口：分享 / 选图 / 粘贴。
 * 这里只负责「拿到 URI 或文本」，落盘与元数据由 C 的 CaptureBundleWriter 做；
 * 写库前必须先把 session_id 从 D 拿到（拿不到报 E_SESSION_MISSING，不许自己新建）。
 */
object EntryPoint {

    fun onShare(uris: List<String>) {
        TODO("A：接 ACTION_SEND；多张图按顺序逐个提交")
    }

    fun onPickImages(uris: List<String>) {
        TODO("A：系统选图器；部分照片授权时降级提示")
    }

    fun onPaste(text: String) {
        TODO("A：剪贴板文本 → 交给 C 落成 .txt")
    }
}