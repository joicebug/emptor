package com.emptor.app.ui.dialogue

import androidx.compose.foundation.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.emptor.app.EmptorApplication
import com.emptor.app.R
import com.emptor.app.entry.*
import com.emptor.engine.api.MaterialInfo
import kotlinx.coroutines.*
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.ViewModelProvider

internal fun Modifier.glass(radius: Int = 24): Modifier {
    val shape = RoundedCornerShape(radius.dp)
    return shadow(12.dp,shape,ambientColor=Color.Black.copy(.16f),spotColor=Color.Black.copy(.14f))
        .clip(shape).background(Brush.verticalGradient(listOf(Color.White,Color(0xEAF9F9FA),Color(0xDCF4F5F6),Color.White)))
        .border(0.7.dp,Color(0x21000000),shape)
}

@Composable
internal fun Composer(text:String, change:(String)->Unit, add:()->Unit, enabled:Boolean, plugins:Boolean=false, closePlugins:()->Unit={}, send:()->Unit, expanded:Boolean=false) {
    // Expanded (keyboard open): a taller glass card sits directly on the keyboard, controls drop below the field.
    // Collapsed: one compact row with its own scroll, new lines grow upward.
    val focusRequester=remember { FocusRequester() }
    val modelLabel=run {
        val context=LocalContext.current.applicationContext
        val config=com.emptor.engine.config.ModelConfigStore(context).load()
            ?.takeIf { it.runtimeValid() }
            ?: com.emptor.engine.analyze.ModelConfig.fromBuildConfig()?.takeIf { it.runtimeValid() }
        when { config==null -> "未配置模型 · 本机检索"; config.model.isBlank() -> "未配置模型"; else -> config.model }
    }
    if (expanded) {
        Column(Modifier.fillMaxWidth().glass(28).padding(14.dp,10.dp)) {
            BasicTextField(text,change,Modifier.fillMaxWidth().focusRequester(focusRequester).heightIn(min=32.dp,max=140.dp).verticalScroll(rememberScrollState()),maxLines=6,
                textStyle=TextStyle(fontSize=17.sp,color=Color.Black,lineHeight=24.sp),
                decorationBox={ inner -> Box { if(text.isEmpty()) Text("说说你的需求",color=Color.Gray); inner() } })
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                IconButton(onClick=add) { Text(if (plugins) "⌄" else "＋",fontSize=25.sp) }
                Text(modelLabel,Modifier.padding(start=4.dp),fontSize=13.sp,color=Color.Gray,maxLines=1,overflow=TextOverflow.Ellipsis)
                Spacer(Modifier.weight(1f))
                FilledIconButton(onClick=send,enabled=enabled,colors=IconButtonDefaults.filledIconButtonColors(containerColor=Color.Black)) {
                    Text("↑",fontSize=23.sp)
                }
            }
        }
        return
    }
    Column {
        Row(Modifier.fillMaxWidth().glass(32).heightIn(min=48.dp).heightIn(max=168.dp).padding(5.dp),verticalAlignment=Alignment.CenterVertically) {
            IconButton(onClick=add) { Text(if (plugins) "⌄" else "＋",fontSize=25.sp) }
            BasicTextField(text,change,Modifier.weight(1f).heightIn(max=158.dp).verticalScroll(rememberScrollState()),maxLines=6,
                textStyle=TextStyle(fontSize=17.sp,color=Color.Black,lineHeight=24.sp),
                decorationBox={ inner -> Box(Modifier.wrapContentHeight(Alignment.Bottom)) { if(text.isEmpty()) Text("说说你的需求",color=Color.Gray); inner() } })
            FilledIconButton(onClick=send,enabled=enabled,colors=IconButtonDefaults.filledIconButtonColors(containerColor=Color.Black)) {
                Text("↑",fontSize=23.sp)
            }
        }
    }
}

/** Placeholder plugin popup above the composer; each card will bind a project feature later. */
@Composable
internal fun ChatPluginSheet(onDismiss:()->Unit) {
    val plugins = listOf("会话检索" to "跨会话找报价、交付与核对结论", "材料对比" to "选几份材料并排看关键条款",
        "履约追踪" to "已购订单的承诺与实际交付进度", "个人记忆" to "管理授权用于选择的历史经验")
    Column(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=6.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Text("功能插件",Modifier.weight(1f),fontWeight=FontWeight.SemiBold,fontSize=16.sp)
            TextButton(onClick=onDismiss) { Text("收起") }
        }
        LazyRow(Modifier.fillMaxWidth().padding(bottom=6.dp),horizontalArrangement=Arrangement.spacedBy(10.dp),
            contentPadding=PaddingValues(horizontal=2.dp)) {
            items(plugins.size) { i ->
                Column(Modifier.width(150.dp).glass(18).clickable(onClick={}).padding(14.dp),
                    verticalArrangement=Arrangement.spacedBy(6.dp)) {
                    Text(plugins[i].first,fontWeight=FontWeight.SemiBold,fontSize=16.sp)
                    Text(plugins[i].second,fontSize=12.sp,color=Color.DarkGray,lineHeight=17.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
                }
            }
        }
    }
}

