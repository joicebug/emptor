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
 * 含姓名、电话、地址的聊天截图也会原样出站。这条要跟《项目约定》的遮盖条款一起裁决，
 * 现在的取舍是先用起来；真要收紧，把 [shouldSend] 改回按 [PAGE_PRODUCT] 或 `masked == 1` 放行即可。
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
     * 这份材料该不该带图。
     *
     * 2026-12-06 起「有图就发」：`IMAGE` 本体是图，`A11Y_TREE` 带截图也发（B 的 extract v1.15）。
     * 发哪一张见 [sourceOf]——已遮盖优先，其次读屏截图，最后才是原图。
     */
    fun shouldSend(material: Material): Boolean = when (material.sourceKind) {
        KIND_IMAGE -> true
        KIND_A11Y_TREE -> !material.screenshotPath.isNullOrBlank()
        else -> false
    }

    /** [material] 对应要发的文件；[materialsDir] 是 App 私有材料根目录。 */
    fun sourceOf(materialsDir: File, material: Material): File? {
        if (!shouldSend(material)) return null
        val relative = when {
            material.masked == 1 && !material.maskedPath.isNullOrBlank() -> material.maskedPath
            material.sourceKind == KIND_A11Y_TREE -> material.screenshotPath
            else -> material.rawPath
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