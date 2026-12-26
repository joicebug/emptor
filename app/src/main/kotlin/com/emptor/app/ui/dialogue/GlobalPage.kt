package com.emptor.app.ui.dialogue

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.emptor.app.EmptorApplication
import com.emptor.app.R
import com.emptor.app.entry.*
import com.emptor.app.ui.components.*
import com.emptor.app.ui.navigation.*
import com.emptor.engine.api.SessionInfo
import kotlinx.coroutines.*

internal class GlobalConversation {
    var draft by mutableStateOf("")
    var online by mutableStateOf(false)
    var busy by mutableStateOf(false)
    val turns = mutableStateListOf<Pair<String,GlobalAnswer>>()
    private var job: Job? = null

    fun reset() {
        job?.cancel()
        busy=false
        draft=""
        turns.clear()
    }

    fun send(scope:CoroutineScope, app:EmptorApplication) {
        val q=draft.trim()
        if(q.isEmpty() || busy) return
        val previous=turns.lastOrNull()?.first.orEmpty()
        val useModel=online
        draft=""
        busy=true
        turns.add(q to GlobalAnswer("正在查找相关记录…",emptyList()))
        job=scope.launch {
            val answer=try { askGlobal(app,q,previous,useModel) }
                catch(e:CancellationException) { throw e }
                catch(e:Exception) { GlobalAnswer("读取失败，请稍后重新发送。",emptyList()) }
            ensureActive()
            turns[turns.lastIndex]=q to answer
            busy=false
        }
    }
}

@Composable
private fun FloatButton(label:String, icon:String, click:()->Unit) {
    IconButton(onClick=click,modifier=Modifier.glass().semantics { contentDescription=label }) {
        Text(icon,color=Color.Black,fontSize=23.sp)
    }
}

@Composable
internal fun GlobalPage(chat:GlobalConversation,scope:CoroutineScope,history:List<SessionInfo>,
    keyboard:Boolean,select:(MainTab)->Unit,open:(String)->Unit,create:()->Unit,memory:()->Unit) {
    val app=LocalContext.current.applicationContext as EmptorApplication
    val focus=LocalFocusManager.current
    val scroll=rememberLazyListState()
    FullScreenFeatureDrawer("",emptyList(),"",{},panel={ close ->
        var query by remember { mutableStateOf("") }
        Column(Modifier.fillMaxSize().navigationBarsPadding().padding(18.dp)) {
            Text("我的会话",fontSize=27.sp,fontWeight=FontWeight.Bold,fontFamily=FontFamily.Serif)
            Spacer(Modifier.height(24.dp))
            Text("全局掌控每一笔交易",color=Color.Gray)
            LazyColumn(Modifier.weight(1f)) {
                val matches=history.filter { it.title.contains(query,true) }.sortedByDescending { it.createdAt }
                if(matches.isEmpty()) item { Text(if(query.isBlank()) "还没有会话" else "未找到会话",Modifier.padding(vertical=18.dp),color=Color.Gray) }
                items(matches,key={ it.sessionId }) { row ->
                    Text(row.title.ifBlank { "未命名会话" },Modifier.fillMaxWidth().clickable { close();open(row.sessionId) }.padding(vertical=16.dp),maxLines=2,overflow=TextOverflow.Ellipsis,fontSize=17.sp)
                }
                item {
                    TextButton(onClick={close();memory()}) { Text("个人记忆") }
                    TextButton(onClick={close();create()}) { Text("＋ 新建会话") }
                }
            }
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                FloatButton("设置","⚙"){close();select(MainTab.SESSION)}
                BasicTextField(query,{query=it},Modifier.weight(1f).glass().padding(15.dp),singleLine=true,
                    decorationBox={ field -> Box { if(query.isEmpty()) Text("搜索会话",color=Color.Gray);field() } })
                FloatButton("新聊天","＋"){chat.reset();close()}
            }
        }
    }) {
        val reveal=LocalOpenFeatureDrawer.current
        val visible=LocalFeatureDrawerVisible.current
        LaunchedEffect(visible) { if(visible) focus.clearFocus() }
        Column(Modifier.fillMaxSize().background(Color.White)) {
            Row(Modifier.fillMaxWidth().padding(16.dp,10.dp),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
                FloatButton("打开侧栏","☰",reveal)
                if(chat.turns.isNotEmpty()) Text("全局聊天",fontWeight=FontWeight.SemiBold)
                Spacer(Modifier.size(48.dp))
            }
            if(chat.turns.isEmpty()) {
                Column(Modifier.weight(1f).fillMaxWidth(),verticalArrangement=Arrangement.Center,horizontalAlignment=Alignment.CenterHorizontally) {
                    Image(painterResource(R.drawable.emptor_logo),"交易有据",Modifier.size(if(keyboard) 54.dp else 100.dp))
                    Text("交易有据",fontFamily=FontFamily.Serif,fontWeight=FontWeight.Bold,fontSize=27.sp)
                    if(!keyboard) Text("今天想买什么？",Modifier.padding(top=8.dp),color=Color.DarkGray)
                }
            } else {
                LaunchedEffect(chat.turns.size,chat.busy) { scroll.scrollToItem(chat.turns.lastIndex) }
                LazyColumn(Modifier.weight(1f).fillMaxWidth(),state=scroll,contentPadding=PaddingValues(18.dp)) {
                    items(chat.turns.toList()) { (q,a) ->
                        Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(14.dp)) {
                            Text(q,Modifier.align(Alignment.End).background(Color(0xFFF3F3F4),RoundedCornerShape(20.dp)).padding(14.dp))
                            Text(a.text,fontSize=17.sp,lineHeight=26.sp)
                            a.sources.filter { source -> history.any { it.sessionId==source.id } }.forEach { source ->
                                Column(Modifier.fillMaxWidth().glass(18).clickable { open(source.id) }.padding(15.dp)) {
                                    Text(source.title+"  ›",fontWeight=FontWeight.SemiBold)
                                    Text(source.detail,maxLines=4,overflow=TextOverflow.Ellipsis,color=Color.DarkGray)
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                }
            }
            var options by remember { mutableStateOf(false) }
            var plugins by remember { mutableStateOf(false) }
            Column(Modifier.padding(horizontal=16.dp,vertical=6.dp)) {
                if(plugins) ChatPluginSheet { plugins=false }
                if(options) {
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                        Text("模型回答 · 发送问题和相关会话的脱敏摘要",Modifier.weight(1f),fontSize=13.sp)
                        Switch(chat.online,{chat.online=it})
                    }
                    TextButton(onClick=create){Text("新建会话")}
                }
                Composer(chat.draft,{chat.draft=it.take(3000)},{plugins=!plugins},!chat.busy && chat.draft.isNotBlank(),plugins=plugins,closePlugins={plugins=false},expanded=keyboard,send={
                    options=false
                    plugins=false
                    chat.send(scope,app)
                })
            }
            if(!keyboard) BottomDock(selected=MainTab.CHAT,onSelect=select)
        }
    }
}
