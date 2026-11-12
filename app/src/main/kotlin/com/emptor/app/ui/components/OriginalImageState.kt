package com.emptor.app.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.emptor.app.ui.DataState
import com.emptor.app.ui.UiStatus
import com.emptor.engine.api.AnchorImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Stateless shared image renderer. Decision and Materials pass only a D-supplied
 * image result; this component does not request data or know feature navigation.
 */
@Composable
fun OriginalImageState(state: DataState<AnchorImage>) {
    when (state.status) {
        UiStatus.LOADING -> CalmNote("正在读取原图", "正在打开这份材料，请稍候。")
        UiStatus.EMPTY -> CalmNote("没有可用原图", state.message ?: "这里没有图片材料。")
        UiStatus.ERROR -> CalmNote("原图暂不可用", state.message ?: "请稍后重试。")
        UiStatus.READY -> state.value?.let { OriginalImage(it) }
    }
}

@Composable
private fun OriginalImage(image: AnchorImage) {
    val bitmapState by produceState<DataState<Bitmap>>(
        initialValue = DataState(), key1 = image.imagePath,
    ) {
        val bitmap = withContext(Dispatchers.IO) { decodeImage(image.imagePath) }
        value = if (bitmap == null) DataState(UiStatus.ERROR, message = "无法读取截图")
        else DataState(UiStatus.READY, bitmap)
    }
    val bitmap = bitmapState.value
    if (bitmap == null) {
        Text(bitmapState.message ?: "正在解码截图…", color = EditPalette.Subtext)
        return
    }
    Box(
        Modifier.fillMaxWidth().aspectRatio(bitmap.width.toFloat() / bitmap.height)
            .clip(EditRound).background(EditPalette.Cream),
    ) {
        Image(
            bitmap.asImageBitmap(),
            contentDescription = "材料原始截图",
            modifier = Modifier.matchParentSize(),
            contentScale = ContentScale.FillBounds,
        )
        val rect = image.rect
        if (rect != null && rect.size == 4) {
            Canvas(Modifier.matchParentSize()) {
                val left = size.width * rect[0].toFloat() / 100f
                val top = size.height * rect[1].toFloat() / 100f
                val width = size.width * (rect[2] - rect[0]).toFloat() / 100f
                val height = size.height * (rect[3] - rect[1]).toFloat() / 100f
                if (width > 0f && height > 0f) {
                    drawRect(
                        EditPalette.Coral.copy(alpha = .22f),
                        topLeft = Offset(left, top), size = Size(width, height),
                    )
                    drawRoundRect(
                        EditPalette.Coral, topLeft = Offset(left, top),
                        size = Size(width, height),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(7.dp.toPx()),
                        style = Stroke(3.dp.toPx()),
                    )
                }
            }
        }
    }
}

// A single 16MB LRU is shared by both screens; all decoding happens on Dispatchers.IO.
private val bitmapCache = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
    override fun sizeOf(key: String, value: Bitmap) = value.byteCount
}

private fun decodeImage(path: String): Bitmap? {
    val file = File(path)
    val key = path + ":" + file.lastModified() + ":" + file.length()
    bitmapCache.get(key)?.takeUnless { it.isRecycled }?.let { return it }
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 2048) sample *= 2
    val preview = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
    preview?.takeIf { it.byteCount <= bitmapCache.maxSize() }?.let { bitmapCache.put(key, it) }
    return preview
}
