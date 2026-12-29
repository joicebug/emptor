package com.emptor.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 统一可点击层级。
 * 只有带右箭头的列表行可跳转；无箭头的说明面板永远不响应点击。
 * 页面只用一个强调色、标准按钮、统一列表分割线，而不是每个模块一个色块。
 */
@Composable
fun CalmSection(title: String, detail: String? = null) {
    Row(
        Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            modifier = Modifier.weight(1f),
            fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
            color = EditPalette.Ink,
            maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        if (detail != null) {
            Text(detail, fontSize = 12.sp, color = EditPalette.Subtext)
        }
    }
}

@Composable
fun CalmRow(
    title: String,
    supporting: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leading: String = "↗",
    /** 行尾附加动作（如「⋯」菜单）。默认是右箭头，说明这一行可以跳转。 */
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 64.dp)
            .padding(vertical = 10.dp, horizontal = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .background(EditPalette.Mint.copy(alpha=.55f),RoundedCornerShape(13.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (leading in studioIconKeys) StudioGlyph(leading)
            else Text(leading, color = EditPalette.Forest, fontSize = 16.sp, fontWeight = FontWeight.Medium)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.Medium,
                color = EditPalette.Ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(supporting, fontSize = 14.sp, lineHeight = 20.sp,
                color = EditPalette.Subtext, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        Box(Modifier.padding(end=6.dp)) {
            if (trailing != null) trailing() else LineIcon(Mark.Next, EditPalette.Subtext)
        }
    }
    CalmDivider()
}

@Composable
fun CalmDivider() {
    Box(Modifier.fillMaxWidth().padding(start = 54.dp).background(EditPalette.Outline).heightIn(min = 0.5.dp))
}

@Composable
fun CalmNote(
    title: String,
    supporting: String,
    modifier: Modifier = Modifier,
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    Column(
        modifier.fillMaxWidth().background(EditPalette.Cream, RoundedCornerShape(14.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(title, color = EditPalette.Ink,
            fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Text(supporting, color = EditPalette.Subtext,
            fontSize = 14.sp, lineHeight = 21.sp)
        content?.invoke(this)
    }
}

@Composable
fun CalmMeta(text: String) {
    Text(text, fontSize = 13.sp, lineHeight = 19.sp, color = EditPalette.Subtext)
}
