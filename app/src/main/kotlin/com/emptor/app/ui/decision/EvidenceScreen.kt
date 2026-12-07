package com.emptor.app.ui.decision

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.emptor.app.ui.DataState
import com.emptor.app.ui.UiStatus
import com.emptor.app.ui.components.*
import com.emptor.engine.api.Anchor
import com.emptor.engine.api.AnchorImage

/** Map a normalized substring back to real character positions, never highlight a guess. */
internal fun evidenceQuoteRange(text: String, quote: String): IntRange? {
    fun normalize(c: Char): Char = if (c in '\uFF01'..'\uFF5E') (c.code - 0xFEE0).toChar() else c
    val indices = text.indices.filterNot { text[it].isWhitespace() }
    val normalized = indices.map { normalize(text[it]) }.joinToString("")
    val needle = quote.filterNot { it.isWhitespace() }.map(::normalize).joinToString("")
    if (needle.isEmpty()) return null
    val start = normalized.indexOf(needle)
    if (start < 0) return null
    return indices[start]..indices[start + needle.length - 1]
}

/** Decision evidence source. Unverified leads are not findings. */
@Composable
fun EvidenceScreen(
    anchor: Anchor,
    state: DataState<AnchorImage>,
    text: DataState<String> = DataState(UiStatus.EMPTY),
    verified: Boolean = true,
) {
    val body = readableMaterialText(text.value.orEmpty())
    val range = if (verified && text.status == UiStatus.READY) evidenceQuoteRange(body, anchor.quote) else null
    // The current LeadRef API provides no trusted box. A direct caller cannot enable a lead highlight either.
    val imageState = if (verified) state else state.copy(value = state.value?.copy(rect = null))
    val marked = imageState.status == UiStatus.READY && imageState.value?.rect != null
    Column(
        modifier = Modifier.verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, top = 13.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        EditEyebrow(if (verified) "BACK TO THE SOURCE" else "UNVERIFIED", EditPalette.Violet)
        EditHeadline(if (verified) "原文依据" else "模型转述（未逐字核对）")
        CalmSection(if (verified) "引用原文" else "模型引文（可能改写）")
        CalmNote("材料", "“" + anchor.quote + "”")
        if (state.status == UiStatus.READY || state.status == UiStatus.LOADING) {
            CalmSection(when {
                !verified -> "原始截图 · 未核实位置"
                marked -> "原始截图（已标出引用位置）"
                else -> "原始截图"
            })
            OriginalImageState(imageState)
        }
        if (text.status == UiStatus.READY) {
            CalmSection("完整原文")
            SelectionContainer {
                Text(buildAnnotatedString {
                    append(body)
                    range?.let { addStyle(SpanStyle(background = EditPalette.Coral.copy(alpha = .24f)), it.first, it.last + 1) }
                })
            }
            CalmMeta(when {
                !verified -> "模型引文可能改写，请自行核对原文。"
                range != null -> "已在上方原文中标出引用句"
                else -> "未能定位引用句，请对照完整原文。"
            })
        } else if (text.status == UiStatus.LOADING) {
            CalmNote("正在读取原文", "正在加载材料内容")
        } else if (state.status != UiStatus.READY && state.status != UiStatus.LOADING) {
            CalmNote("材料暂不可用", if (verified) "目前仅能显示已核实的引用片段。" else "目前仅能显示模型转述，不能作为已核实依据。")
        }
        if (state.status == UiStatus.READY) {
            Text(when {
                !verified -> "没有可信坐标，请自行核对截图。"
                marked -> "标记用于帮助定位引用内容，请以原始材料为准。"
                else -> "这张图没有标出引用位置，请对照上方文字在原图里查找。"
            }, color = EditPalette.Subtext, fontSize = 11.sp)
        }
    }
}
