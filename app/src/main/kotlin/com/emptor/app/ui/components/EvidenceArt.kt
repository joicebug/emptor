package com.emptor.app.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp

/** Original, decorative evidence motifs. Static geometry; no bitmap or perpetual animation. */
internal enum class EvidenceMotif { TRACE, ARCHIVE, DIALOG, SCAN, COMPARE, PRIVACY, MODEL, PACKAGE, CHECK }

@Composable
internal fun EvidenceArt(motif: EvidenceMotif, modifier: Modifier = Modifier.size(76.dp)) {
    Canvas(modifier.clearAndSetSemantics {}) {
        val u = size.minDimension / 100f
        val ox = (size.width - 100*u)/2
        val oy = (size.height - 100*u)/2
        fun at(x: Float, y: Float) = Offset(ox+x*u, oy+y*u)
        val ink = EditPalette.Forest
        val pale = EditPalette.Mint
        val stroke = Stroke(1.3f*u,cap=StrokeCap.Round)
        fun line(x: Float,y: Float,a: Float,b: Float, color: Color=ink) =
            drawLine(color,at(x,y),at(a,b),1.3f*u,StrokeCap.Round)
        fun card(x: Float,y: Float,w: Float,h: Float, color: Color, outline: Boolean=false) {
            drawRoundRect(color,at(x,y),Size(w*u,h*u),CornerRadius(8*u),style=if(outline) stroke else androidx.compose.ui.graphics.drawscope.Fill)
        }
        when(motif) {
            EvidenceMotif.TRACE -> {
                drawCircle(pale.copy(alpha=.7f),30*u,at(56f,49f))
                repeat(3) { i ->
                    val r=(16+10*i)*u
                    drawCircle(ink.copy(alpha=.26f),r,at(56f,49f),style=stroke)
                }
                val p=Path().apply { moveTo(at(12f,66f).x,at(12f,66f).y); cubicTo(at(31f,20f).x,at(31f,20f).y,at(66f,84f).x,at(66f,84f).y,at(89f,29f).x,at(89f,29f).y) }
                drawPath(p,ink,style=Stroke(2.0f*u,cap=StrokeCap.Round))
                drawCircle(ink,3.4f*u,at(12f,66f));drawCircle(ink,3.4f*u,at(89f,29f))
            }
            EvidenceMotif.ARCHIVE -> {
                rotate(-12f,at(50f,50f)) { card(18f,22f,55f,65f,pale);card(18f,22f,55f,65f,ink.copy(alpha=.45f),true) }
                rotate(9f,at(50f,50f)) { card(32f,12f,52f,66f,Color.White);card(32f,12f,52f,66f,ink,true)
                    line(42f,30f,74f,30f);line(42f,39f,67f,39f);line(42f,48f,72f,48f)
                    drawCircle(ink,4*u,at(65f,63f))
                }
            }
            EvidenceMotif.DIALOG -> {
                card(9f,17f,60f,37f,pale);card(9f,17f,60f,37f,ink,true)
                card(32f,47f,60f,37f,Color.White);card(32f,47f,60f,37f,ink,true)
                repeat(3) { i -> drawCircle(ink,2.4f*u,at(24f+12*i,35f));drawCircle(ink.copy(alpha=.55f),2.4f*u,at(48f+12*i,65f)) }
                line(17f,53f,13f,62f);line(84f,83f,89f,91f)
            }
            EvidenceMotif.COMPARE -> {
                card(9f,13f,37f,74f,pale);card(9f,13f,37f,74f,ink,true)
                card(54f,13f,37f,74f,Color.White);card(54f,13f,37f,74f,ink,true)
                repeat(3){i-> val y=34f+16*i; line(16f,y,39f,y);line(61f,y,84f,y)}
                drawCircle(ink,3*u,at(27f,24f));drawCircle(ink.copy(alpha=.55f),3*u,at(73f,24f))
            }
            EvidenceMotif.PRIVACY -> {
                drawCircle(pale,39*u,at(50f,50f))
                val shield=Path().apply {
                    moveTo(at(50f,12f).x,at(50f,12f).y);lineTo(at(80f,25f).x,at(80f,25f).y)
                    lineTo(at(77f,55f).x,at(77f,55f).y)
                    quadraticTo(at(73f,76f).x,at(73f,76f).y,at(50f,88f).x,at(50f,88f).y)
                    quadraticTo(at(27f,76f).x,at(27f,76f).y,at(23f,55f).x,at(23f,55f).y)
                    lineTo(at(20f,25f).x,at(20f,25f).y);close()
                }
                drawPath(shield,Color.White);drawPath(shield,ink,style=stroke)
                line(38f,49f,47f,58f);line(47f,58f,64f,40f)
            }
            EvidenceMotif.MODEL -> {
                card(26f,26f,48f,48f,pale);card(26f,26f,48f,48f,ink,true)
                card(37f,37f,26f,26f,Color.White);card(37f,37f,26f,26f,ink,true)
                repeat(3){i->val p=35f+15*i;line(p,13f,p,26f);line(p,74f,p,87f);line(13f,p,26f,p);line(74f,p,87f,p)}
                drawCircle(ink,4*u,at(50f,50f))
            }
            EvidenceMotif.PACKAGE -> {
                drawCircle(pale.copy(alpha=.75f),40*u,at(50f,50f))
                val shape=Path().apply{moveTo(at(50f,12f).x,at(50f,12f).y);lineTo(at(84f,30f).x,at(84f,30f).y);lineTo(at(84f,69f).x,at(84f,69f).y);lineTo(at(50f,88f).x,at(50f,88f).y);lineTo(at(16f,69f).x,at(16f,69f).y);lineTo(at(16f,30f).x,at(16f,30f).y);close()}
                drawPath(shape,Color.White);drawPath(shape,ink,style=stroke)
                line(16f,30f,50f,49f);line(84f,30f,50f,49f);line(50f,49f,50f,88f);line(33f,21f,67f,40f)
            }
            EvidenceMotif.CHECK -> {
                card(22f,12f,56f,76f,pale);card(22f,12f,56f,76f,ink,true)
                repeat(3){i->val y=31f+18*i;drawCircle(Color.White,5*u,at(37f,y));line(34f,y,36f,y+2);line(36f,y+2,40f,y-3);line(49f,y,66f,y)}
            }
            EvidenceMotif.SCAN -> {
                drawCircle(pale,33*u,at(50f,50f))
                repeat(4){ i -> drawCircle(ink.copy(alpha=.18f), (10+8*i)*u,at(50f,50f),style=stroke) }
                line(50f,14f,50f,86f,ink.copy(alpha=.4f));line(14f,50f,86f,50f,ink.copy(alpha=.4f))
                drawCircle(ink,4*u,at(65f,35f))
                line(13f,25f,13f,13f);line(13f,13f,25f,13f);line(75f,13f,87f,13f);line(87f,13f,87f,25f)
                line(13f,75f,13f,87f);line(13f,87f,25f,87f);line(75f,87f,87f,87f);line(87f,87f,87f,75f)
            }
        }
    }
}


/** Press response lives on the card layer; content and click contract are unchanged. */
@Composable
internal fun ArtActionCard(title: String, supporting: String, motif: EvidenceMotif, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if(pressed) .975f else 1f,
        animationSpec=spring(stiffness=420f,dampingRatio=.78f),label="art-card-press")
    Row(Modifier.fillMaxWidth().heightIn(min=84.dp).graphicsLayer { scaleX=scale; scaleY=scale }
        .clip(RoundedCornerShape(22.dp)).background(EditPalette.Cream)
        .clickable(interactionSource=interaction,indication=null,role=Role.Button,onClick=onClick)
        .padding(horizontal=16.dp,vertical=12.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(5.dp)) {
            CalmSection(title)
            CalmMeta(supporting)
        }
        EvidenceArt(motif,Modifier.size(70.dp))
        StudioGlyph("chevron",Modifier.size(18.dp),EditPalette.Subtext)
    }
}
