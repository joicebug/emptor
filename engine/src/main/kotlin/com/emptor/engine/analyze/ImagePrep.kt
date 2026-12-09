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
 * 为什么不全都发：2026-12-06 队长决定「先不做过滤，保证功能正常」，所以有图的材料都发——
 * 含姓名、电话、地址的聊天截图也会原样出站。2026-12-09 起把「发不发原图」收成一个显式入参：
 * 遮盖开启（[allowRawImages] 为 false）时只送文本，等图片遮盖做出来再放开；测试期 masker 关着，
 * 行为与之前一致。
 */
object ImagePrep {

    /** 长边上限。3200 宽的平板截图正好减半。 */
    const val MAX_EDGE = 1600

    /**
     * 会话级一次送多张时的长边上限（P84）。
     *
     * 一次带 4–8 张图，1600 px 会让 payload 迅速膨胀；1024 px 仍能读清商品名、价格与按钮，
     * 但单张通常压到 80–200 KB。单材料路径仍用 [MAX_EDGE]，避免既有链路行为突变。
     */
    const val MAX_EDGE_BATCH = 1024

    /** JPEG 初始质量；超过 [MAX_BYTES] 会继续降。 */
    const val QUALITY = 85

    /** 压缩后仍超过这个字节数就降一档；降到底还超就放弃，回落到纯文本。 */
    const val MAX_BYTES = 4 * 1024 * 1024

    const val PAGE_PRODUCT = "PRODUCT"
    const val KIND_IMAGE = "IMAGE"

    /** 读屏材料：本体是 json，但采集时可能同时存了一张屏幕截图。 */
    const val KIND_A11Y_TREE = "A11Y_TREE"

    /**
     * 这份材料「本来有没有图」——与「这一轮允不允许发」分开。
     *
     * TEXT 没有图，不算缺图；IMAGE 本体就是图；A11Y_TREE 只在采集时存了截图才算有图。
     */
    fun hasImage(material: Material): Boolean = when (material.sourceKind) {
        KIND_IMAGE -> true
        KIND_A11Y_TREE -> !material.screenshotPath.isNullOrBlank()
        else -> false
    }

    /**
     * 这一轮这张图怎么处理。
     *
     * - [ImagePlan.SEND]：允许出站，交给 [sourceOf] 找文件；
     * - [ImagePlan.SUPPRESSED]：有图，但遮盖未实现/本轮不允许发原图，只送文本；
     * - [ImagePlan.NONE]：这份材料本来就没图，不进「缺图」统计。
     *
     * [ImagePlan.MISSING] 不由本函数返回：调用方在 SEND 但 [sourceOf] 取不到文件（或解码失败）时补上。
     */
    enum class ImagePlan { SEND, SUPPRESSED, MISSING, NONE }

    fun plan(material: Material, allowRawImages: Boolean): ImagePlan = when {
        !hasImage(material) -> ImagePlan.NONE
        !allowRawImages -> ImagePlan.SUPPRESSED
        else -> ImagePlan.SEND
    }

    /**
     * 这份材料该不该带图。
     *
     * `IMAGE` 本体是图，`A11Y_TREE` 带截图也发（B 的 extract v1.11）。
     * [allowRawImages] 由调用方按遮盖状态传入：masker 开启时为 false。
     */
    fun shouldSend(material: Material, allowRawImages: Boolean): Boolean =
        plan(material, allowRawImages) == ImagePlan.SEND

    /**
     * [material] 对应要发的文件；[materialsDir] 是 App 私有材料根目录。
     *
     * 只返回原始图/读屏截图。**不再返回 `maskedPath`**：A11Y 的遮盖副本是
     * `<id>.masked.view.json`，不是图片，当图发出去会让 `BitmapFactory` 解码失败并静默丢图。
     */
    fun sourceOf(materialsDir: File, material: Material, allowRawImages: Boolean): File? {
        if (!shouldSend(material, allowRawImages)) return null
        val relative = when (material.sourceKind) {
            KIND_A11Y_TREE -> material.screenshotPath
            KIND_IMAGE -> material.rawPath
            else -> null
        } ?: return null
        return File(materialsDir, relative).takeIf { it.isFile }
    }

    /**
     * 读图 → 按长边缩放 → JPEG。任何一步失败返回 null，调用方回落到纯文本，不阻断分析。
     */
    fun encode(file: File): ByteArray? = encode(file, MAX_EDGE)

    /** 会话批量出站用的压缩：长边 [MAX_EDGE_BATCH]，其余口径与 [encode] 一致。 */
    fun encodeForBatch(file: File): ByteArray? = encode(file, MAX_EDGE_BATCH)

    private fun encode(file: File, maxEdge: Int): ByteArray? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null

        val longest = maxOf(bounds.outWidth, bounds.outHeight)
        val options = BitmapFactory.Options().apply {
            inSampleSize = if (longest <= maxEdge) 1 else (longest / maxEdge).coerceAtLeast(1)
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