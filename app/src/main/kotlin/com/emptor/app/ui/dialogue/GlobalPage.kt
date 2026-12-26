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
import com.emptor.engine.api.BuyerTarget
import com.emptor.engine.api.SessionInfo
import com.emptor.engine.api.SuggestedPlan
import kotlinx.coroutines.*

internal class GlobalConversation {
    var draft by mutableStateOf("")
    var online by mutableStateOf(true)
    var buyerTarget by mutableStateOf(BuyerTarget.SELF)
    var busy by mutableStateOf(false)
    val turns = mutableStateListOf<Pair<String, GlobalAnswer>>()
    private var restored = false
    private var job: Job? = null

    fun restore(app: EmptorApplication) {
        if (restored) return
        restored = true
        val saved = loadGlobalHistory(app)
        if (saved.isNotEmpty() && turns.isEmpty()) {
            saved.forEach { turns.add(it.question to it.answer) }
            buyerTarget = saved.last().buyerTarget
        }
    }

    fun reset(app: EmptorApplication? = null) {
        job?.cancel()
        busy = false
        draft = ""
        turns.clear()
        app?.let(::clearGlobalHistory)
    }

    fun send(scope: CoroutineScope, app: EmptorApplication, onSessionCreated: (String) -> Unit = {}) {
        val q = draft.trim()
        if (q.isEmpty() || busy) return
        val previous = turns.lastOrNull()?.first.orEmpty()
        val useModel = online
        val target = buyerTarget
        draft = ""
        busy = true
        turns.add(q to GlobalAnswer("正在检索本地 RAG 并整理回答…", emptyList()))
        job = scope.launch {
            val answer = try {
                askGlobal(app, q, previous, useModel, target)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                GlobalAnswer("读取失败，请稍后重新发送。", emptyList())
            }
            ensureActive()
            turns[turns.lastIndex] = q to answer
            answer.createdSession?.let { onSessionCreated(it.sessionId) }
            busy = false
        }
    }
}

@Composable
private fun FloatButton(label: String, icon: String, click: () -> Unit) {
    IconButton(onClick = click, modifier = Modifier.glass().semantics { contentDescription = label }) {
        Text(icon, color = Color.Black, fontSize = 23.sp)
    }
}

