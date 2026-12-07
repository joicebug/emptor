package com.emptor.app.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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

internal fun longImageAnchorScroll(top: Float, max: Int): Int =
    (top.coerceIn(0f, 1f) * max.coerceAtLeast(0)).toInt().coerceIn(0, max.coerceAtLeast(0))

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
        UiStatus.READY -> state.value?.let { image ->
            var expanded by remember(image.imagePath) { mutableStateOf(false) }
            Column {
                OriginalImage(image)
                TextButton(onClick={expanded=true}) { Text("放大查看原图") }
            }
            if(expanded) FullImageViewer(image) { expanded=false }
        }
    }
}

@Composable
private fun OriginalImage(image: AnchorImage) {
    var bitmapState by remember(image.imagePath) {
        mutableStateOf(DataState<LoadedImage>())
    }
    LaunchedEffect(image.imagePath) {
        val bitmap = withContext(Dispatchers.IO) { decodeImage(image.imagePath) }
        bitmapState = if (bitmap == null) DataState(UiStatus.ERROR, message = "无法读取截图")
        else DataState(UiStatus.READY, bitmap)
    }
    val loaded = bitmapState.value
    if (loaded == null) {
        Text(bitmapState.message ?: "正在解码截图…", color = EditPalette.Subtext)
        return
    }
    val bitmap = loaded.bitmap
    val aspect = loaded.originalWidth.toFloat() / loaded.originalHeight
    val rect = relativeImageRect(image.rect, loaded.originalWidth, loaded.originalHeight)
    if (loaded.originalHeight.toFloat() / loaded.originalWidth > 3f) {
        val scroll = rememberScrollState()
        LaunchedEffect(image.imagePath, rect) {
            if (rect != null) {
                val max = snapshotFlow { scroll.maxValue }.first { it != Int.MAX_VALUE }
                scroll.scrollTo(longImageAnchorScroll(rect.top, max))
            }
        }
        Column(Modifier.fillMaxWidth().heightIn(max = 360.dp).verticalScroll(scroll)) {
            HighlightedImage(bitmap, rect, aspect)
        }
    } else HighlightedImage(bitmap, rect, aspect)
}

@Composable
private fun HighlightedImage(bitmap: Bitmap, rect: RelativeImageRect?, aspect: Float) {
    Box(
        Modifier.fillMaxWidth().aspectRatio(aspect)
            .clip(EditRound).background(EditPalette.Cream),
    ) {
        Image(
            bitmap.asImageBitmap(),
            contentDescription = "材料原始截图",
            modifier = Modifier.matchParentSize(),
            contentScale = ContentScale.FillBounds,
        )
        if (rect != null) {
            Canvas(Modifier.matchParentSize()) {
                val left = size.width * rect.left
                val top = size.height * rect.top
                val width = size.width * rect.width
                val height = size.height * rect.height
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

private data class LoadedImage(val bitmap: Bitmap, val originalWidth: Int, val originalHeight: Int)

private fun decodeImage(path: String, maxSide: Int = 2048): LoadedImage? {
    val file = File(path)
    val key = path + ":" + file.lastModified() + ":" + file.length() + ":" + maxSide
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    bitmapCache.get(key)?.takeUnless { it.isRecycled }?.let {
        return LoadedImage(it, bounds.outWidth, bounds.outHeight)
    }
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxSide) sample *= 2
    val preview = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
    preview?.takeIf { it.byteCount <= bitmapCache.maxSize() }?.let { bitmapCache.put(key, it) }
    return preview?.let { LoadedImage(it, bounds.outWidth, bounds.outHeight) }
}

/** A bounded, aspect-preserving preview; long screenshots never force a tall list item. */
@Composable
fun MaterialThumbnail(state: DataState<AnchorImage>, modifier: Modifier = Modifier) {
    val path = state.value?.imagePath
    var preview by remember(path) { mutableStateOf<LoadedImage?>(null) }
    var failed by remember(path) { mutableStateOf(false) }
    LaunchedEffect(path) {
        if (path != null) {
            preview = withContext(Dispatchers.IO) { decodeImage(path, 512) }
            failed = preview == null
        }
    }
    Box(modifier.clip(EditRound).background(EditPalette.Cream), contentAlignment = androidx.compose.ui.Alignment.Center) {
        val image = preview
        if (image != null) Image(image.bitmap.asImageBitmap(), "材料缩略图", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        else Text(when {
            failed || state.status == UiStatus.ERROR -> "图片无法预览"
            state.status == UiStatus.LOADING || path != null -> "读取图片…"
            else -> "暂无图片"
        }, color = EditPalette.Subtext)
    }
}
