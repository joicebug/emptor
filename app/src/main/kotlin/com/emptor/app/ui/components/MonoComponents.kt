package com.emptor.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.emptor.app.ui.theme.Mono

val CardShape = RoundedCornerShape(24.dp)
val ControlShape = RoundedCornerShape(15.dp)

/** 纸面卡片：白底 + 极淡描边 + 柔和墨色投影，取代原来满屏的灰色边框感。 */
@Composable
fun PaperCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    contentPadding: Dp = 20.dp,
    containerColor: Color = Mono.White,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = CardShape
    val base = modifier
        .shadow(8.dp, shape, clip = false, ambientColor = Mono.PineDeep, spotColor = Color(0x2E201D19))
        .clip(shape)
    Surface(
        modifier = if (onClick != null) base.clickable(onClick = onClick) else base,
        shape = shape,
        color = containerColor,
        border = BorderStroke(1.dp, Mono.Border.copy(alpha = .7f)),
    ) {
        Column(
            Modifier.padding(contentPadding),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content,
        )
    }
}

/** 主行动：深松绿实底。 */
@Composable
fun SolidAction(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Button(
        onClick = onClick,
        modifier = modifier.defaultMinSize(minHeight = 50.dp),
        enabled = enabled,
        shape = ControlShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = Mono.Pine,
            contentColor = Mono.OnPine,
            disabledContainerColor = Mono.Subtle,
            disabledContentColor = Mono.Muted,
        ),
        elevation = null,
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}

/** 次级行动：墨色描边。 */
@Composable
fun LineAction(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.defaultMinSize(minHeight = 48.dp),
        enabled = enabled,
        shape = ControlShape,
        border = BorderStroke(1.dp, if (enabled) Mono.Black.copy(alpha = .55f) else Mono.Border),
        colors = ButtonDefaults.outlinedButtonColors(
            contentColor = Mono.Black,
            disabledContentColor = Mono.Muted,
        ),
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}

/**
 * 语义小徽章：颜色由展示层映射（severity/risk → 色调），
 * 数值本身全部来自 D，前端不重排、不加权。
 */
@Composable
fun ToneChip(
    label: String,
    tone: Color,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .background(tone.copy(alpha = .10f), CircleShape)
            .border(1.dp, tone.copy(alpha = .28f), CircleShape)
            .padding(horizontal = 11.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier
                .size(7.dp)
                .background(tone, CircleShape),
        )
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = tone,
        )
    }
}

/** 中性小徽章（不再使用黑白描边的英文标签）。 */
@Composable
fun MonoPill(
    label: String,
    dark: Boolean = false,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .background(if (dark) Mono.Pine else Mono.Subtle, CircleShape)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = if (dark) Mono.White else Mono.Muted,
        )
    }
}

@Composable
fun SectionTitle(
    title: String,
    trailing: String? = null,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                Modifier
                    .size(width = 18.dp, height = 3.dp)
                    .background(Mono.Pine.copy(alpha = .8f), CircleShape),
            )
            Text(title, style = MaterialTheme.typography.titleLarge, color = Mono.Black)
        }
        if (trailing != null) {
            Text(trailing, style = MaterialTheme.typography.bodySmall, color = Mono.Muted)
        }
    }
}
