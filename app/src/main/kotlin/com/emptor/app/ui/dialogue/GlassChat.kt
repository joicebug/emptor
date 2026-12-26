package com.emptor.app.ui.dialogue

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.*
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
    return shadow(7.dp,shape,ambientColor=Color.Black.copy(.09f),spotColor=Color.Black.copy(.08f))
        .clip(shape).background(Brush.verticalGradient(listOf(Color.White,Color(0xFFF9F9F9),Color.White)))
        .border(0.7.dp,Color(0x21000000),shape)
}

@Composable
internal fun Composer(text:String, change:(String)->Unit, add:()->Unit, enabled:Boolean, send:()->Unit) {
    Row(Modifier.fillMaxWidth().glass(32).padding(5.dp),verticalAlignment=Alignment.CenterVertically) {
        IconButton(onClick=add) { Text("＋",fontSize=25.sp) }
        BasicTextField(text,change,Modifier.weight(1f),maxLines=4,textStyle=TextStyle(fontSize=17.sp,color=Color.Black),
            decorationBox={ inner -> Box { if(text.isEmpty()) Text("说说你的需求",color=Color.Gray); inner() } })
        FilledIconButton(onClick=send,enabled=enabled,colors=IconButtonDefaults.filledIconButtonColors(containerColor=Color.Black)) {
            Text("↑",fontSize=23.sp)
        }
    }
}

@Composable
internal fun Welcome(menu:()->Unit, create:()->Unit, resume:(String)->Unit, plans:()->Unit, memory:()->Unit) {
    var draft by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    Column(Modifier.fillMaxSize().navigationBarsPadding().padding(18.dp),horizontalAlignment=Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            TextButton(onClick=menu,modifier=Modifier.glass()) { Text("我的") }
            TextButton(onClick=create,modifier=Modifier.glass()) { Text("新计划") }
        }
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.Center,horizontalAlignment=Alignment.CenterHorizontally) {
            Image(painterResource(R.drawable.emptor_logo),"交易有据",Modifier.size(108.dp))
            Text("交易有据",fontFamily=FontFamily.Serif,fontSize=31.sp,fontWeight=FontWeight.Bold)
            Text("今天想买什么？",Modifier.padding(top=10.dp),color=Color.DarkGray,fontSize=17.sp)
        }
        Composer(draft,{draft=it},create,true,{resume(draft)})
        Row(Modifier.fillMaxWidth().padding(top=14.dp),horizontalArrangement=Arrangement.SpaceEvenly) {
            TextButton(onClick={resume(draft)},modifier=Modifier.background(Color(0xFFF2F2F2),RoundedCornerShape(28.dp))) { Text("会话") }
            TextButton(onClick=plans) { Text("计划") }
            TextButton(onClick=memory) { Text("记忆") }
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