internal class ReplyModel : ViewModel() {
    var reply by mutableStateOf<ChatReply?>(null)
    var loading by mutableStateOf(false)
    var failed by mutableStateOf(false)
    private var request: Job? = null
    private var sourceIds = emptyList<String>()

    fun bind(ids:List<String>) {
        if(sourceIds == ids) return
        request?.cancel()
        sourceIds=ids
        reply=null
        failed=false
        loading=false
    }

    fun load(app:EmptorApplication, session:String, ids:List<String>) {
        bind(ids)
        if(loading) return
        loading=true
        failed=false
        request=viewModelScope.launch {
            try { reply=generateCards(app,app.engine,session,ids) }
            catch(e:CancellationException){ throw e }
            catch(e:Exception){ failed=true }
            finally { if(sourceIds==ids) loading=false }
        }
    }
    fun current(ids:List<String>) = reply.takeIf { ids==sourceIds }
}

@Composable
internal fun OutputCards(session:String, rows:List<MaterialInfo>, open:(MaterialInfo)->Unit,
    copy:(String)->Unit, action:(CardKind)->Unit) {
    val app = LocalContext.current.applicationContext as EmptorApplication
    val ids = rows.filter { it.state!="DELETED" }.takeLast(6).map { it.materialId }
    if(ids.isEmpty()) return
    key(session,ids) {
        val owner = generateSequence(LocalContext.current) { (it as? android.content.ContextWrapper)?.baseContext }.filterIsInstance<androidx.activity.ComponentActivity>().first()
        val model = remember(owner, session) { ViewModelProvider(owner)["cards-$session", ReplyModel::class.java] }
        LaunchedEffect(ids) { model.bind(ids) }
        val failed = model.failed
        val reply = model.current(ids)
        Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
            TextButton(enabled=!model.loading,onClick={ model.load(app,session,ids) }) {
                Text(if(model.loading) "正在整理…" else "发送最近 ${ids.size} 份材料的脱敏文本，生成卡片")
            }
            if(failed) Text("未能生成卡片。请检查模型配置和材料识别状态后重试。",color=Color(0xFF994121))
            reply?.let { result ->
                Text(result.lead,fontSize=17.sp,lineHeight=26.sp)
                result.cards.forEach { card ->
                    Column(Modifier.fillMaxWidth().glass().padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        Text(card.kind.label,fontWeight=FontWeight.Bold,fontSize=19.sp)
                        if(card.kind in listOf(CardKind.comparison_table,CardKind.delivery_verify)) {
                            card.facts.chunked(2).forEach { pair ->
                                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                                    pair.forEach { fact ->
                                        Column(Modifier.weight(1f).glass(16).clickable(onClickLabel="查看原文") {
                                            rows.find { it.materialId==fact.id }?.let(open)
                                        }.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                                            Text(fact.label,fontWeight=FontWeight.SemiBold)
                                            Text(fact.quote,fontSize=17.sp)
                                            Text("查看原文 ›",color=Color.DarkGray,fontSize=12.sp)
                                        }
                                    }
                                }
                            }
                        } else card.facts.forEach { fact ->
                            Row(Modifier.fillMaxWidth().clickable(onClickLabel="查看原文"){
                                rows.find { it.materialId==fact.id }?.let(open)
                            }.heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically) {
                                Text(fact.label,Modifier.weight(1f),color=Color.DarkGray)
                                Text(fact.quote,Modifier.weight(2f),fontWeight=FontWeight.Medium)
                                Text("原文 ›",fontSize=12.sp)
                            }
                        }
                        if(card.question.isNotEmpty()) {
                            Text(card.question)
                            TextButton(onClick={copy(card.question)}) { Text("复制问法") }
                        }
                        Button(onClick={action(card.kind)},colors=ButtonDefaults.buttonColors(containerColor=Color.Black)) {
                            Text(when(card.kind) {
                                CardKind.requirement_bar -> "编辑条件"
                                CardKind.comparison_table -> "查看对比"
                                CardKind.confirmation_card -> "补充材料"
                                CardKind.checkout_verify -> "核对并记录已购"
                                CardKind.delivery_verify -> "查看订单与交付"
                                CardKind.memory_hint_banner -> "管理记忆"
                            })
                        }
                    }
                }
            }
        }
    }
}
