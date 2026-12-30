package com.emptor.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.emptor.app.R

/** Small custom vector family; all shapes use the same optical stroke weight. */
@Composable
internal fun StudioGlyph(kind: String, modifier: Modifier = Modifier.size(22.dp), tint: Color = EditPalette.Forest) {
    Canvas(modifier.clearAndSetSemantics {}) {
        val u = size.minDimension / 24f
        val style = Stroke(1.65f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun line(x: Float, y: Float, a: Float, b: Float) =
            drawLine(tint, Offset(x*u,y*u),Offset(a*u,b*u),style.width,StrokeCap.Round)
        fun rect(x: Float,y: Float,w: Float,h: Float,r: Float=2f) =
            drawRoundRect(tint,Offset(x*u,y*u),Size(w*u,h*u),CornerRadius(r*u),style=style)
        fun circle(x: Float,y: Float,r: Float) = drawCircle(tint,r*u,Offset(x*u,y*u),style=style)
        fun path(vararg coords: Pair<Float,Float>, closed: Boolean=false) {
            val p=Path().apply {
                moveTo(coords.first().first*u,coords.first().second*u)
                coords.drop(1).forEach { lineTo(it.first*u,it.second*u) }
                if (closed) close()
            }
            drawPath(p,tint,style=style)
        }
        when(kind) {
            "▤" -> { rect(5f,3f,14f,18f); line(8f,8f,16f,8f);line(8f,12f,16f,12f);line(8f,16f,13f,16f) }
            "▧" -> { rect(3f,5f,18f,15f);circle(8f,10f,1.4f);path(4f to 18f,10f to 12f,14f to 16f,17f to 13f,20f to 16f) }
            "◇" -> { path(12f to 3f,20f to 6f,19f to 14f,16f to 18f,12f to 21f,8f to 18f,5f to 14f,4f to 6f,closed=true);path(8f to 12f,11f to 15f,16f to 9f) }
            "◎" -> { circle(12f,12f,4f);path(3f to 8f,3f to 3f,8f to 3f);path(16f to 3f,21f to 3f,21f to 8f);path(21f to 16f,21f to 21f,16f to 21f);path(8f to 21f,3f to 21f,3f to 16f) }
            "⚙" -> { line(5f,6f,19f,6f);line(5f,12f,19f,12f);line(5f,18f,19f,18f);listOf(9f to 6f,15f to 12f,10f to 18f).forEach { (x,y)->drawCircle(Color.White,2.4f*u,Offset(x*u,y*u));circle(x,y,2.4f) } }
            "ⓘ" -> { circle(12f,12f,9f);line(12f,11f,12f,16f);drawCircle(tint,1f*u,Offset(12f*u,7.5f*u)) }
            "✓" -> { circle(12f,12f,9f);path(7.5f to 12f,10.5f to 15f,16.5f to 9f) }
            "+" -> { line(12f,5f,12f,19f);line(5f,12f,19f,12f) }
            "≡" -> { line(5f,6f,19f,6f);line(5f,12f,19f,12f);line(5f,18f,14f,18f) }
            "✎" -> { path(5f to 16f,16f to 5f,19f to 8f,8f to 19f,4f to 20f,closed=true);line(14f,7f,17f,10f) }
            "refresh" -> { drawArc(tint,-40f,305f,false,Offset(4f*u,4f*u),Size(16f*u,16f*u),style=style);path(15f to 3f,20f to 4f,19f to 9f) }
            "chevron" -> path(9f to 6f,15f to 12f,9f to 18f)
            "dialog" -> { rect(3f,4f,18f,13f); path(5f to 17f,5f to 21f,10f to 17f); line(7f,9f,17f,9f); line(7f,12f,14f,12f) }
            "back" -> path(14f to 5f,7f to 12f,14f to 19f)
            else -> path(7f to 17f,17f to 7f,17f to 15f)
        }
    }
}

internal val studioIconKeys = setOf("▤","▧","◇","◎","⚙","ⓘ","✓","+","≡","✎","↗","dialog")

@Composable
internal fun RefreshIcon(onRefresh: () -> Unit) {
    IconButton(onClick=onRefresh, modifier=Modifier.size(48.dp).semantics { contentDescription="刷新当前页面" }) {
        StudioGlyph("refresh")
    }
}

@Composable
internal fun BrandMark(modifier: Modifier = Modifier.size(40.dp), description: String? = null) {
    Image(painterResource(R.drawable.emptor_logo), contentDescription = description, modifier = modifier.clip(RoundedCornerShape(23)))
}

@Composable
internal fun DirectoryEmpty(title: String, description: String, motif: EvidenceMotif = EvidenceMotif.ARCHIVE) {
    Column(Modifier.fillMaxWidth().padding(vertical=40.dp,horizontal=16.dp),
        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(10.dp)) {
        EvidenceArt(motif, Modifier.size(90.dp))
        Text(title,color=EditPalette.Ink,fontWeight=FontWeight.SemiBold,fontSize=17.sp)
        Text(description,color=EditPalette.Subtext,fontSize=14.sp,lineHeight=21.sp,
            textAlign=androidx.compose.ui.text.style.TextAlign.Center)
    }
}
