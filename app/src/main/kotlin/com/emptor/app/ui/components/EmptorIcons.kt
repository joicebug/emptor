package com.emptor.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.emptor.app.ui.theme.Mono
import kotlin.math.*

internal enum class Mark { Menu, Plus, Search, Gear, Mic, Stop, Send, Back, Next, Down, Folder, Order, Shield, Scan, More }

@Composable
internal fun ToolIcon(mark: Mark, label: String, click: () -> Unit) {
    IconButton(onClick = click, modifier = Modifier.semantics { contentDescription = label }) { LineIcon(mark) }
}

@Composable
internal fun LineIcon(mark: Mark, color: Color = Mono.Pine, modifier: Modifier = Modifier) {
    Canvas(modifier.size(22.dp)) {
        val k = size.width / 24f
        val w = 1.75.dp.toPx() / k
        val stroke = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun line(x: Int, y: Int, a: Int, b: Int) =
            drawLine(color, Offset(x.toFloat(), y.toFloat()), Offset(a.toFloat(), b.toFloat()), w, StrokeCap.Round)
        scale(k, k, Offset.Zero) {
            when (mark) {
                Mark.Menu -> { line(3,5,21,5); line(3,12,17,12); line(3,19,13,19) }
                Mark.Plus -> { line(3,12,21,12); line(12,3,12,21) }
                Mark.Search -> { drawCircle(color,7f,Offset(10f,10f),style=stroke); line(15,15,21,21) }
                Mark.Stop -> drawRoundRect(color,Offset(5f,5f),Size(14f,14f),CornerRadius(3f))
                Mark.Mic -> {
                    drawRoundRect(color,Offset(9f,2f),Size(6f,13f),CornerRadius(3f),style=stroke)
                    drawArc(color,0f,180f,false,Offset(5f,5f),Size(14f,14f),style=stroke)
                    line(12,19,12,22)
                }
                Mark.Send -> { line(12,4,12,20); line(5,11,12,4); line(12,4,19,11) }
                Mark.Back -> { line(4,12,21,12); line(11,5,4,12); line(4,12,11,19) }
                Mark.Next -> { line(9,6,15,12); line(15,12,9,18) }
                Mark.Down -> rotate(180f,Offset(12f,12f)) { line(12,4,12,20); line(5,11,12,4); line(12,4,19,11) }
                Mark.Folder -> {
                    drawPath(Path().apply {
                        moveTo(2f,6f); lineTo(2f,18f); quadraticTo(2f,20f,4f,20f)
                        lineTo(20f,20f); quadraticTo(22f,20f,22f,18f)
                        lineTo(22f,9f); quadraticTo(22f,7f,20f,7f)
                        lineTo(12f,7f); lineTo(9f,4f); lineTo(4f,4f); quadraticTo(2f,4f,2f,6f)
                    },color,style=stroke)
                    line(3,10,21,10)
                }
                Mark.Order -> {
                    drawRoundRect(color,Offset(4f,2f),Size(16f,20f),CornerRadius(3f),style=stroke)
                    line(8,8,16,8); line(8,14,11,17); line(11,17,16,12)
                }
                Mark.Shield -> {
                    drawPath(Path().apply {
                        moveTo(12f,2f); lineTo(21f,6f); cubicTo(21f,14f,19f,19f,12f,22f)
                        cubicTo(5f,19f,3f,14f,3f,6f); close()
                    },color,style=stroke)
                    line(8,12,11,15); line(11,15,16,10)
                }
                Mark.Scan -> {
                    repeat(4) { rotate(it*90f,Offset(12f,12f)) { line(3,8,3,3); line(3,3,8,3) } }
                    line(5,12,19,12)
                }
                Mark.More -> repeat(3) { drawCircle(color,1.6f,Offset(5f+7*it,12f)) }
                Mark.Gear -> {
                    drawCircle(color,3.4f,Offset(12f,12f),style=stroke)
                    drawPath(Path().apply {
                        repeat(32) { i ->
                            val r = if (i%4 < 2) 10f else 8f
                            val a = (i-.5)*PI/16
                            val x = 12+r*cos(a).toFloat()
                            val y = 12+r*sin(a).toFloat()
                            if (i==0) moveTo(x,y) else lineTo(x,y)
                        }
                        close()
                    },color,style=stroke)
                }
            }
        }
    }
}

private val screenshotName = Regex("""(?i)(?<![a-z0-9])[0-9a-f]{12,}\.(?:png|jpe?g|webp)(?![a-z0-9])""")
internal fun displayMaterialText(value: String) = screenshotName.replace(value, "截图材料")
