package com.emptor.app.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.emptor.app.ui.theme.Mono
import com.emptor.engine.api.AnchorImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class ImageSlice(val top:Int,val bottom:Int)
internal fun imageSlices(height:Int, maxHeight:Int = 1024): List<ImageSlice> {
    if(height<=0 || maxHeight<=0) return emptyList()
    return (0 until height step maxHeight).map { ImageSlice(it, minOf(it+maxHeight,height)) }
}
internal fun regionSample(width:Int,targetWidth:Int):Int {
    var sample=1
    while(width/sample>maxOf(1,targetWidth) && sample<16384) sample*=2
    return sample
}

internal fun boundedImageZoom(current: Float, factor: Float): Float =
    if (!factor.isFinite() || factor <= 0f) current.coerceIn(1f,4f) else (current * factor).coerceIn(1f,4f)

/** Fullscreen original source. Decode visible strips, auto-zoom smoothly to bbox anchor, and show local provenance badge. */
@Composable
internal fun FullImageViewer(image:AnchorImage,onClose:()->Unit) {
    var size by remember(image.imagePath){mutableStateOf<Pair<Int,Int>?>(null)}
    var failed by remember(image.imagePath){mutableStateOf(false)}
    LaunchedEffect(image.imagePath) {
        size=withContext(Dispatchers.IO) {
            val opts=BitmapFactory.Options().apply{inJustDecodeBounds=true}
            BitmapFactory.decodeFile(image.imagePath,opts)
            if(opts.outWidth>0&&opts.outHeight>0) opts.outWidth to opts.outHeight else null
        }
        failed=size==null
    }
    Dialog(onDismissRequest=onClose,properties=DialogProperties(usePlatformDefaultWidth=false)) {
        Surface(Modifier.fillMaxSize(),color=Mono.Paper) {
            var targetZoom by rememberSaveable(image.imagePath){mutableFloatStateOf(1f)}
            val zoom by animateFloatAsState(targetValue = targetZoom, animationSpec = tween(360), label = "bbox-zoom")
            Column(Modifier.fillMaxSize().systemBarsPadding()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    GlassCircleIcon(Mark.Back, "关闭原图", Mono.Black, size = 38.dp, click = onClose)
                    Column(Modifier.weight(1f)) {
                        Text("本机实采原图", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Mono.Black)
                        Text(
                            if (image.rect != null) "已定位到出处区域 · 仅存本机" else "原始截图 · 仅存本机",
                            fontSize = 11.sp,
                            color = Mono.Muted,
                        )
                    }
                    Box(
                        Modifier
                            .clip(CircleShape)
                            .background(Mono.StatusOkBg)
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                    ) {
                        Text(
                            if (image.rect != null) "原图锚定" else "本机留存",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Mono.StatusOkFg,
                        )
                    }
                    TextButton(onClick={targetZoom=boundedImageZoom(targetZoom,1f/1.5f)},enabled=targetZoom>1f){Text("缩小", color = Mono.Black)}
                    TextButton(onClick={targetZoom=boundedImageZoom(targetZoom,1.5f)},enabled=targetZoom<4f){Text("放大", color = Mono.Black)}
                }
                val dimensions=size
                if(dimensions==null) {
                    Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center) { Text(if(failed) "原图无法读取" else "正在打开原图…", color = Mono.Muted) }
                } else {
                    val (width,height)=dimensions
                    val slices=remember(height){imageSlices(height)}
                    val anchor=relativeImageRect(image.rect,width,height)
                    val initial=anchor?.let{((it.top*height).toInt()/1024).coerceIn(0,slices.lastIndex)}?:0
                    val list=rememberLazyListState(initialFirstVisibleItemIndex=initial)
                    val horizontal=rememberScrollState()
                    val density = LocalDensity.current
                    LaunchedEffect(image.imagePath, anchor) {
                        if (anchor != null) {
                            targetZoom = 1.65f
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CalmMeta(if (anchor != null) "已自动缩放聚焦到引文区域 · 可双指缩放" else "双指放大 · 滑动查看")
                        if (anchor != null) {
                            TextButton(onClick = { targetZoom = if (targetZoom > 1.2f) 1f else 1.65f }) {
                                Text(if (targetZoom > 1.2f) "查看全图" else "聚焦引文", fontSize = 12.sp, color = Mono.StatusOkFg)
                            }
                        }
                    }
                    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().pointerInput(image.imagePath) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            do {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                if (event.changes.count { it.pressed } >= 2) {
                                    targetZoom = boundedImageZoom(targetZoom,event.calculateZoom())
                                    event.changes.forEach { it.consume() }
                                }
                            } while (event.changes.any { it.pressed })
                        }
                    }) {
                        val canvasWidth=maxWidth*zoom
                        val targetWidth=with(density){canvasWidth.roundToPx().coerceAtMost(4096)}
                        LaunchedEffect(anchor, maxWidth, targetZoom) {
                            if (anchor != null && targetZoom > 1.2f) {
                                val centerRatio = (anchor.left + anchor.width / 2f).coerceIn(0f, 1f)
                                val viewportPx = with(density) { maxWidth.toPx() }
                                val totalPx = viewportPx * targetZoom
                                val scrollTarget = (centerRatio * totalPx - viewportPx / 2f).toInt().coerceAtLeast(0)
                                horizontal.animateScrollTo(scrollTarget)
                            }
                        }
                        Box(Modifier.fillMaxSize().horizontalScroll(horizontal)) {
                            LazyColumn(Modifier.width(canvasWidth).fillMaxHeight(),state=list) {
                                items(slices.size,key={slices[it].top}) { index ->
                                    val slice=slices[index]
                                    val sample=regionSample(width,targetWidth)
                                    var bitmap by remember(image.imagePath,slice,sample){mutableStateOf<Bitmap?>(null)}
                                    var complete by remember(image.imagePath,slice,sample){mutableStateOf(false)}
                                    LaunchedEffect(image.imagePath,slice,sample) {
                                        bitmap=withContext(Dispatchers.IO){
                                            runCatching {
                                                @Suppress("DEPRECATION")
                                                val decoder=BitmapRegionDecoder.newInstance(image.imagePath,false) ?: error("unreadable")
                                                try { decoder.decodeRegion(Rect(0,slice.top,width,slice.bottom),
                                                    BitmapFactory.Options().apply{inSampleSize=sample}) }
                                                finally { decoder.recycle() }
                                            }.getOrNull()
                                        }
                                        complete=true
                                    }
                                    val tileHeight=canvasWidth*((slice.bottom-slice.top).toFloat()/width)
                                    Box(Modifier.width(canvasWidth).height(tileHeight).background(Mono.Slot),contentAlignment=Alignment.Center) {
                                        val tile=bitmap
                                        if(tile!=null) Image(tile.asImageBitmap(),"原图第 ${index+1} 段",Modifier.fillMaxSize(),contentScale=ContentScale.FillBounds)
                                        else Text(if(complete) "此段无法读取" else "读取原图…", color = Mono.Muted)
                                        if(tile!=null && anchor!=null) {
                                            val y0 = maxOf(anchor.top * height, slice.top.toFloat())
                                            val y1 = minOf((anchor.top + anchor.height) * height, slice.bottom.toFloat())
                                            if (y1 > y0) {
                                                Canvas(Modifier.matchParentSize()) {
                                                    val pos = Offset(anchor.left * this.size.width, (y0 - slice.top) / (slice.bottom - slice.top) * this.size.height)
                                                    val area = Size(anchor.width * this.size.width, (y1 - y0) / (slice.bottom - slice.top) * this.size.height)
                                                    val cr = CornerRadius(7.dp.toPx(), 7.dp.toPx())
                                                    // 双环高对比高亮框（外白边 + 鲜明陶土橙红内框），深浅底色都能一眼看清
                                                    drawRoundRect(Mono.Clay.copy(alpha = 0.16f), pos, area, cr)
                                                    drawRoundRect(Mono.White.copy(alpha = 0.92f), pos, area, cr, style = Stroke(5.dp.toPx()))
                                                    drawRoundRect(Mono.Clay, pos, area, cr, style = Stroke(2.6.dp.toPx()))
                                                }
                                                if (anchor.top * height >= slice.top && anchor.top * height <= slice.bottom) {
                                                    val tagX = (anchor.left * canvasWidth.value).dp
                                                    val localY = ((y0 - slice.top) / (slice.bottom - slice.top)) * tileHeight.value
                                                    Box(
                                                        Modifier
                                                            .align(Alignment.TopStart)
                                                            .offset(
                                                                x = tagX.coerceAtLeast(4.dp),
                                                                y = (localY - 22f).coerceAtLeast(4f).dp,
                                                            )
                                                            .clip(CircleShape)
                                                            .background(Mono.Clay)
                                                            .padding(horizontal = 7.dp, vertical = 2.dp),
                                                    ) {
                                                        Text("AI 提取位置", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = Mono.White)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
