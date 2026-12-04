package com.emptor.app.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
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

/** Fullscreen original source. Decode visible strips, not a full long screenshot; zoom and pan share one canvas width. */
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
        Surface(Modifier.fillMaxSize(),color=EditPalette.Cream) {
            var zoom by rememberSaveable(image.imagePath){mutableFloatStateOf(1f)}
            Column(Modifier.fillMaxSize().systemBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal=8.dp),verticalAlignment=Alignment.CenterVertically) {
                    TextButton(onClick=onClose){Text("关闭")}
                    Text("原图",Modifier.weight(1f))
                    TextButton(onClick={zoom=boundedImageZoom(zoom,1f/1.5f)},enabled=zoom>1f){Text("缩小")}
                    TextButton(onClick={zoom=boundedImageZoom(zoom,1.5f)},enabled=zoom<4f){Text("放大")}
                }
                val dimensions=size
                if(dimensions==null) {
                    Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center) { Text(if(failed) "原图无法读取" else "正在打开原图…") }
                } else {
                    val (width,height)=dimensions
                    val slices=remember(height){imageSlices(height)}
                    val anchor=relativeImageRect(image.rect,width,height)
                    val initial=anchor?.let{((it.top*height).toInt()/1024).coerceIn(0,slices.lastIndex)}?:0
                    val list=rememberLazyListState(initialFirstVisibleItemIndex=initial)
                    val horizontal=rememberScrollState()
                    CalmMeta("${(zoom*100).toInt()}% · ${width} × ${height} · 双指缩放 / 滑动")
                    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().pointerInput(image.imagePath) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            do {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                if (event.changes.count { it.pressed } >= 2) {
                                    zoom = boundedImageZoom(zoom,event.calculateZoom())
                                    event.changes.forEach { it.consume() }
                                }
                            } while (event.changes.any { it.pressed })
                        }
                    }) {
                        val canvasWidth=maxWidth*zoom
                        val targetWidth=with(LocalDensity.current){canvasWidth.roundToPx().coerceAtMost(4096)}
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
                                    Box(Modifier.width(canvasWidth).height(tileHeight).background(EditPalette.Cream),contentAlignment=Alignment.Center) {
                                        val tile=bitmap
                                        if(tile!=null) Image(tile.asImageBitmap(),"原图第 ${index+1} 段",Modifier.fillMaxSize(),contentScale=ContentScale.FillBounds)
                                        else Text(if(complete) "此段无法读取" else "读取原图…")
                                        if(tile!=null && anchor!=null) Canvas(Modifier.matchParentSize()) {
                                            val y0=maxOf(anchor.top*height,slice.top.toFloat())
                                            val y1=minOf((anchor.top+anchor.height)*height,slice.bottom.toFloat())
                                            if(y1>y0) {
                                                val pos=Offset(anchor.left*this.size.width,(y0-slice.top)/(slice.bottom-slice.top)*this.size.height)
                                                val area=Size(anchor.width*this.size.width,(y1-y0)/(slice.bottom-slice.top)*this.size.height)
                                                drawRect(EditPalette.Coral.copy(alpha=.22f),pos,area)
                                                drawRect(EditPalette.Coral,pos,area,style=Stroke(2.dp.toPx()))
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
