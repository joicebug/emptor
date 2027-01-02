package com.emptor.app.ui.products

import android.widget.Toast
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.emptor.app.EmptorApplication
import com.emptor.app.ui.components.LineIcon
import com.emptor.app.ui.components.Mark
import com.emptor.app.ui.components.ceramicSubcard
import com.emptor.app.ui.components.insetSlot
import com.emptor.app.ui.components.pressBounce
import com.emptor.app.ui.dialogue.computeUnitPriceLabel
import com.emptor.app.ui.dialogue.glass
import com.emptor.app.ui.dialogue.parsePriceMinorOrNull
import com.emptor.app.ui.theme.Mono
import com.emptor.engine.api.Anchor
import com.emptor.engine.api.EngineApi
import com.emptor.engine.api.EngineResult
import com.emptor.engine.api.FactOrigin
import com.emptor.engine.api.SpecPatchEvent
import com.emptor.engine.api.StructuredCompareApi
import com.emptor.engine.api.WebSpecLookupRequest
import java.math.BigDecimal
import java.math.RoundingMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal val LocalParameters = compositionLocalOf<ParameterBoard?> { null }

internal class ParameterBoard(
    val sessionId: String,
    val store: InterestStore,
    val openProduct: (String) -> Unit,
    val compare: () -> Unit,
    val evidence: (Anchor) -> Unit,
    val dialogue: () -> Unit,
) {
    var data by mutableStateOf(ParameterData())
    var choices by mutableStateOf(store.read(sessionId))
    var ready by mutableStateOf(false)
    var question by mutableStateOf<String?>(null)
    var lookup by mutableStateOf<List<String>>(emptyList())
    var problem by mutableStateOf(false)
    var webSpecs by mutableStateOf<Map<Pair<String, String>, SpecPatchEvent>>(emptyMap())
    var webLookupBusy by mutableStateOf(false)
    var aiExtracting by mutableStateOf(false)
    var aiExtractError by mutableStateOf<String?>(null)
    private var lastLookupSignature: String = ""
    val keys get() = if (choices.initialized) choices.keys else data.initial
    val catalog get() = (keys + data.catalog).distinct()
    val selected get() = data.products.filterNot { it.key in choices.excluded }
    val current get() = choices.copy(keys = keys, initialized = true)

    fun webSpecFor(productKey: String, specName: String): SpecPatchEvent? =
        webSpecs[productKey to specName]

    /** 调用引擎侧 AI 一次性结构化提纯当前会话全部材料（去噪、归并同款、绑定真实 materialId）。 */
    suspend fun runAiExtract(engine: EngineApi, sessionTitle: String = "", force: Boolean = false) {
        if (aiExtracting) return
        val extractor = engine as? StructuredCompareApi ?: return
        aiExtracting = true
        aiExtractError = null
        try {
            val res = withContext(Dispatchers.IO) {
                extractor.extractStructuredCompare(sessionId, force)
            }
            when (res) {
                is EngineResult.Ok -> {
                    val intent = withContext(Dispatchers.IO) {
                        (engine.getSessionSummary(sessionId) as? EngineResult.Ok)?.data?.intent
                    }
                    data = snapshotToParameterData(res.data, intent, sessionTitle)
                    ready = true
                    aiExtractError = null
                    if (force) lastLookupSignature = ""
                }
                is EngineResult.Err -> {
                    aiExtractError = res.message.ifBlank { "AI 提取失败，请检查模型配置或网络后重试" }
                }
            }
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (t: Throwable) {
            aiExtractError = t.message ?: "AI 提取失败，请重试"
        } finally {
            aiExtracting = false
        }
    }

    /** 对缺项的 A 类公开客观规格异步联网查证，有明确引用出处的直接作为真实规格展示并保留出处证据。 */
    suspend fun fetchMissingPublicSpecs(engine: EngineApi, force: Boolean = false) {
        if (webLookupBusy || data.products.isEmpty()) return
        val focusKeys = keys.filter(::isPublicSpecKey).take(5)
        if (focusKeys.isEmpty()) return
        val requests = data.products.mapNotNull { product ->
            val missing = focusKeys.filter { k ->
                product.sources(k).isEmpty() && (force || webSpecs[product.key to k] == null)
            }
            if (missing.isEmpty()) null else WebSpecLookupRequest(product.key, product.title, missing)
        }
        if (requests.isEmpty()) return
        val signature = requests.joinToString("|") { "${it.offerKey}:${it.missingSpecs.joinToString(",")}" }
        if (!force && signature == lastLookupSignature) return
        lastLookupSignature = signature
        webLookupBusy = true
        try {
            val res = withContext(Dispatchers.IO) { engine.lookupMissingSpecs(sessionId, requests) }
            if (res is EngineResult.Ok && res.data.isNotEmpty()) {
                val merged = webSpecs.toMutableMap()
                res.data.forEach { patch ->
                    // 只要联网拿到了具体数值且带出处（或验证通过），即入展示表并保留来源证据
                    if (patch.value.isNotBlank()) {
                        merged[patch.offerKey to patch.specName] = patch
                    }
                }
                webSpecs = merged
            }
        } finally {
            webLookupBusy = false
        }
    }

    fun change(next: Interests) {
        choices = next
        store.save(sessionId,next)
    }

    /** 将 AI 对话刚提取出的任意品类诉求（如牙膏：防蛀/抗敏感/含氟）自动同步进顶部关注项并持久化。 */
    fun syncFromIntent(intent: com.emptor.engine.api.Intent?) {
        val conds = intent?.requiredConditions.orEmpty()
        if (conds.isEmpty()) return
        val next = current.mergeIntentConditions(conds)
        if (next != choices) change(next)
    }

    fun receive(message: String) {
        if (message.startsWith("【参数核对】")) return
        val next = current.fromMessage(message,catalog)
        if (next != current) change(next)
        lookup = mentioned(message,catalog)
    }

    fun ask(prompt: String) {
        question = "【参数核对】" + prompt
        dialogue()
    }

    fun withSources(message: String): String {
        val requested = mentioned(message,catalog)
        val fields = requested.ifEmpty { keys }
        val named = data.products.filter { message.contains(it.title) }
        val groups = named.ifEmpty { selected }
        return buildString {
            append("【参数核对】").append(message)
            for (name in fields) {
                append("\n$name：")
                append(groups.joinToString("；") { p ->
                    val refs = p.sources(name)
                    p.title + " " + refs.take(2).joinToString(" / ") { it.quote.take(70) }.ifBlank { "待核实" }
                })
            }
        }
    }

    fun explanation() = withSources("请按我的关注项解释以下商品的差异，只依据所列材料，区分未核实信息。").removePrefix("【参数核对】")

}

private fun reason(key: String): String = when (key) {
    "重量" -> "随身携带时，注意是否包含电源或配件。"
    "腰托","坐深","扶手" -> "久坐时可核对调节范围和自己的使用习惯。"
    "退换" -> "拆封、试用和运费可能影响退换条件。"
    "内存","显卡","显卡功耗" -> "同系列不同配置的表现可能不同，请核实所选版本。"
    "续航" -> "注意测试亮度、负载和使用场景。"
    "价格","运费" -> "确认同一档位的优惠条件和配送费用。"
    "保修" -> "核对保障期限及覆盖范围。"
    else -> "建议核实当前档位的「$key」，以实际材料为准。"
}

@Composable
private fun Pill(label: String, active: Boolean = false, click: () -> Unit) {
    Box(
        Modifier
            .clip(CircleShape)
            .background(if (active) Mono.Pine else Mono.PineTint)
            .pressBounce(pressedScale = 0.94f, onClick = click)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            label,
            color = if (active) Mono.OnPine else Mono.PineDeep,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun ParameterCard(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().glass(24).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun ParameterPanel(group: String? = null, comparing: Boolean = false, historical: Boolean = false) {
    val b = LocalParameters.current ?: return
    var editing by remember(b) { mutableStateOf(false) }
    var expanded by remember(b) { mutableStateOf(false) }
    var custom by remember(b) { mutableStateOf("") }
    var inspect by remember(b) { mutableStateOf<Pair<String,String>?>(null) }
    val chat = group == null && !comparing
    val products = when {
        comparing -> b.selected
        group != null -> b.data.products.filter { it.key == group }
        else -> b.data.products
    }
    val focus = b.keys
    val suggested = b.data.reasons.keys.filterNot { it in focus }
    val shown = if (chat) (b.lookup + focus).distinct().take(4) else focus
    val heading = if (chat) "本次关注" else if (comparing) "横向对比" else "我关注的参数"
    fun select(key: String) = b.change(b.current.toggle(key))
    fun include(p: ParameterProduct) {
        val excluded = b.choices.excluded
        b.change(b.current.copy(excluded = if (p.key in excluded) excluded - p.key else excluded + p.key))
    }
    Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
        ParameterCard {
            Row(verticalAlignment=Alignment.CenterVertically, modifier=Modifier.fillMaxWidth(), horizontalArrangement=Arrangement.SpaceBetween) {
                Text(heading, color=Mono.Black, fontWeight=FontWeight.Bold, fontSize=17.sp)
                if (!historical) Pill("编辑参数") { editing = true }
            }
            if (!b.ready) {
                Text(
                    if (b.problem) "参数读取失败，请刷新" else "正在整理本次关注参数…",
                    color = Mono.Muted,
                    fontSize = 13.sp,
                )
            } else {
                if (b.data.incomplete) Text("部分原文尚不可读，核对完成后请刷新。", color = Mono.Muted, fontSize = 12.sp)
                if (comparing) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        b.data.products.forEach { p -> Pill((if (p in products) "✓ " else "＋ ") + p.title, p in products) { include(p) } }
                    }
                    if (products.size < 2) Text("请选中至少两件有材料的商品。", color = Mono.Muted, fontSize = 12.sp)
                } else if (chat) {
                    if (focus.isNotEmpty()) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            focus.forEach { key -> Pill(if (key in b.choices.required) "★ $key" else key, key in b.choices.required) { editing = true } }
                        }
                    }
                    if (products.isEmpty()) Text("添加材料并确认商品归属后，可在这里查看对应原文。", color = Mono.Muted, fontSize = 12.sp)
                }
                if (focus.isEmpty()) Text("还没有关注项，点右上角「编辑参数」即可添加。", color = Mono.Muted, fontSize = 12.sp)
                if (comparing && products.isNotEmpty()) {
                    Column(Modifier.fillMaxWidth().insetSlot(12)) {
                        Row(Modifier.horizontalScroll(rememberScrollState())) {
                            Column(Modifier.width(84.dp)) {
                                Box(
                                    Modifier.fillMaxWidth().height(42.dp).background(Mono.PineTint).padding(horizontal = 10.dp),
                                    contentAlignment = Alignment.CenterStart,
                                ) { Text("参数", color = Mono.PineDeep, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
                                shown.forEachIndexed { idx, k ->
                                    if (idx > 0) HorizontalDivider(thickness = 0.5.dp, color = Mono.Border)
                                    Box(Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 10.dp), contentAlignment = Alignment.CenterStart) {
                                        Text(k, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 12.sp, color = Mono.Muted, fontWeight = FontWeight.Medium)
                                    }
                                }
                            }
                            products.forEach { p ->
                                Column(Modifier.width(126.dp)) {
                                    Box(
                                        Modifier.fillMaxWidth().height(42.dp).background(Mono.PineTint).pressBounce { b.openProduct(p.key) }.padding(horizontal = 8.dp),
                                        contentAlignment = Alignment.CenterStart,
                                    ) {
                                        Text(p.title, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Mono.PineDeep, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                    shown.forEachIndexed { idx, k ->
                                        if (idx > 0) HorizontalDivider(thickness = 0.5.dp, color = Mono.Border)
                                        Box(Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 8.dp), contentAlignment = Alignment.CenterStart) {
                                            ParameterValue(p, k, Modifier.fillMaxWidth()) { inspect = p.key to k }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (!historical && products.size >= 2 && focus.isNotEmpty()) {
                        Pill("让 AI 基于原文解释差异 ›", true) { b.ask(b.explanation()) }
                        Text("原文摘录会带入聊天，检查后再发送。", fontSize = 11.sp, color = Mono.Muted)
                    }
                }
                if (!chat && !comparing) products.forEach { p ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(p.title, Modifier.weight(1f), color = Mono.Black, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("有材料线索 ${focus.count { p.sources(it).isNotEmpty() }}/${focus.size}", color = Mono.Muted, fontSize = 11.sp)
                    }
                    if (shown.isNotEmpty()) {
                        Column(Modifier.fillMaxWidth().insetSlot(16)) {
                            shown.forEachIndexed { idx, k ->
                                if (idx > 0) HorizontalDivider(Modifier.padding(horizontal = 12.dp), thickness = 0.5.dp, color = Mono.Border)
                                ParameterRow(p, k) { inspect = p.key to k }
                            }
                        }
                    }
                }
            }
            if (!historical && !comparing && products.isNotEmpty()) {
                FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                    if (!chat) products.forEach { p ->
                        Pill(if (p in b.selected) "✓ 已加入对比" else "＋ 加入对比") { include(p) }
                        Pill("询问 AI") {
                            b.ask("请解释「"+p.title+"」的关注项。"+focus.joinToString("\n",prefix="\n") { k ->
                                k+"："+(p.sources(k).firstOrNull()?.quote?.take(100) ?: "待核实")
                            })
                        }
                    }
                    Pill("横向对比 ›",true,b.compare)
                }
            }
            if (!historical && suggested.isNotEmpty()) {
                Text("建议关注",color=Mono.Muted,fontSize=13.sp)
                if (chat) FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                    suggested.take(3).forEach { k -> Pill("＋ $k") { select(k) } }
                } else suggested.take(if (expanded) suggested.size else 3).forEach { k ->
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(k,fontWeight=FontWeight.Medium)
                            Text(b.data.reasons[k].orEmpty().ifBlank { reason(k) },fontSize=12.sp,color=Mono.Muted)
                        }
                        Pill("＋ 关注") { select(k) }
                    }
                }
                if (!chat) TextButton(onClick={ expanded=!expanded }) { Text(if (expanded) "收起" else "全部参数 ›") }
                if (expanded) products.forEach { p ->
                    Text(p.title,color=Mono.Pine)
                    suggested.forEach { k -> ParameterRow(p,k) { inspect=p.key to k } }
                }
            }
        }
        if (chat) products.forEach { p ->
            ParameterCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        Modifier.size(28.dp).clip(RoundedCornerShape(9.dp)).background(Mono.PineTint),
                        contentAlignment = Alignment.Center,
                    ) { LineIcon(Mark.Box, Mono.Pine, iconSize = 14.dp) }
                    Text(p.title, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = Mono.Black, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Pill("查看参数 ›") { b.openProduct(p.key) }
                }
                if (shown.isNotEmpty()) {
                    Column(Modifier.fillMaxWidth().insetSlot(16)) {
                        shown.forEachIndexed { idx, k ->
                            if (idx > 0) HorizontalDivider(Modifier.padding(horizontal = 12.dp), thickness = 0.5.dp, color = Mono.Border)
                            ParameterRow(p, k) { inspect = p.key to k }
                        }
                    }
                }
                if (!historical) Pill(if (p in b.selected) "✓ 已加入对比" else "＋ 加入对比", p in b.selected) { include(p) }
            }
        }
    }
    if (editing && !historical) ModalBottomSheet(
        onDismissRequest = { editing = false },
        containerColor = Mono.SheetBg,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("编辑关注参数", Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Mono.Black)
                Pill("完成", true) { editing = false }
            }
            Text("同一会话内共享。必需项缺少原文时，材料页会提醒。", color = Mono.Muted, fontSize = 12.sp)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(custom, { custom = it.take(24) }, Modifier.weight(1f), singleLine = true, placeholder = { Text("自定义参数") })
                TextButton(onClick = { val k = custom.trim(); if (k.isNotEmpty() && k !in focus) select(k); custom = "" }) { Text("添加") }
            }
            (focus + suggested).distinct().forEach { k ->
                Row(
                    Modifier.fillMaxWidth().insetSlot(14).padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(Modifier.weight(1f).pressBounce { select(k) }) {
                        Text((if (k in focus) "✓  " else "＋  ") + k, color = if (k in focus) Mono.PineDeep else Mono.Black, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        Text(b.data.reasons[k].orEmpty().ifBlank { reason(k) }, color = Mono.Muted, fontSize = 11.sp)
                    }
                    Pill(if (k in b.choices.required) "★ 必需" else "设为必需", k in b.choices.required) { b.change(b.current.requireKey(k)) }
                }
            }
        }
    }
    inspect?.let { (id, k) ->
        val p = b.data.products.find { it.key == id } ?: return@let
        val refs = p.sources(k)
        ModalBottomSheet(onDismissRequest = { inspect = null }, containerColor = Mono.SheetBg) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(p.title + " · " + k, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Mono.Black)
                Text(b.data.reasons[k].orEmpty().ifBlank { reason(k) }, color = Mono.Muted, fontSize = 12.sp)
                if (refs.isEmpty()) {
                    Box(Modifier.fillMaxWidth().insetSlot(14).padding(14.dp)) {
                        Text("暂未找到相关原文，可向商家询问这一档的「$k」。", color = Mono.BlackSoft, fontSize = 13.sp)
                    }
                }
                refs.forEach { a ->
                    Column(Modifier.fillMaxWidth().insetSlot(14).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(a.quote, color = Mono.BlackSoft, fontSize = 13.sp, lineHeight = 20.sp)
                        Pill("查看原文 ›") { inspect = null; b.evidence(a) }
                    }
                }
                if (!historical) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Pill(if (k in focus) "取消关注" else "＋ 加入关注") { select(k); inspect = null }
                        Pill("继续追问", true) {
                            inspect = null
                            val evidence = refs.firstOrNull()?.quote?.take(120)
                            b.ask("「" + p.title + "」的" + k + "怎么样？" + (evidence?.let { "材料写着「$it」，请解释并说明还需核实什么。" } ?: "材料尚未找到，请帮我整理问商家的话。"))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ParameterRow(p: ParameterProduct, key: String, click: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().pressBounce(onClick = click).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(key, Modifier.weight(0.36f), fontSize = 13.sp, color = Mono.Muted, fontWeight = FontWeight.Medium)
        ParameterValue(p, key, Modifier.weight(0.64f), click)
    }
}

@Composable
private fun ParameterValue(p: ParameterProduct, key: String, modifier: Modifier, click: () -> Unit) {
    val board = LocalParameters.current
    val hits = remember(p, key) { p.sources(key) }
    val web = board?.webSpecFor(p.key, key)
    val hasVerifiedWeb = web != null && (!web.sourceUrl.isNullOrBlank() || web.origin == FactOrigin.EXTERNAL_VERIFIED)
    Column(modifier.pressBounce(onClick = click)) {
        Text(
            when {
                hits.isNotEmpty() -> hits.first().quote
                web != null -> web.value
                else -> "待确认 ›"
            },
            color = when {
                hits.isNotEmpty() -> Mono.PineDeep
                hasVerifiedWeb -> Mono.StatusOkFg
                web != null -> Mono.BlackSoft
                else -> Mono.Clay
            },
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            lineHeight = 17.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        when {
            hits.isNotEmpty() -> Text(
                if (key in p.values) "本机原文 ›" else "原文线索 · ${hits.size} 条 ›",
                fontSize = 10.sp,
                color = Mono.Muted,
            )
            hasVerifiedWeb -> Text("联网实证 · 查看出处 ›", fontSize = 10.sp, color = Mono.StatusOkFg)
            web != null -> Text("公开参考 ›", fontSize = 10.sp, color = Mono.Muted)
        }
    }
}

/**
 * ① 需求对话页专属极简关注条：仅占 1 行，避免把臃肿商品列表堆在对话屏上。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CompactFocusPillStrip(historical: Boolean = false) {
    val b = LocalParameters.current ?: return
    var editing by remember(b) { mutableStateOf(false) }
    var custom by remember(b) { mutableStateOf("") }
    val focus = b.keys
    val suggested = b.data.reasons.keys.filterNot { it in focus }
    Row(
        Modifier
            .fillMaxWidth()
            .glass(20)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("关注项", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Mono.Muted)
        Row(
            Modifier.weight(1f).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (focus.isEmpty()) {
                Text("聊预算与用途会自动提取", fontSize = 12.sp, color = Mono.Hint)
            } else {
                focus.forEach { key ->
                    val must = key in b.choices.required
                    Box(
                        Modifier
                            .clip(CircleShape)
                            .background(if (must) Mono.Pine else Mono.Slot)
                            .clickable(enabled = !historical) { editing = true }
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                    ) {
                        Text(
                            if (must) "★ $key" else key,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (must) Mono.OnPine else Mono.Black,
                        )
                    }
                }
            }
        }
        if (!historical) {
            Text(
                "编辑",
                Modifier.clickable { editing = true }.padding(horizontal = 4.dp, vertical = 2.dp),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = Mono.Black,
            )
        }
    }
    if (editing && !historical) ModalBottomSheet(
        onDismissRequest = { editing = false },
        containerColor = Mono.SheetBg,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("关注参数", Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Mono.Black)
                Pill("完成", true) { editing = false }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(custom, { custom = it.take(24) }, Modifier.weight(1f), singleLine = true, placeholder = { Text("自定义参数") })
                TextButton(onClick = { val k = custom.trim(); if (k.isNotEmpty() && k !in focus) b.change(b.current.toggle(k)); custom = "" }) { Text("添加") }
            }
            (focus + suggested).distinct().forEach { k ->
                Row(
                    Modifier.fillMaxWidth().insetSlot(12).padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        (if (k in focus) "✓  " else "＋  ") + k,
                        Modifier.weight(1f).pressBounce { b.change(b.current.toggle(k)) },
                        color = if (k in focus) Mono.Black else Mono.Muted,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                    )
                    Pill(if (k in b.choices.required) "★ 必需" else "必需", k in b.choices.required) {
                        b.change(b.current.requireKey(k))
                    }
                }
            }
        }
    }
}

/**
 * ② 有据终审专属：1:1 复刻网页样板屏 01 的 2 列并排瓷釉商品对比卡（纯 AI 结构化提纯、0ms 预算联动、真实 materialId 引用防幻觉）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CeramicDualOfferComparisonCard(
    liveBudgetMinor: Long?,
    elderMode: Boolean,
    historical: Boolean,
    sessionTitle: String = "",
    materialCount: Int = 0,
) {
    val b = LocalParameters.current ?: return
    val context = LocalContext.current
    val app = remember(context) { context.applicationContext as? EmptorApplication }
    val clipboard = LocalClipboardManager.current
    val lookupScope = rememberCoroutineScope()
    val snapshot = b.data.aiSnapshot
    val products = b.data.products
    val hasAnyMaterial = b.data.hasMaterials || materialCount > 0

    var unitMode by remember { mutableStateOf(false) }
    var showAllProducts by remember { mutableStateOf(false) }
    var inspect by remember { mutableStateOf<Pair<ParameterProduct, String>?>(null) }

    // 进入终审页且本会话有材料时：若无 AI 提纯缓存或有新材料进入（stale），自动触发一次 AI 结构化提纯
    LaunchedEffect(b.sessionId, hasAnyMaterial, snapshot?.materialFingerprint) {
        val eng = app?.engine ?: return@LaunchedEffect
        val cur = b.data.aiSnapshot
        if (hasAnyMaterial && (cur == null || cur.stale) && !b.aiExtracting && b.aiExtractError == null) {
            b.runAiExtract(eng, sessionTitle, force = false)
        }
    }

    // AI 提纯完成后，对 AI 标为 MISSING 的 A 类公开客观规格异步联网查证（带明确出处，绝不查价格/运费等 B 类承诺）
    LaunchedEffect(b.sessionId, snapshot?.generatedAt, products.size, b.keys) {
        val eng = app?.engine ?: return@LaunchedEffect
        if (products.isNotEmpty() && !b.aiExtracting) {
            b.fetchMissingPublicSpecs(eng)
        }
    }

    if (!hasAnyMaterial && products.isEmpty()) return

    // 正在由 AI 一次性提纯时的瓷釉微浮等待卡
    if (b.aiExtracting && products.isEmpty()) {
        Column(
            Modifier.fillMaxWidth().glass(24).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = Mono.Black,
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        "AI 正在结构化提纯参数…",
                        fontSize = if (elderMode) 16.sp else 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = Mono.Black,
                    )
                    Text(
                        "自动过滤资讯、二手广告与乱码，合并同款并绑定原文依据",
                        fontSize = 11.sp,
                        color = Mono.Muted,
                    )
                }
            }
        }
        return
    }

    // AI 提取出错或未配置模型时的优雅降级（绝不退回前端正则乱抠）
    if (b.aiExtractError != null && products.isEmpty()) {
        val friendlyError = remember(b.aiExtractError) {
            val raw = b.aiExtractError.orEmpty()
            when {
                raw.contains("overdue-payment", true) || raw.contains("good standing", true) ->
                    "当前配置的模型账号余额不足或已欠费，请前往「我的 → 模型配置」更换可用密钥后重试。"
                raw.contains("401") || raw.contains("invalid_api_key", true) || raw.contains("Unauthorized", true) ->
                    "模型密钥无效或已过期，请前往「我的 → 模型配置」检查接口密钥。"
                raw.contains("尚未配置模型") ->
                    "尚未配置模型，请前往「我的 → 模型配置」填写接口地址与密钥。"
                else -> raw.take(120)
            }
        }
        Column(
            Modifier.fillMaxWidth().glass(24).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("商品对比尚未提纯", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Mono.Black)
            Text(friendlyError, fontSize = 12.sp, lineHeight = 18.sp, color = Mono.Clay)
            if (!historical) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill("重新由 AI 提取", true) {
                        val eng = app?.engine ?: return@Pill
                        lookupScope.launch { b.runAiExtract(eng, sessionTitle, force = true) }
                    }
                }
            }
        }
        return
    }

    // AI 提纯后确认当前材料里暂无有效商品报价页
    if (products.isEmpty()) {
        Column(
            Modifier.fillMaxWidth().glass(24).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("商品对比", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Mono.Black)
                if ((snapshot?.ignoredNoiseCount ?: 0) > 0) {
                    Box(Modifier.clip(CircleShape).background(Mono.Slot).padding(horizontal = 7.dp, vertical = 2.dp)) {
                        Text("已过滤 ${snapshot!!.ignoredNoiseCount} 份噪音", fontSize = 10.sp, color = Mono.Muted)
                    }
                }
            }
            Text(
                snapshot?.summaryNote?.ifBlank { "暂未在材料中识别出明确商品参数，请补充商品详情页截图。" }
                    ?: "点击下方按钮让 AI 从已采材料中提纯商品参数。",
                fontSize = 12.sp,
                color = Mono.Muted,
            )
            if (!historical) {
                Pill(if (b.aiExtracting) "提纯中…" else "由 AI 提取参数对比", true) {
                    val eng = app?.engine ?: return@Pill
                    lookupScope.launch { b.runAiExtract(eng, sessionTitle, force = true) }
                }
            }
        }
        return
    }

    val nonPriceKeys = remember(snapshot?.dimensions, b.keys) {
        val aiDims = snapshot?.dimensions.orEmpty().filterNot { it == "价格" }
        (if (aiDims.isNotEmpty()) aiDims else b.keys.filterNot { it == "价格" }).take(3)
    }
    val hasWebEvidence = b.webSpecs.isNotEmpty()
    val ignoredCount = snapshot?.ignoredNoiseCount ?: 0

    Column(
        Modifier.fillMaxWidth().glass(24).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("商品对比", fontSize = if (elderMode) 18.sp else 16.sp, fontWeight = FontWeight.Bold, color = Mono.Black)
                if (b.aiExtracting) {
                    Box(Modifier.clip(CircleShape).background(Mono.Slot).padding(horizontal = 7.dp, vertical = 2.dp)) {
                        Text("AI 刷新中…", fontSize = 10.sp, color = Mono.Muted)
                    }
                } else if (b.webLookupBusy) {
                    Box(Modifier.clip(CircleShape).background(Mono.Slot).padding(horizontal = 7.dp, vertical = 2.dp)) {
                        Text("补查公开规格…", fontSize = 10.sp, color = Mono.Muted)
                    }
                } else if (ignoredCount > 0) {
                    Box(Modifier.clip(CircleShape).background(Mono.StatusOkBg).padding(horizontal = 7.dp, vertical = 2.dp)) {
                        Text("AI 去噪 $ignoredCount 份", fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = Mono.StatusOkFg)
                    }
                } else if (hasWebEvidence) {
                    Box(Modifier.clip(CircleShape).background(Mono.StatusOkBg).padding(horizontal = 7.dp, vertical = 2.dp)) {
                        Text("含联网出处", fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = Mono.StatusOkFg)
                    }
                }
            }
            Row(
                Modifier.clip(CircleShape).background(Mono.Slot).padding(2.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                listOf(false to "实付", true to "单价").forEach { (isUnit, label) ->
                    val on = unitMode == isUnit
                    Box(
                        Modifier
                            .clip(CircleShape)
                            .background(if (on) Mono.White else Mono.Slot)
                            .clickable { unitMode = isUnit }
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                    ) {
                        Text(
                            label,
                            fontSize = 11.sp,
                            fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (on) Mono.Black else Mono.Muted,
                        )
                    }
                }
            }
        }

        val visibleProducts = if (showAllProducts) products else products.take(4)
        val chunkSize = if (visibleProducts.size == 1) 1 else 2
        visibleProducts.chunked(chunkSize).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { product ->
                    val priceAnchor = product.sources("价格").firstOrNull()
                    val priceMinor = remember(product.priceYuan, priceAnchor?.quote) {
                        product.priceYuan?.let {
                            runCatching {
                                BigDecimal.valueOf(it).movePointRight(2).setScale(0, RoundingMode.HALF_UP).longValueExact()
                            }.getOrNull()?.takeIf { v -> v > 0L }
                        } ?: priceAnchor?.quote?.let(::parsePriceMinorOrNull)
                    }
                    val overBudget = liveBudgetMinor != null && priceMinor != null && priceMinor > liveBudgetMinor
                    val overYuan = if (overBudget) {
                        BigDecimal.valueOf(priceMinor!! - liveBudgetMinor!!, 2).stripTrailingZeros().toPlainString()
                    } else null
                    val unitText = remember(priceMinor, product.unitBasisQty, product.unitBasisUnit, product.values) {
                        if (priceMinor != null && product.unitBasisQty != null && product.unitBasisQty > 0.0 && !product.unitBasisUnit.isNullOrBlank()) {
                            runCatching {
                                val per = BigDecimal.valueOf(priceMinor, 2)
                                    .divide(BigDecimal.valueOf(product.unitBasisQty), 2, RoundingMode.HALF_UP)
                                    .stripTrailingZeros()
                                    .toPlainString()
                                "¥$per/${product.unitBasisUnit}"
                            }.getOrNull()
                        } else {
                            computeUnitPriceLabel(priceMinor, product.values.values.joinToString(" ") { it.quote })
                        }
                    }
                    Column(
                        Modifier
                            .weight(1f)
                            .alpha(if (overBudget) 0.56f else 1f)
                            .ceramicSubcard(12)
                            .padding(11.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                product.title,
                                Modifier.weight(1f).clickable { inspect = product to "价格" },
                                fontSize = if (elderMode) 15.sp else 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = Mono.Black,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val (bg, fg, tag) = when {
                                overBudget -> Triple(Mono.ClayTint, Mono.Clay, "! 超¥$overYuan")
                                liveBudgetMinor != null && priceMinor != null -> Triple(Mono.StatusOkBg, Mono.StatusOkFg, "✓ 预算内")
                                priceMinor != null -> Triple(Mono.StatusOkBg, Mono.StatusOkFg, "✓ 有据")
                                else -> Triple(Mono.Slot, Mono.Muted, "待看价")
                            }
                            Box(Modifier.clip(CircleShape).background(bg).padding(horizontal = 6.dp, vertical = 2.dp)) {
                                Text(tag, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = fg, style = TextStyle(fontFeatureSettings = "tnum"))
                            }
                        }
                        Text(
                            text = if (unitMode && unitText != null) unitText else if (priceMinor != null) {
                                "¥" + BigDecimal.valueOf(priceMinor, 2).stripTrailingZeros().toPlainString()
                            } else "待确认",
                            modifier = Modifier.clickable { inspect = product to "价格" },
                            fontSize = if (elderMode) 21.sp else 18.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = if (overBudget) Mono.Muted else Mono.Black,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        nonPriceKeys.forEach { key ->
                            HorizontalDivider(thickness = 0.5.dp, color = Mono.Border)
                            val hit = product.sources(key).firstOrNull()
                            val web = b.webSpecFor(product.key, key)
                            val specStatus = product.specStatuses[key]
                            val isAmbiguous = hit != null && specStatus == "AMBIGUOUS"
                            val verifiedWeb = web != null && (!web.sourceUrl.isNullOrBlank() || web.origin == FactOrigin.EXTERNAL_VERIFIED)
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { inspect = product to key }
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(key, fontSize = 11.sp, color = Mono.Muted, maxLines = 1)
                                Text(
                                    text = when {
                                        isAmbiguous -> "⚠ " + hit!!.quote.take(11)
                                        hit != null -> "✓ " + hit.quote.take(12)
                                        verifiedWeb -> "✓ " + web!!.value.take(12)
                                        web != null -> web.value.take(12)
                                        else -> "! 待问"
                                    },
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = when {
                                        isAmbiguous -> Mono.Clay
                                        hit != null || verifiedWeb -> Mono.StatusOkFg
                                        web != null -> Mono.BlackSoft
                                        else -> Mono.Clay
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
                if (chunkSize == 2 && pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }

        if (!historical) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (products.size > 4) {
                    Pill(if (showAllProducts) "收起" else "展开全部 ${products.size} 款", false) {
                        showAllProducts = !showAllProducts
                    }
                }
                if (products.size >= 2) Pill("完整参数表 ›", false) { b.compare() }
                if (!b.webLookupBusy) {
                    Pill("联网查公开规格", false) {
                        val eng = app?.engine ?: return@Pill
                        lookupScope.launch {
                            b.fetchMissingPublicSpecs(eng, force = true)
                            if (b.webSpecs.isEmpty()) {
                                Toast.makeText(context, "暂无可补查的公开规格，请先配置模型或检查网络", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }
                if (!b.aiExtracting) {
                    Pill("AI 重提", false) {
                        val eng = app?.engine ?: return@Pill
                        lookupScope.launch { b.runAiExtract(eng, sessionTitle, force = true) }
                    }
                }
            }
        }
    }

    inspect?.let { (product, key) ->
        val refs = product.sources(key)
        val web = b.webSpecFor(product.key, key)
        val aiProd = snapshot?.products?.firstOrNull { it.productId == product.key }
        val aiEntry = aiProd?.specs?.get(key)
        val rawQuote = if (key == "价格") aiProd?.priceQuote else aiEntry?.quote
        val isAmbiguous = aiEntry?.status == "AMBIGUOUS" || product.specStatuses[key] == "AMBIGUOUS"
        val riskNote = aiEntry?.riskNote?.takeIf { it.isNotBlank() } ?: product.specRiskNotes[key]?.takeIf { it.isNotBlank() }
        val matchedAsk = snapshot?.askQuestions?.firstOrNull { q ->
            (q.productName.isBlank() || q.productName.contains(product.title.take(4)) || product.title.contains(q.productName.take(4))) &&
                (q.question.contains(key) || q.why.contains(key) || (!rawQuote.isNullOrBlank() && q.why.contains(rawQuote.take(4))))
        }?.question
        ModalBottomSheet(onDismissRequest = { inspect = null }, containerColor = Mono.SheetBg) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("${product.title} · $key", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Mono.Black)
                if (refs.isNotEmpty()) {
                    refs.forEach { a ->
                        Column(Modifier.fillMaxWidth().insetSlot(12).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    Modifier
                                        .clip(CircleShape)
                                        .background(if (isAmbiguous) Mono.ClayTint else Mono.StatusOkBg)
                                        .padding(horizontal = 8.dp, vertical = 2.dp),
                                ) {
                                    Text(
                                        if (isAmbiguous) "⚠ 表述偏泛 · 建议向客服核实" else "AI 提纯 · 真实原材依据",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (isAmbiguous) Mono.Clay else Mono.StatusOkFg,
                                    )
                                }
                                Text("来源 #${a.materialId}", fontSize = 11.sp, color = Mono.Muted)
                            }
                            Text(a.quote, color = Mono.Black, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            if (!rawQuote.isNullOrBlank() && rawQuote != a.quote) {
                                Text("原文摘录：$rawQuote", color = Mono.Muted, fontSize = 12.sp, lineHeight = 18.sp)
                            }
                            Pill("定位原图 / 原文 ›", true) { inspect = null; b.evidence(a) }
                        }
                    }
                }
                if (isAmbiguous || !riskNote.isNullOrBlank()) {
                    val followUp = matchedAsk ?: buildString {
                        append("你好，关于「${product.title}」的$key")
                        val excerpt = rawQuote ?: refs.firstOrNull()?.quote
                        if (!excerpt.isNullOrBlank()) append("，商详写了「$excerpt」")
                        append("，请问具体材质成分、认证等级或质保标准是怎样的？")
                    }
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Mono.ClayTint)
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            "核查提醒（结合当前价位与品类常识）",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = Mono.Clay,
                        )
                        Text(
                            riskNote ?: "商详表述较宽泛，建议向客服确认具体材质、等级或质保标准。",
                            fontSize = 12.5.sp,
                            lineHeight = 19.sp,
                            color = Mono.BlackSoft,
                        )
                        Pill("复制针对性追问") {
                            clipboard.setText(AnnotatedString(followUp))
                            Toast.makeText(context, "已复制客服追问话术", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
                if (web != null) {
                    Column(Modifier.fillMaxWidth().insetSlot(12).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.clip(CircleShape).background(Mono.StatusOkBg).padding(horizontal = 8.dp, vertical = 2.dp)) {
                            Text(
                                if (!web.sourceUrl.isNullOrBlank()) "联网核实 · 附明确出处" else "公开参数参考",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Mono.StatusOkFg,
                            )
                        }
                        Text(web.value, color = Mono.Black, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        web.sourceUrl?.let { url ->
                            Text("引用出处：$url", color = Mono.Muted, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Pill("复制出处链接") {
                                clipboard.setText(AnnotatedString(url))
                                Toast.makeText(context, "已复制引用出处链接", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }
                if (refs.isEmpty() && web == null) {
                    Column(Modifier.fillMaxWidth().insetSlot(12).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            if (isPublicSpecKey(key)) "材料中未写清此公开参数，可点「联网查公开规格」补齐并保留出处。"
                            else "该项属于商家店铺承诺（材料中未写清），建议直接复制问法向客服确认。",
                            color = Mono.BlackSoft,
                            fontSize = 13.sp,
                        )
                        val firstMid = product.materialIds.firstOrNull()
                        if (firstMid != null) {
                            Pill("查看该商品原材 ›") {
                                inspect = null
                                b.evidence(Anchor(firstMid, null, product.title))
                            }
                        }
                    }
                }
                if (!historical) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Pill("让 AI 解读", true) {
                            inspect = null
                            val basis = refs.firstOrNull()?.quote ?: web?.value
                            b.ask("请解读「${product.title}」的$key" + (basis?.let { "（依据：$it）" } ?: "，帮我写一句问客服的话。"))
                        }
                    }
                }
            }
        }
    }
}