@Composable
internal fun GlobalPage(
    chat: GlobalConversation,
    scope: CoroutineScope,
    history: List<SessionInfo>,
    keyboard: Boolean,
    select: (MainTab) -> Unit,
    open: (String) -> Unit,
    openChat: (String) -> Unit,
    onSessionsChanged: (String) -> Unit,
    create: () -> Unit,
    createPlan: (SuggestedPlan, Boolean) -> Unit,
    purchases: () -> Unit,
    memory: () -> Unit,
) {
    val app = LocalContext.current.applicationContext as EmptorApplication
    val focus = LocalFocusManager.current
    val scroll = rememberLazyListState()
    LaunchedEffect(app) { chat.restore(app) }

    FullScreenFeatureDrawer("", emptyList(), "", {}, panel = { close ->
        var query by remember { mutableStateOf("") }
        Column(Modifier.fillMaxSize().navigationBarsPadding().padding(18.dp)) {
            Text("我的会话", fontSize = 27.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Serif)
            Spacer(Modifier.height(24.dp))
            Text("全局掌控每一笔交易", color = Color.Gray)
            LazyColumn(Modifier.weight(1f)) {
                val matches = history.filter { it.title.contains(query, true) }.sortedByDescending { it.createdAt }
                if (matches.isEmpty()) item {
                    Text(
                        if (query.isBlank()) "还没有会话" else "未找到会话",
                        Modifier.padding(vertical = 18.dp),
                        color = Color.Gray,
                    )
                }
                items(matches, key = { it.sessionId }) { row ->
                    Text(
                        row.title.ifBlank { "未命名会话" },
                        Modifier.fillMaxWidth().clickable { close(); openChat(row.sessionId) }.padding(vertical = 16.dp),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        fontSize = 17.sp,
                    )
                }
                item {
                    TextButton(onClick = { close(); purchases() }) { Text("已购与交付核验") }
                    TextButton(onClick = { close(); memory() }) { Text("个人记忆与 RAG 授权") }
                    TextButton(onClick = { close(); create() }) { Text("＋ 新建商品会话") }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FloatButton("设置", "⚙") { close(); select(MainTab.SESSION) }
                BasicTextField(
                    query,
                    { query = it },
                    Modifier.weight(1f).glass().padding(15.dp),
                    singleLine = true,
                    decorationBox = { field -> Box { if (query.isEmpty()) Text("搜索会话", color = Color.Gray); field() } },
                )
                FloatButton("新聊天", "＋") { chat.reset(app); close() }
            }
        }
    }) {
        val reveal = LocalOpenFeatureDrawer.current
        val visible = LocalFeatureDrawerVisible.current
        LaunchedEffect(visible) { if (visible) focus.clearFocus() }
        Column(Modifier.fillMaxSize().background(Color.White)) {
            Row(
                Modifier.fillMaxWidth().padding(16.dp, 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FloatButton("打开侧栏", "☰", reveal)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilterChip(
                        selected = chat.buyerTarget == BuyerTarget.SELF,
                        onClick = {
                            chat.buyerTarget = if (chat.buyerTarget == BuyerTarget.SELF) BuyerTarget.OTHER else BuyerTarget.SELF
                        },
                        label = {
                            Text(
                                if (chat.buyerTarget == BuyerTarget.SELF) "本人 · 启用记忆" else "替他人 · 隔离记忆",
                                fontSize = 12.sp,
                            )
                        },
                    )
                    FilterChip(
                        selected = chat.online,
                        onClick = { chat.online = !chat.online },
                        label = { Text(if (chat.online) "模型+RAG" else "仅本机RAG", fontSize = 12.sp) },
                    )
                }
            }
            if (chat.turns.isEmpty()) {
                Column(
                    Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Image(painterResource(R.drawable.emptor_logo), "交易有据", Modifier.size(if (keyboard) 54.dp else 100.dp))
                    Text("交易有据", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 27.sp)
                    if (!keyboard) Text("今天想买什么？", Modifier.padding(top = 8.dp), color = Color.DarkGray)
                }
            } else {
                LaunchedEffect(chat.turns.size, chat.busy) { scroll.scrollToItem(chat.turns.lastIndex) }
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = scroll, contentPadding = PaddingValues(18.dp)) {
                    itemsIndexed(chat.turns.toList()) { index, (q, a) ->
                        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            Text(
                                q,
                                Modifier.align(Alignment.End)
                                    .background(Color(0xFFF3F3F4), RoundedCornerShape(20.dp))
                                    .padding(14.dp),
                            )
                            Text(a.text, fontSize = 17.sp, lineHeight = 26.sp)
                            a.createdSession?.let { card ->
                                Column(
                                    Modifier.fillMaxWidth().glass(20).clickable { openChat(card.sessionId) }.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text("已为你建立「${card.title}」聊天会话", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                                    if (card.preview.isNotBlank()) {
                                        Text(
                                            card.preview,
                                            fontSize = 14.sp,
                                            lineHeight = 20.sp,
                                            color = Color.DarkGray,
                                            maxLines = 3,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Button(
                                        onClick = { openChat(card.sessionId) },
                                        colors = ButtonDefaults.buttonColors(containerColor = Color.Black),
                                    ) {
                                        Text("进入聊天会话 ›")
                                    }
                                }
                            }
                            if (a.createdSession == null) a.suggestedPlan?.let { plan ->
                                Column(
                                    Modifier.fillMaxWidth().glass(20).padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text("新建购物计划 · ${plan.title}", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                                    val meta = listOfNotNull(
                                        plan.budgetMinor?.let { "预算 ≤ ${plan.currency} ${java.math.BigDecimal.valueOf(it, 2).stripTrailingZeros().toPlainString()}" },
                                        plan.requiredConditions.joinToString(" · ").takeIf { it.isNotBlank() },
                                    ).joinToString(" · ")
                                    if (meta.isNotBlank()) {
                                        Text(meta, fontSize = 13.sp, color = Color.DarkGray)
                                    }
                                    plan.nextSteps.forEachIndexed { idx, step ->
                                        Text("${idx + 1}. $step", fontSize = 14.sp, lineHeight = 20.sp, color = Color(0xFF333333))
                                    }
                                    if (index != chat.turns.lastIndex) {
                                        Text("历史计划建议", color = Color.DarkGray, fontSize = 13.sp)
                                    } else Row(
                                        Modifier.fillMaxWidth().padding(top = 4.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Button(
                                            onClick = { createPlan(plan, false) },
                                            colors = ButtonDefaults.buttonColors(containerColor = Color.Black),
                                        ) {
                                            Text("建立「${plan.title}」会话")
                                        }
                                        TextButton(onClick = { createPlan(plan, true) }) {
                                            Text("建计划并开自动采集 ›")
                                        }
                                    }
                                }
                            }
                            a.sources.forEach { source ->
                                val canOpen = history.any { it.sessionId == source.sessionId }
                                Column(
                                    Modifier.fillMaxWidth().glass(18)
                                        .then(if (canOpen) Modifier.clickable { open(source.sessionId) } else Modifier)
                                        .padding(15.dp),
                                ) {
                                    Text(
                                        source.title + if (canOpen) "  ›" else "",
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        source.detail,
                                        maxLines = 4,
                                        overflow = TextOverflow.Ellipsis,
                                        color = Color.DarkGray,
                                    )
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                }
            }
            var plugins by remember { mutableStateOf(false) }
            Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                if (plugins) {
                    ChatPluginSheet(
                        online = chat.online,
                        onToggleOnline = { chat.online = it },
                        onSearchHint = {
                            plugins = false
                            if (chat.draft.isBlank()) chat.draft = "查一下我之前买过或看过的同类商品"
                        },
                        onCompare = {
                            plugins = false
                            create()
                        },
                        onPurchases = {
                            plugins = false
                            purchases()
                        },
                        onMemory = {
                            plugins = false
                            memory()
                        },
                        onDismiss = { plugins = false },
                    )
                }
                Composer(
                    text = chat.draft,
                    change = { chat.draft = it.take(3000) },
                    add = { plugins = !plugins },
                    enabled = !chat.busy && chat.draft.isNotBlank(),
                    plugins = plugins,
                    closePlugins = { plugins = false },
                    expanded = keyboard,
                    send = {
                        plugins = false
                        chat.send(scope, app, onSessionsChanged)
                    },
                )
            }
            if (!keyboard) BottomDock(selected = MainTab.CHAT, onSelect = select)
        }
    }
}
