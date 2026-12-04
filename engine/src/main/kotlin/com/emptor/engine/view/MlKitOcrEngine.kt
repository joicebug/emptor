package com.emptor.engine.view

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import com.emptor.engine.store.EngineFailure
import com.emptor.engine.store.ErrorCode
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.Closeable
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * `IMAGE` 材料的 OCR：ML Kit 中文识别（捆绑模型，不依赖 GMS，国内机型可用）。
 *
 * 只认“行”，不认“段”：ML Kit 的 `Text.TextBlock` 常常把整块商品描述并成一段，按块切会让
 * 一整页只有一条 item，④ 的 quote 就粗到没法用；按 `Line` 切才对得上原文的每一行。
 *
 * 用完记得 `close()`——ML Kit 的 client 持有原生资源。
 */
class MlKitOcrEngine : OcrEngine, Closeable {

    private val recognizer: TextRecognizer by lazy {
        TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    }

    override suspend fun recognize(image: File): OcrResult {
        val bitmap: Bitmap = BitmapFactory.decodeFile(image.absolutePath)
            // 解不开 = 字节层面就不是有效图片：损坏、截断、空文件都落在这里。
            // 别报成「没配 OCR」——那是环境问题，这份文件换掉就好（审查 E05）。
            ?: throw EngineFailure(ErrorCode.IMAGE_BROKEN, "文件损坏或不是有效图片：${image.name}")
        val input = InputImage.fromBitmap(bitmap, 0)
        return suspendCancellableCoroutine { continuation ->
            recognizer.process(input)
                .addOnSuccessListener { text ->
                    val result = OcrResult(
                        width = bitmap.width,
                        height = bitmap.height,
                        lines = text.toLines(bitmap.width, bitmap.height),
                    )
                    bitmap.recycle()
                    continuation.resume(result)
                }
                .addOnFailureListener { error ->
                    bitmap.recycle()
                    continuation.resumeWithException(
                        EngineFailure(ErrorCode.OCR_UNAVAILABLE, "识别服务暂时不可用：${error.message}"),
                    )
                }
        }
    }

    override fun close() {
        recognizer.close()
    }

    private fun Text.toLines(width: Int, height: Int): List<OcrLine> {
        if (width <= 0 || height <= 0) return emptyList()
        val lines = mutableListOf<OcrLine>()
        for (block in textBlocks) {
            for (line in block.lines) {
                val content = line.text.trim()
                if (content.isEmpty()) continue
                lines += OcrLine(content, line.boundingBox.toBox(width, height))
            }
        }
        return lines
    }

    /** OCR 的框来自像素坐标，换成百分比；裁到 0–100 之内，避免 ML Kit 给出越界矩形。 */
    private fun Rect?.toBox(width: Int, height: Int): List<Double> {
        if (this == null) return listOf(0.0, 0.0, 100.0, 100.0)
        fun axis(pixel: Int, size: Int): Double = percent(pixel.coerceIn(0, size) * 100.0 / size)
        return listOf(
            axis(left, width),
            axis(top, height),
            axis(right, width),
            axis(bottom, height),
        )
    }
}