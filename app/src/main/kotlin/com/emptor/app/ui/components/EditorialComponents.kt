package com.emptor.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 杂志编辑式视觉系统：轻盈、留白、有强弱对照；不改变已有 Dock 的视觉 Token。 */
object EditPalette {
    val Ink = Color(0xFF242321)
    val Subtext = Color(0xFF77716D)
    val Butter = Color(0xFFFFE9AD)
    val Lilac = Color(0xFFECE4F8)
    val Peach = Color(0xFFF8DCD0)
    val Mint = Color(0xFFDBEFE4)
    val Sky = Color(0xFFDCECF8)
    val Coral = Color(0xFFDD6249)
    val Violet = Color(0xFF7852A2)
    val Forest = Color(0xFF245548)
    val Outline = Color(0xFFE6E1DC)
    val Cream = Color(0xFFFAF8F3)
}

val EditRound = RoundedCornerShape(24.dp)
val EditSmallRound = RoundedCornerShape(15.dp)

@Composable
fun EditEyebrow(text: String, color: Color = EditPalette.Coral) {
    Text(text.uppercase(), style = MaterialTheme.typography.labelMedium, fontSize = 11.sp,
        fontWeight = FontWeight.Bold, letterSpacing = 1.6.sp, color = color)
}

@Composable
fun EditHeadline(text: String, modifier: Modifier = Modifier, color: Color = EditPalette.Ink) {
    Text(text, modifier = modifier, color = color, fontSize = 31.sp, lineHeight = 38.sp,
        fontWeight = FontWeight.Normal, fontFamily = FontFamily.Serif)
}

@Composable
fun EditCard(
    modifier: Modifier = Modifier,
    background: Color = EditPalette.Cream,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = EditRound
    Column(
        modifier = modifier
            .background(background, shape)
            .then(if (onClick == null) Modifier else Modifier.clickable(onClick = onClick))
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = content,
    )
}

@Composable
fun EditChip(text: String, background: Color, foreground: Color = EditPalette.Ink) {
    Box(Modifier.background(background, CircleShape).padding(horizontal = 12.dp, vertical = 6.dp)) {
        Text(text, color = foreground, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun EditAction(
    text: String, onClick: () -> Unit, modifier: Modifier = Modifier, inverted: Boolean = false,
    enabled: Boolean = true,
) {
    val bg = if (inverted) Color.White else EditPalette.Ink
    val fg = if (inverted) EditPalette.Ink else Color.White
    Box(
        modifier = modifier
            .background(if (enabled) bg else EditPalette.Outline, EditSmallRound)
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 18.dp, vertical = 13.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = if (enabled) fg else EditPalette.Subtext,
            fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun EditSection(title: String, caption: String) {
    Row(
        modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Bottom,
    ) {
        Text(title, color = EditPalette.Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text(caption, color = EditPalette.Subtext, fontSize = 11.sp)
    }
}
