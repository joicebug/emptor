package com.emptor.engine.view

import java.io.File

/** OCR 认出的一行字：`box` 是百分比坐标，和 ViewItem 同一套口径。 */
data class OcrLine(val text: String, val box: List<Double>)

/** 一次 OCR 的结果；宽高是原图像素尺寸，`ViewDoc.width/height` 直接用它。 */
data class OcrResult(val width: Int, val height: Int, val lines: List<OcrLine>)

/**
 * 图片材料取文字的唯一出口。
 *
 * 抽成接口有两个原因：
 * 1. 真实现（ML Kit）只能在 Android 运行时跑，**纯 JVM 单测跑不了**；单测注入假实现，
 *    View 的组装逻辑照样能覆盖到。
 * 2. 以后换成别的 OCR（或云端）时，② 的其余部分不用动。
 */
fun interface OcrEngine {
    suspend fun recognize(image: File): OcrResult
}