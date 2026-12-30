package com.emptor.app.ui.products

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.emptor.app.ui.dialogue.glass
import com.emptor.app.ui.theme.Mono
import com.emptor.engine.api.Anchor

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
    val keys get() = if (choices.initialized) choices.keys else data.initial
    val catalog get() = (keys + data.catalog).distinct()
    val selected get() = data.products.filterNot { it.key in choices.excluded }
    val current get() = choices.copy(keys = keys, initialized = true)

    fun change(next: Interests) {
        choices = next
        store.save(sessionId,next)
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
    Box(Modifier.background(if (active) Mono.Pine else Mono.PineTint, RoundedCornerShape(22.dp))
        .clickable(onClick = click).padding(horizontal=13.dp, vertical=10.dp)) {
        Text(label, color=if (active) Mono.White else Mono.Pine, fontSize=13.sp, fontWeight=FontWeight.Medium)
    }
}

@Composable
private fun ParameterCard(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().glass(22).padding(16.dp), verticalArrangement=Arrangement.spacedBy(10.dp), content=content)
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
            if (!b.ready) Text(if (b.problem) "参数读取失败，请刷新" else "正在读取本次材料…", color=Mono.Muted)
            if (b.data.incomplete) Text("部分原文尚不可读，核对完成后请刷新。", color=Mono.Muted, fontSize=12.sp)
            if (comparing) {
                FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                    b.data.products.forEach { p -> Pill((if (p in products) "✓ " else "＋ ")+p.title, p in products) { include(p) } }
                }
                if (products.size < 2) Text("请选中至少两件有材料的商品。",color=Mono.Muted)
            } else if (chat) {
                FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                    focus.forEach { key -> Pill(if (key in b.choices.required) "★ $key" else key) { editing=true } }
                }
                if (products.isEmpty() && b.ready) Text("添加材料并确认商品归属后，可在这里查看对应原文。",color=Mono.Muted,fontSize=13.sp)
            }
            if (focus.isEmpty()) Text("还没有关注项，可在编辑参数中添加。",color=Mono.Muted)
            if (comparing && products.isNotEmpty()) {
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    Column(Modifier.width(85.dp)) {
                        Text("参数",Modifier.height(52.dp),color=Mono.Muted)
                        shown.forEach { Text(it,Modifier.height(68.dp),maxLines=3,overflow=TextOverflow.Ellipsis,fontSize=13.sp) }
                    }
                    products.forEach { p ->
                        Column(Modifier.width(122.dp).padding(end=8.dp)) {
                            Text(p.title,Modifier.height(52.dp).clickable { b.openProduct(p.key) },maxLines=2,color=Mono.Pine,fontWeight=FontWeight.Bold)
                            shown.forEach { k -> ParameterValue(p,k,Modifier.fillMaxWidth().height(68.dp)) { inspect=p.key to k } }
                        }
                    }
                }
                if (!historical && products.size>=2 && focus.isNotEmpty()) {
                    Pill("让 AI 解释差异 ›",true) { b.ask(b.explanation()) }
                    Text("原文摘录会带入聊天，检查后再发送。",fontSize=12.sp,color=Mono.Muted)
                }
            }
            if (!chat && !comparing) products.forEach { p ->
                Text(p.title,color=Mono.Pine,fontWeight=FontWeight.SemiBold)
                Text("有材料线索 "+focus.count { p.sources(it).isNotEmpty() }+"/"+focus.size, color=Mono.Muted,fontSize=12.sp)
                shown.forEach { k -> ParameterRow(p,k) { inspect=p.key to k } }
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
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text(p.title,Modifier.weight(1f),fontWeight=FontWeight.Bold)
                    Pill("查看参数 ›") { b.openProduct(p.key) }
                }
                shown.forEach { k -> ParameterRow(p,k) { inspect=p.key to k } }
                if (!historical) Pill(if (p in b.selected) "✓ 已加入对比" else "＋ 加入对比") { include(p) }
            }
        }
    }
    if (editing && !historical) ModalBottomSheet(onDismissRequest={editing=false},containerColor=Mono.White,
        sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true)) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(18.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text("编辑关注参数",Modifier.weight(1f),fontWeight=FontWeight.Bold,fontSize=19.sp)
                Pill("完成",true) { editing=false }
            }
            Text("同一会话内共享。必需项缺少原文时，材料页会提醒。",color=Mono.Muted,fontSize=13.sp)
            Row(verticalAlignment=Alignment.CenterVertically) {
                OutlinedTextField(custom,{custom=it.take(24)},Modifier.weight(1f),singleLine=true,placeholder={Text("自定义参数")})
                TextButton(onClick={val k=custom.trim();if(k.isNotEmpty()&&k !in focus)select(k);custom=""}) { Text("添加") }
            }
            (focus+suggested).distinct().forEach { k ->
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).clickable { select(k) }) {
                        Text((if(k in focus)"✓  " else "＋  ")+k,color=Mono.Pine,fontWeight=FontWeight.SemiBold)
                        Text(b.data.reasons[k].orEmpty().ifBlank { reason(k) },color=Mono.Muted,fontSize=12.sp)
                    }
                    Pill(if(k in b.choices.required)"★ 必需" else "设为必需",k in b.choices.required) { b.change(b.current.requireKey(k)) }
                }
            }
        }
    }
    inspect?.let { (id,k) ->
        val p=b.data.products.find { it.key==id } ?: return@let
        val refs=p.sources(k)
        ModalBottomSheet(onDismissRequest={inspect=null},containerColor=Mono.White) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                Text(p.title+" · "+k,fontSize=18.sp,fontWeight=FontWeight.Bold)
                Text(b.data.reasons[k].orEmpty().ifBlank { reason(k) },color=Mono.Muted)
                if(refs.isEmpty())Text("暂未找到相关原文，可向商家询问这一档的「$k」。")
                refs.forEach { a ->
                    Text(a.quote)
                    Pill("查看原文 ›") { inspect=null;b.evidence(a) }
                }
                if(!historical) {
                    Pill(if(k in focus)"取消关注" else "＋ 加入关注") { select(k);inspect=null }
                    Pill("继续追问",true) {
                        inspect=null
                        val evidence=refs.firstOrNull()?.quote?.take(120)
                        b.ask("「"+p.title+"」的"+k+"怎么样？"+(evidence?.let { "材料写着「$it」，请解释并说明还需核实什么。" } ?: "材料尚未找到，请帮我整理问商家的话。"))
                    }
                }
            }
        }
    }
}

@Composable
private fun ParameterRow(p: ParameterProduct, key: String, click: ()->Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick=click),verticalAlignment=Alignment.CenterVertically) {
        Text(key,Modifier.weight(0.4f),fontSize=14.sp)
        ParameterValue(p,key,Modifier.weight(0.6f),click)
    }
}

@Composable
private fun ParameterValue(p: ParameterProduct, key: String, modifier: Modifier, click: ()->Unit) {
    val hits=remember(p,key) { p.sources(key) }
    Column(modifier.clickable(onClick=click)) {
        Text(hits.firstOrNull()?.quote ?: "暂未找到 ›",color=if(hits.isEmpty()) Mono.Muted else Mono.Pine,
            fontSize=13.sp,lineHeight=17.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
        if(hits.isNotEmpty())Text(if(key in p.values)"材料原文 ›" else "原文匹配 · "+hits.size+" 条 ›",fontSize=11.sp,color=Mono.Muted)
    }
}
