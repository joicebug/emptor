package com.emptor.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import com.emptor.app.ui.theme.Mono
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 杂志编辑式视觉系统：轻盈、留白、有强弱对照；不改变已有 Dock 的视觉 Token。 */
object EditPalette {
    val Ink get() = Mono.Black
    val Subtext get() = Mono.Muted
    val Butter = Color(0xFFFFE9AD)
    val Lilac get() = Mono.PineTint
    val Peach = Color(0xFFF8DCD0)
    val Mint = Color(0xFFDBEFE4)
    val Sky = Color(0xFFDCECF8)
    val Coral = Color(0xFFDD6249)
    val Violet get() = Mono.Slate
    val Forest get() = Mono.Pine
    val Outline get() = Mono.Border
    val Cream get() = Mono.Subtle
}

val EditRound = RoundedCornerShape(24.dp)
val EditSmallRound = RoundedCornerShape(16.dp)

@Composable
fun EditEyebrow(text: String, color: Color = EditPalette.Subtext) {
    // 英文眉标对中文读者是噪音，统一不渲染；保留调用点便于以后需要时恢复。
    @Suppress("UNUSED_PARAMETER", "UNUSED_EXPRESSION")
    text
}

@Composable
fun EditHeadline(text: String, modifier: Modifier = Modifier, color: Color = EditPalette.Ink) {
    Text(text, modifier = modifier, color = color, fontSize = 28.sp, lineHeight = 36.sp,
        fontWeight = FontWeight.Bold)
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
    secondary: Boolean = false,
) {
    val bg = if (inverted || secondary) Color.Transparent else EditPalette.Forest
    val fg = if (inverted || secondary) EditPalette.Forest else Mono.OnPine
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(EditSmallRound)
            .background(if (enabled) bg else EditPalette.Cream)
            .then(if (secondary || inverted) Modifier.border(1.dp, EditPalette.Outline, EditSmallRound) else Modifier)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .focusable(enabled = enabled)
            .padding(horizontal = 18.dp, vertical = 13.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = if (enabled) fg else EditPalette.Subtext,
            fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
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
