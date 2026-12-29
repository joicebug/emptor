package com.emptor.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.emptor.app.ui.DataState
import com.emptor.app.ui.UiStatus
import com.emptor.app.ui.savedMaterialLabel
import com.emptor.engine.api.AnchorImage
import com.emptor.engine.api.MaterialInfo

internal fun materialKindLabel(kind: String): String = when(kind) {
    "IMAGE" -> "图片"
    "TEXT" -> "文字"
    "A11Y_TREE" -> "页面记录"
    else -> "文件"
}

internal fun materialCardTitle(material: MaterialInfo): String =
    material.title?.takeIf { it.isNotBlank() } ?: if (material.pageKind == "PRODUCT") "商品页 · 第 ${material.seq} 屏" else materialKindLabel(material.kind)

@Composable
internal fun MaterialCard(
    material: MaterialInfo,
    sessionId: String?,
    onOpen: () -> Unit,
    readText: suspend (String,String)->DataState<String>,
    readImage: suspend (String,String)->DataState<AnchorImage>,
    modifier: Modifier = Modifier,
    onChangeGroup: (() -> Unit)? = null,
    canChangeGroup: Boolean = true,
) {
    var text by remember(sessionId,material.materialId,material.state) { mutableStateOf<DataState<String>>(DataState(UiStatus.EMPTY)) }
    var image by remember(sessionId,material.materialId,material.state) { mutableStateOf<DataState<AnchorImage>>(DataState(UiStatus.EMPTY)) }
    LaunchedEffect(sessionId,material.materialId,material.state) {
        if (sessionId != null) when (material.kind) {
            "TEXT" -> { text = DataState(); text = readText(sessionId,material.materialId) }
            "IMAGE" -> { image = DataState(); image = readImage(sessionId,material.materialId) }
        }
    }
    MaterialCardFrame(
        title=materialCardTitle(material),
        supporting="${materialKindLabel(material.kind)} · 第 ${material.seq} 份 · ${savedMaterialLabel(material.state)}",
        onOpen=onOpen, modifier=modifier,
        image=if(material.kind=="IMAGE") image else null,
        excerpt=if(material.kind=="TEXT") when(text.status) {
            UiStatus.LOADING -> "正在读取文字…"
            UiStatus.READY -> text.value
            UiStatus.ERROR -> "文字暂不可用"
            else -> null
        } else null,
        action=onChangeGroup?.let { change -> { TextButton(onClick=change, enabled=canChangeGroup) { Text("修改归属") } } },
    )
}

/** Shared frame for saved and local pending material; previews never infer content or speaker identity. */
@Composable
internal fun MaterialCardFrame(
    title: String,
    supporting: String,
    onOpen: (() -> Unit)?,
    modifier: Modifier = Modifier,
    image: DataState<AnchorImage>? = null,
    excerpt: String? = null,
    thumbnail: (@Composable () -> Unit)? = null,
    action: (@Composable () -> Unit)? = null,
) {
    Column(modifier.fillMaxWidth().clip(EditRound).background(EditPalette.Cream).padding(12.dp),
        verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().then(if(onOpen!=null) Modifier.clickable(role=Role.Button,onClick=onOpen) else Modifier)
            .heightIn(min=48.dp),horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically) {
            if (thumbnail != null) thumbnail()
            else if (image != null) MaterialThumbnail(image,Modifier.size(88.dp))
            else StudioGlyph("▤", modifier=Modifier.size(28.dp))
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                Text(displayMaterialText(title),color=EditPalette.Ink, maxLines=2,overflow=TextOverflow.Ellipsis)
                CalmMeta(supporting)
                if (excerpt != null) Text(displayMaterialText(excerpt),color=EditPalette.Ink,maxLines=4,overflow=TextOverflow.Ellipsis)
                if(onOpen!=null) CalmMeta("查看原文")
            }
        }
        action?.invoke()
    }
}
