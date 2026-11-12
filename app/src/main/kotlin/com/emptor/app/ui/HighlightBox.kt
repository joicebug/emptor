package com.emptor.app.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import java.io.File
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.emptor.app.ui.components.CardShape
import com.emptor.app.ui.components.ToneChip
import com.emptor.app.ui.theme.Mono
import com.emptor.engine.api.Anchor
import com.emptor.engine.api.AnchorImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** D 提供图片与百分比框，A 只渲染并定位，不做 OCR 或子串校验。 */
@Composable
fun HighlightBox(anchor: Anchor, state: DataState<AnchorImage>) {
    Column(
        modifier = Modifier.verticalScroll(rememberScrollState())
            .padding(start = 22.dp, end = 22.dp, top = 14.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Box(Modifier.size(6.dp).background(Mono.Pine, CircleShape))
            Text("回到原文", style = MaterialTheme.typography.labelMedium, color = Mono.Pine)
        }
        Text("看清依据出自哪里。", style = MaterialTheme.typography.headlineMedium, color = Mono.Black)

        // 引用卡：深松绿渐变，与详情页话术卡同一视觉语言。
        Box(Modifier.fillMaxWidth()) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .size(110.dp)
                    .background(
                        Brush.radialGradient(listOf(Mono.Mint.copy(alpha = .2f), Color.Transparent)),
                        CircleShape,
                    ),
            )
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(Brush.linearGradient(listOf(Mono.HeroTop, Mono.HeroBottom)), CardShape)
                    .padding(21.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("引用原文", style = MaterialTheme.typography.labelMedium, color = Mono.Mint)
                Text("“${anchor.quote}”", style = MaterialTheme.typography.titleLarge, color = Mono.White)
                Text("出自材料 ${anchor.materialId}", style = MaterialTheme.typography.bodySmall, color = Mono.Mint.copy(alpha = .85f))
            }
        }

        if (anchor.box == null) {
            // 仓库当前 Fixture 中 TEXT box=null；P1 最终规则仍由 D 裁决。
            ToneChip("文字材料 · 无图像坐标", Mono.Slate)
            Text("这条材料没有图像坐标，仅显示 D 返回的原文片段。", style = MaterialTheme.typography.bodyMedium, color = Mono.Muted)
            return
        }
        when (state.status) {
            UiStatus.LOADING -> Text("正在加载原文截图…", color = Mono.Muted)
            UiStatus.EMPTY -> Text("没有可定位的原始截图", color = Mono.Muted)
            UiStatus.ERROR -> Text(state.message ?: "无法获取原文截图", color = Mono.Muted)
            UiStatus.READY -> state.value?.let { HighlightedImage(it) }
        }
        Text(
            "圈注位置由 D 返回的百分比坐标绘制，前端不识别文字。",
            style = MaterialTheme.typography.bodySmall,
            color = Mono.Muted.copy(alpha = .8f),
        )
    }
}

@Composable
private fun HighlightedImage(image: AnchorImage) {
    val bitmapState by produceState<DataState<Bitmap>>(
        initialValue = DataState(),
        key1 = image.imagePath,
    ) {
        val bitmap = withContext(Dispatchers.IO) { decodePreview(image.imagePath) }
        value = if (bitmap == null) DataState(UiStatus.ERROR, message = "无法读取截图")
        else DataState(UiStatus.READY, bitmap)
    }
    when (bitmapState.status) {
        UiStatus.LOADING -> Text("正在解码截图…", color = Mono.Muted)
        UiStatus.ERROR -> Text(bitmapState.message ?: "截图载入失败", color = Mono.Muted)
        UiStatus.EMPTY -> Text("没有截图", color = Mono.Muted)
        UiStatus.READY -> {
            val bitmap = bitmapState.value ?: return
            Box(
                Modifier.fillMaxWidth()
                    .aspectRatio(bitmap.width.toFloat() / bitmap.height)
                    .clip(CardShape),
            ) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = "材料原始截图",
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier.matchParentSize(),
                )
                Canvas(modifier = Modifier.matchParentSize()) {
                    val box = image.rect
                    if (box.size == 4) {
                        val origin = Offset(size.width * box[0].toFloat() / 100f, size.height * box[1].toFloat() / 100f)
                        val dimensions = Size(
                            size.width * (box[2] - box[0]).toFloat() / 100f,
                            size.height * (box[3] - box[1]).toFloat() / 100f,
                        )
                        // 松绿圈注：柔和底色 + 描边，替代原来的黑色硬框。
                        drawRect(color = Mono.Pine.copy(alpha = .14f), topLeft = origin, size = dimensions)
                        drawRoundRect(
                            color = Mono.Pine,
                            topLeft = origin,
                            size = dimensions,
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(10.dp.toPx(), 10.dp.toPx()),
                            style = Stroke(width = 2.5.dp.toPx()),
                        )
                    }
                }
            }
        }
    }
}

// Keep only a few resized previews in memory. Returning to an anchor should not
// decode the same screenshot again; LRU bounds memory use on lower-end phones.
private val bitmapCache = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
    override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
}

private fun decodePreview(path: String): Bitmap? {
    // All calls happen in Dispatchers.IO, never on the Compose UI thread.
    val file = File(path)
    val key = "$path:${file.lastModified()}:${file.length()}"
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
