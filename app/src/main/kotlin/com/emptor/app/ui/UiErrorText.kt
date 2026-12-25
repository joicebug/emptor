package com.emptor.app.ui

import com.emptor.engine.api.EngineResult

/** Safe, actionable copy for every error code in docs/plan v0.4. */
data class UiErrorPresentation(
    val title: String,
    val description: String,
    val recovery: String,
) {
    val message: String get() = "$title。$description $recovery".trim()
}

fun EngineResult.Err.userFacingError(): UiErrorPresentation = when (code) {
    "E_NOT_CONNECTED" -> UiErrorPresentation(
        "服务暂不可用", "当前还不能连接到处理服务。", "可以稍后重试，已输入的内容请先保留。",
    )
    "E_SESSION_MISSING" -> UiErrorPresentation(
        "还没有交易会话", "材料需要关联到一笔交易。", "请先创建交易会话后再提交。",
    )
    "E_TOO_LARGE" -> UiErrorPresentation(
        "文件过大", "单个文件不能超过 20 MB。", "请选择较小的文件或分批添加。",
    )
    "E_HASH_MISMATCH" -> UiErrorPresentation(
        "文件校验失败", "保存时未能验证文件完整性。", "请重新选择原文件后再提交。",
    )
    "E_TRUNCATED" -> UiErrorPresentation(
        "内容可能不完整", "部分屏幕内容超出可读取范围。", "请核对原文，必要时补充截图或文字。",
    )
    "E_MASK_INCOMPLETE" -> UiErrorPresentation(
        "隐私保护尚未完成", "部分敏感信息还没有完成保护处理。", "请勿直接上传未经保护的内容，稍后重试。",
    )
    "E_QUOTE_MISS" -> UiErrorPresentation(
        "原文未能核实", "引用内容没有在材料中得到验证。", "可补充更清晰的原始截图或文字。",
    )
    "E_SCHEMA_INVALID" -> UiErrorPresentation(
        "内容暂时无法分析", "模型返回的格式没有通过校验，当前使用本地规则处理。", "恢复后可重试且不重复导入；原始材料仍会保留。",
    )
    // 2026-12-24 P1-05 冻结契约：模型故障四个码分开提示，不再与格式错（E_SCHEMA_INVALID）混在一起。
    "E_MODEL_NETWORK" -> UiErrorPresentation(
        "模型服务连不上", "当前无法连接到模型服务（网络、地址或证书问题）。", "已改用本地规则处理；网络恢复后可重试，不会重复导入材料。",
    )
    "E_MODEL_TIMEOUT" -> UiErrorPresentation(
        "模型服务响应超时", "这次分析等待模型返回超时了。", "已改用本地规则处理；稍后重试不会重复导入材料。",
    )
    "E_MODEL_AUTH" -> UiErrorPresentation(
        "模型服务鉴权失败", "模型服务拒绝了本次请求（密钥无效或无权限）。", "请在模型设置里核对密钥；已改用本地规则处理，恢复后重试不会重复导入。",
    )
    "E_MODEL_QUOTA" -> UiErrorPresentation(
        "模型服务额度不足", "模型服务报告配额用尽或欠费。", "请检查模型服务账单或配额；已改用本地规则处理，恢复后重试不会重复导入。",
    )
    "E_NOT_FOUND" -> UiErrorPresentation(
        "记录暂不可用", "这条记录可能已过期或被移除。", "请返回所属页面并刷新。",
    )
    "E_NO_IMAGE" -> UiErrorPresentation(
        "没有原始图片", "纯文本材料不会生成图片高亮。", "请查看相应文字出处。",
    )
    "E_IMAGE_BROKEN" -> UiErrorPresentation("图片文件无法识别","图片可能损坏、为空或格式不受支持。","请重新选择可正常打开的原图。")
    "E_OCR_UNAVAILABLE" -> UiErrorPresentation("文字识别暂不可用","图片可读取，但识别服务未完成。","保留原图，稍后重新核对或补充文字。")
    "E_NO_TEXT" -> UiErrorPresentation(
        "没有独立文字原文", "这份材料是图片。", "请打开原始截图核对内容。",
    )
    "E_JOB_BUSY" -> UiErrorPresentation(
        "已有任务正在处理", "新的核对请求尚未受理。", "请等待当前任务完成后重试。",
    )
    "E_SESSION_ENDED" -> UiErrorPresentation(
        "交易已结束", "历史材料和处理结果仍可查看。", "如需继续添加材料，请创建新的交易。",
    )
    "E_INVALID_ACTION" -> UiErrorPresentation(
        "无法记录此操作", "当前确认点不支持这次操作。", "请刷新确认点后重试。",
    )
    "E_PERMISSION_DENIED", "E_NO_PERMISSION" -> UiErrorPresentation(
        "需要系统授权", "当前尚未取得所需权限。", "请查看权限说明，也可以手动添加材料。",
    )
    else -> UiErrorPresentation(
        "操作暂时失败", "服务未能完成本次操作。", "请稍后重试；如反复失败，请保留原始材料。",
    )
}

fun EngineResult.Err.userFacingMessage(): String = userFacingError().message
