package com.emptor.collect.capture

import java.io.File

enum class SourceKind { IMAGE, TEXT, A11Y_TREE }

enum class Trigger { USER_SHARE, USER_CAPTURE, USER_PASTE, AUTO_OBSERVE, AUTO_CAPTURE }

data class CaptureRequest(
    val sessionId: String,
    val sourceApp: String,
    val sourceKind: SourceKind,
    val trigger: Trigger,
    val uriOrText: String,
    val masked: Boolean = false,
)

/**
 * CaptureBundle 落盘（接口①）。
 * 字段以 contracts/schemas/capture_bundle.schema.json 为准；不做解析、不判页面类型、不去重。
 */
class CaptureBundleWriter(private val materialsRoot: File) {

    fun write(req: CaptureRequest): File =
        TODO("写 materials/<session_id>/<material_id>.json|.png|.txt + 元数据；>20MB 抛 E_TOO_LARGE")
}