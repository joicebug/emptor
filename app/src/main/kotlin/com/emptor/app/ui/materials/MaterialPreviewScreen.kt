package com.emptor.app.ui.materials

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.*
import androidx.compose.material3.TextButton
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import com.emptor.app.ui.components.CalmMeta
import com.emptor.app.ui.components.displayMaterialText
import com.emptor.app.ui.decision.evidenceQuoteRange
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import com.emptor.engine.api.MaterialLines
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.emptor.app.ui.DataState
import com.emptor.app.ui.savedMaterialLabel
import com.emptor.app.ui.UiStatus
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import com.emptor.app.ui.components.CalmNote
import com.emptor.app.ui.components.VisualBanner
import com.emptor.app.ui.components.EvidenceMotif
import com.emptor.app.ui.components.CalmRow
import com.emptor.app.ui.components.CalmSection
import com.emptor.app.ui.components.EditEyebrow
import com.emptor.app.ui.components.EditHeadline
import com.emptor.app.ui.components.EditPalette
import com.emptor.app.ui.components.OriginalImageState
import com.emptor.app.ui.components.FullImageViewer
import com.emptor.app.ui.components.readableMaterialText
import com.emptor.engine.api.AnchorImage
import com.emptor.engine.api.MaterialInfo

/** Materials preview. Only MaterialsViewModel loads this image; Decision never touches it. */
@Composable
fun MaterialPreviewScreen(
    material: MaterialInfo,
    image: DataState<AnchorImage>,
    onBack: () -> Unit,
    onDecisions: () -> Unit,
    originalText: DataState<String> = DataState(UiStatus.EMPTY),
    lines: DataState<MaterialLines> = DataState(UiStatus.EMPTY),
    onSelectLine: (List<Double>?) -> Unit = {},
    onRetry: () -> Unit = {},
    citation: String? = null,
) {
    Column(
        modifier = Modifier.verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, top = 13.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(17.dp),
    ) {
        EditEyebrow("原始材料", EditPalette.Forest)
        EditHeadline("材料原文")
        VisualBanner(displayMaterialText(material.title?.takeIf { it.isNotBlank() } ?: "材料信息"),
            "第 " + material.seq + " 份 · " + pageKindLabel(material.pageKind) + " · " + savedMaterialLabel(material.state) + "\n" + sourceLabel(material.kind), EvidenceMotif.ARCHIVE)
        if (material.kind != "IMAGE") {
            CalmSection(if (material.kind == "TEXT") "完整正文" else "页面记录")
            when (originalText.status) {
                UiStatus.READY -> SelectionContainer {
                    val body = if (material.kind == "A11Y_TREE") readableMaterialText(originalText.value.orEmpty()) else originalText.value.orEmpty()
                    val match = citation?.let { evidenceQuoteRange(body, it) }
                    Text(buildAnnotatedString {
                        append(body)
                        if (match != null) addStyle(SpanStyle(background=EditPalette.Mint),match.first,match.last+1)
                    })
                    if (citation != null && match == null) CalmMeta("引文未匹配，请对照原文。")
                }
                UiStatus.LOADING -> CalmNote("正在读取", "正在打开原文")
                else -> CalmNote("原文暂不可用", originalText.message ?: "暂无可读原文")
            }
        }
        if (material.kind != "TEXT" && image.status != UiStatus.EMPTY) {
            CalmSection("原始截图")
            OriginalImageState(image)
        }
        if(material.kind != "TEXT") {
            var selected by remember(material.materialId){mutableIntStateOf(-1)}
            var visible by remember(material.materialId){mutableIntStateOf(30)}
            var locateRequested by remember(material.materialId){mutableStateOf(false)}
            val located=image.value?.takeIf { image.status==UiStatus.READY && it.rect!=null }
            if(locateRequested && located!=null) FullImageViewer(located){locateRequested=false}
            if(locateRequested && image.status==UiStatus.ERROR) CalmNote("定位失败",image.message ?: "请重新读取原图。")
            CalmSection("逐行识别 · 对照原文")
            when(lines.status) {
                UiStatus.LOADING -> CalmMeta("正在读取已保存的识别记录…")
                UiStatus.ERROR -> { CalmNote("识别记录暂不可用",lines.message ?: "请先核对材料。"); TextButton(onClick=onRetry){Text("重新读取")} }
                UiStatus.READY -> {
                    val rows=lines.value?.lines.orEmpty()
                    val match = remember(rows,citation) {
                        citation?.let { quote -> rows.indices.singleOrNull { evidenceQuoteRange(rows[it].text,quote) != null } }
                    }
                    LaunchedEffect(match, image.status, citation) {
                        if (match != null && selected < 0 && image.status == UiStatus.READY && validLineBox(rows[match].box)) {
                            selected = match
                            visible = maxOf(visible, match+1)
                            locateRequested = true
                            onSelectLine(rows[match].box)
                        }
                    }
                    if (citation != null && (match == null || !validLineBox(rows[match].box))) {
                        CalmMeta("未找到唯一可定位的识别行，请对照原图。")
                    }
                    if(rows.isEmpty()) CalmMeta("未识别到可显示的文字。请以原图为准。")
                    else CalmMeta("${rows.size} 行 · 点击带坐标的文字可高亮原图位置，识别记录不是卖家身份判断。")
                    rows.take(visible).forEachIndexed { index,row ->
                        val box=row.box
                        val clickable=validLineBox(box) && image.value!=null
                        Column(Modifier.fillMaxWidth().background(if(selected==index) EditPalette.Mint else EditPalette.Cream,RoundedCornerShape(10.dp))
                            .then(if(clickable) Modifier.clickable { selected=index; locateRequested=true; onSelectLine(box) } else Modifier).padding(12.dp)) {
                            CalmMeta("第 ${index+1} 行" + if(clickable) " · 定位原图" else " · 无可定位坐标")
                            SelectionContainer { Text(row.text) }
                        }
                    }
                    if(rows.size>visible) TextButton(onClick={visible+=30}){Text("显示更多识别行")}
                }
                UiStatus.EMPTY -> CalmMeta("暂无识别记录")
            }
        }
        CalmSection("继续操作")
        CalmRow("返回材料墙", "查看当前会话的材料列表", onBack, leading = "←")
        CalmRow("查看待确认问题", "返回当前交易的决策清单", onDecisions, leading = "○")
    }
}

/** 材料来源一句话：告诉用户这份内容是怎么来的，决定「原文能不能定位」。 */
internal fun sourceLabel(kind: String): String = when (kind) {
    "A11Y_TREE" -> "来源：页面读取"
    "IMAGE" -> "来源：截图或图片"
    "TEXT" -> "来源：粘贴或输入"
    else -> "其他材料"
}

internal fun pageKindLabel(kind:String?):String = when(kind) {
    "PRODUCT" -> "商品页面"
    "CHAT" -> "聊天页面"
    "PAYMENT" -> "支付页面"
    else -> "其他页面"
}

internal fun validLineBox(box:List<Double>?):Boolean = box!=null && box.size==4 && box.all{it.isFinite() && it in 0.0..100.0} && box[2]>box[0] && box[3]>box[1]
