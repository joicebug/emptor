package com.emptor.app.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.net.URI

/**
 * 外部出处展示：网址原文可见、可点、可复制。
 * 资料真伪仍由 D 判定，这里只把 D 给的网址如实呈现，不联网复抓、不下结论。
 */
@Composable
fun ExternalSourceLink(url: String, modifier: Modifier = Modifier) {
    val handler = LocalUriHandler.current
    val context = LocalContext.current
    if (!isOpenableUrl(url)) {
        CalmMeta("出处网址不可打开：$url")
        return
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(EditSmallRound)
            .background(EditPalette.Outline.copy(alpha = .45f))
            .clickable(role = Role.Button) { openSourceUrl(context, handler, url) }
            .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        StudioGlyph("↗", Modifier.size(18.dp), EditPalette.Forest)
        Text(
            urlDisplayText(url),
            modifier = Modifier.weight(1f),
            fontSize = 13.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.Medium,
            color = EditPalette.Forest,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
        TextButton(onClick = { copyToClipboard(context, "出处网址", url, "已复制网址") }) {
            Text("复制网址", fontSize = 13.sp)
        }
    }
}

/** 核验状态徽章：配色只取 EditPalette 已有色，状态口径与展示层文案同源。 */
@Composable
fun VerificationBadge(label: String, verification: String, modifier: Modifier = Modifier) {
    val (background, foreground) = when (verification) {
        "VERIFIED" -> EditPalette.Mint to EditPalette.Forest
        "UNVERIFIED" -> EditPalette.Butter to EditPalette.Ink
        "INVALID" -> EditPalette.Peach to EditPalette.Ink
        "NONE" -> EditPalette.Lilac to EditPalette.Ink
        else -> EditPalette.Sky to EditPalette.Ink
    }
    Box(modifier) { EditChip(label, background, foreground) }
}

/** 网址没有词边界，不插断点就只能整行省略；显示用零宽空格折行，打开与复制仍用原串。 */
private fun urlDisplayText(url: String): String = url
    .replace("/", "/\u200B")
    .replace("?", "?\u200B")
    .replace("&", "&\u200B")

/** 只挡协议与主机名，够判断「能不能打开」；内容真伪仍归 D，这里不联网复核。 */
private fun isOpenableUrl(url: String): Boolean = runCatching {
    val uri = URI(url.trim().substringBefore('#'))
    uri.scheme?.lowercase() in setOf("http", "https") && !uri.host.isNullOrBlank()
}.getOrDefault(false)

private fun openSourceUrl(context: Context, handler: UriHandler, url: String) {
    val opened = runCatching { handler.openUri(url) }.isSuccess
    if (!opened) Toast.makeText(context, "无法打开来源链接", Toast.LENGTH_SHORT).show()
}

internal fun copyToClipboard(context: Context, label: String, text: String, notice: String) {
    context.getSystemService(ClipboardManager::class.java)
        ?.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, notice, Toast.LENGTH_SHORT).show()
}
