package com.emptor.app.entry

import com.emptor.engine.api.SubmitItem

/**
 * 三个送料入口：分享 / 选图 / 粘贴。
 * 这里只负责把「用户选了什么」包成 [SubmitItem] 交给 D 的 submitMaterials；
 * 落盘、算 sha256、去重、定 seq 全在 D（D 自己实现，不调 C 的类；产出的
 * CaptureBundle 与 C 采集侧同格式，由 contracts/schemas/capture_bundle.schema.json 约束）。
 * session_id 必须由 createSession 拿到；拿不到就走 ERROR 态，不许自己新建会话。
 */
object EntryPoint {

    fun shareItems(uris: List<String>): List<SubmitItem> =
        uris.map { SubmitItem(kind = "IMAGE", uri = it, trigger = "USER_SHARE") }

    fun pickedItems(uris: List<String>): List<SubmitItem> =
        uris.map { SubmitItem(kind = "IMAGE", uri = it, trigger = "USER_CAPTURE") }

    /** 粘贴是 TEXT 材料，没有坐标；落成 .txt 由 D 做，A 不写文件。 */
    fun pasteItem(text: String): SubmitItem =
        SubmitItem(kind = "TEXT", text = text.trim(), trigger = "USER_PASTE")

    // TODO(A)：拿到 items 后调 submitMaterials(sessionId, items) → jobId → getJobStatus 轮询
}