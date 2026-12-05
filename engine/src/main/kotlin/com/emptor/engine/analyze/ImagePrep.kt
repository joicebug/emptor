package com.emptor.engine.analyze

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.emptor.engine.store.Material
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * 图片材料发给模型前的取舍与压缩。
 *
 * 为什么发原图：图片的 View 是 OCR 文本，「7天无理由退货」会被切成 `7`/`天`/`7天无理由`/`退货`，
 * 模型看到孤立的 `7` 就抽成金额。原图能让模型自己判断版面，OCR 的错字（環疵/優憲/藏牙）也一并消失。
 *
 * 为什么压：3200×2136 的截图常见 3–6 MB，base64 后 4–8 MB，逼近单图上限；
 * 长边 1600 px + JPEG 85 后通常 150–400 KB，商品名、价格、按钮仍清晰可读。
 *
 * 为什么不全都发：[shouldSend] 只对商品页或已生成遮盖副本的图片放行——聊天页最可能含
 * 姓名、电话、地址，这批先不发原图。
 */
object ImagePrep {

    /** 长边上限。3200 宽的平板截图正好减半。 */
    const val MAX_EDGE = 1600

    /** JPEG 初始质量；超过 [MAX_BYTES] 会继续降。 */
    const val QUALITY = 85

    /** 压缩后仍超过这个字节数就降一档；降到底还超就放弃，回落到纯文本。 */
    const val MAX_BYTES = 4 * 1024 * 1024

    const val PAGE_PRODUCT = "PRODUCT"
    const val KIND_IMAGE = "IMAGE"

    /**
     * 这份材料该不该带图。
     *
     * 优先级：已有遮盖副本（最安全，文字与图都遮过） > 商品页原图（演示主场景） > 不发。
     */
    fun shouldSend(material: Material): Boolean = when {
        material.sourceKind != KIND_IMAGE -> false
        material.masked == 1 && !material.maskedPath.isNullOrBlank() -> true
        material.pageKind == PAGE_PRODUCT -> true
        else -> false
    }

    /** [material] 对应要发的文件；[materialsDir] 是 App 私有材料根目录。 */
    fun sourceOf(materialsDir: File, material: Material): File? {
        if (!shouldSend(material)) return null
        val relative = if (material.masked == 1 && !material.maskedPath.isNullOrBlank()) {
            material.maskedPath
        } else {
            material.rawPath
        }
        return File(materialsDir, relative).takeIf { it.isFile }
    }

    /**
     * 读图 → 按长边缩放 → JPEG。任何一步失败返回 null，调用方回落到纯文本，不阻断分析。
     */
    fun encode(file: File): ByteArray? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null

        val longest = maxOf(bounds.outWidth, bounds.outHeight)
        val options = BitmapFactory.Options().apply {
            inSampleSize = if (longest <= MAX_EDGE) 1 else (longest / MAX_EDGE).coerceAtLeast(1)
        }
        val bitmap = BitmapFactory.decodeFile(file.absolutePath, options) ?: return@runCatching null

        try {
            var quality = QUALITY
            var bytes = toJpeg(bitmap, quality)
            while (bytes.size > MAX_BYTES && quality > 55) {
                quality -= 15
                bytes = toJpeg(bitmap, quality)
            }
            bytes.takeIf { it.size <= MAX_BYTES }
        } finally {
            bitmap.recycle()
        }
    }.getOrNull()

    private fun toJpeg(bitmap: Bitmap, quality: Int): ByteArray =
        ByteArrayOutputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
            out.toByteArray()
        }
}