package com.emptor.app.ui.dialogue

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.emptor.app.EmptorApplication
import com.emptor.app.ui.theme.Mono
import com.emptor.app.ui.session.sessionDisplayTitles
import com.emptor.app.ui.session.directoryTime
import java.time.*
import com.emptor.app.entry.*
import com.emptor.app.ui.components.*
import com.emptor.app.ui.navigation.*
import com.emptor.engine.api.BuyerTarget
import com.emptor.engine.api.SessionInfo
import com.emptor.engine.api.SuggestedPlan
import kotlinx.coroutines.*

internal class GlobalConversation {
    val scroll = LazyListState()
    var displayedTurns = 0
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
        displayedTurns = 0
        turns.clear()
        app?.let(::clearGlobalHistory)
    }

    fun send(scope: CoroutineScope, app: EmptorApplication, onSessionCreated: (String) -> Unit = {}, newQuestion: String? = null) {
        val q = (newQuestion ?: draft).trim()
        if (q.isEmpty() || busy) return
        val previous = if (newQuestion == null) turns.lastOrNull()?.first.orEmpty() else ""
        val useModel = online && !app.engine.currentModelName().isNullOrBlank()
        val target = buyerTarget
        if (newQuestion == null) draft = ""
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
            answer.createdSession?.let {
                val initial = com.emptor.app.ui.products.initialInterests(q)
                if (initial.initialized) com.emptor.app.ui.products.InterestStore(app).save(it.sessionId,initial)
                onSessionCreated(it.sessionId)
            }
            busy = false
        }
    }
}

@Composable
internal fun ModeBadge(label: String, isolated: Boolean = false, local: Boolean = false, click: () -> Unit) {
    val ink = if (isolated) Mono.Clay else if (local) Mono.Muted else Mono.Pine
    val fill = if (isolated) Mono.ClayTint else if (local) Mono.Subtle else Mono.PineTint
    val edge = if (isolated) Mono.Clay.copy(alpha = 0.22f) else if (local) Mono.Border else Mono.Mint
    val shape = RoundedCornerShape(50)
    Row(Modifier.clip(shape).background(fill, shape).border(0.75.dp, edge, shape).clickable(onClick = click)
        .padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(Modifier.size(5.dp).background(ink, CircleShape))
        Text(label, color = ink, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun GlobalPage(
    chat: GlobalConversation,
    scope: CoroutineScope,
    history: List<SessionInfo>,
    keyboard: Boolean,
    select: (MainTab) -> Unit,
    configure: () -> Unit,
    openChat: (String) -> Unit,
    onSessionsChanged: (String) -> Unit,
    create: () -> Unit,
    createPlan: (SuggestedPlan, Boolean) -> Unit,
    purchases: () -> Unit,
    memory: () -> Unit,
) {
    val app = LocalContext.current.applicationContext as EmptorApplication
    val focus = LocalFocusManager.current
    val scroll = chat.scroll
    var configured by remember { mutableStateOf(!app.engine.currentModelName().isNullOrBlank()) }
    var statusTip by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(app) {
        configured = !app.engine.currentModelName().isNullOrBlank()
        chat.restore(app)
    }
    LaunchedEffect(statusTip) {
        if (statusTip != null) {
            delay(1600)
            statusTip = null
        }
    }

    FullScreenFeatureDrawer("", emptyList(), "", {}, panel = { close ->
        var query by remember { mutableStateOf("") }
        Column(Modifier.fillMaxSize().navigationBarsPadding().padding(18.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text("我的会话", Modifier.weight(1f), fontSize=25.sp, fontWeight=FontWeight.Bold)
                ToolIcon(Mark.Plus,"新对话") { chat.reset(app); close() }
            }
            Row(Modifier.fillMaxWidth().padding(vertical=12.dp).background(Mono.Subtle,RoundedCornerShape(16.dp))
                .padding(12.dp), verticalAlignment=Alignment.CenterVertically) {
                LineIcon(Mark.Search, Mono.Muted)
                BasicTextField(query, { query = it }, Modifier.weight(1f).padding(start=8.dp), singleLine=true,
                    textStyle=MaterialTheme.typography.bodyMedium,
                    decorationBox = { field -> Box { if (query.isEmpty()) Text("搜索会话", color=Mono.Muted); field() } })
            }
            val titles = sessionDisplayTitles(history)
            val today = LocalDate.now()
            val groups = history.filter { titles[it.sessionId].orEmpty().contains(query.trim(),true) }
                .sortedByDescending { it.createdAt }.groupBy {
                    when (Instant.ofEpochMilli(it.createdAt).atZone(ZoneId.systemDefault()).toLocalDate()) {
                        today -> "今天"
                        today.minusDays(1) -> "昨天"
                        else -> "更早"
                    }
                }
            LazyColumn(Modifier.weight(1f)) {
                if (groups.isEmpty()) item { Text(if (query.isBlank()) "还没有会话" else "未找到会话", color=Mono.Muted) }
                groups.forEach { (date, sessions) ->
                    item { Text(date,Modifier.padding(vertical=10.dp), fontSize=13.sp,color=Mono.Pine) }
                    items(sessions, key={ it.sessionId }) { row ->
                        Column(Modifier.fillMaxWidth().padding(bottom=6.dp).background(Mono.Canvas,RoundedCornerShape(16.dp))
                            .clickable { close(); openChat(row.sessionId) }.padding(12.dp)) {
                            Text(titles.getValue(row.sessionId),fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis)
                            val meta = if (row.endedAt != null) "已结束" else "${row.groupCount} 个商品 · ${row.pendingCount} 待确认"
                            Text(directoryTime(row.createdAt) + " · " + meta, color=Mono.Muted,fontSize=12.sp)
                        }
                    }
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp), thickness = 0.5.dp, color = Mono.Border)
            listOf(
                Triple(Mark.Order, "已购与交付核验", purchases),
                Triple(Mark.Shield, "个人记忆 · 下次提醒", memory),
                Triple(Mark.Plus, "新建商品会话", create),
                Triple(Mark.Sliders, "个性与设置", { select(MainTab.SESSION) }),
            ).forEach { (icon, label, action) ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { close(); action() }
                        .padding(horizontal = 6.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        Modifier.size(32.dp).clip(RoundedCornerShape(10.dp)).background(Mono.PineTint),
                        contentAlignment = Alignment.Center,
                    ) { LineIcon(icon, Mono.Pine, iconSize = 16.dp) }
                    Text(label, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Mono.Black)
                }
            }
        }
    }) {
        val reveal = LocalOpenFeatureDrawer.current
        val visible = LocalFeatureDrawerVisible.current
        LaunchedEffect(visible) { if (visible) focus.clearFocus() }
        Box(Modifier.fillMaxSize().background(Mono.sky)) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GlassCircleIcon(Mark.Menu, "打开侧栏", Mono.Black, click = reveal)
                val self = chat.buyerTarget == BuyerTarget.SELF
                val local = !configured || !chat.online
                Row(
                    Modifier.glass(50).padding(horizontal = 5.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        Modifier
                            .clip(CircleShape)
                            .background(if (self) Mono.PineTint else Mono.ClayTint)
                            .clickable {
                                chat.buyerTarget = if (self) BuyerTarget.OTHER else BuyerTarget.SELF
                                statusTip = if (!self) "本人 · 启用记忆" else "替他人 · 已隔离记忆"
                            }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        LineIcon(Mark.User, if (self) Mono.Pine else Mono.Clay, iconSize = 15.dp)
                        Text(
                            if (self) "本人" else "隔离",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (self) Mono.Pine else Mono.Clay,
                        )
                    }
                    Box(
                        Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(if (!local) Mono.PineTint else Color.Transparent)
                            .semantics { contentDescription = if (local) "仅本机 RAG" else "模型 + RAG" }
                            .clickable {
                                if (configured) {
                                    chat.online = !chat.online
                                    statusTip = if (chat.online) "模型 + RAG" else "仅本机 RAG"
                                } else {
                                    configure()
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        LineIcon(Mark.Globe, if (!local) Mono.Pine else Mono.Hint, iconSize = 15.dp)
                    }
                }
            }
            if (chat.turns.isEmpty()) {
                Column(
                    Modifier.weight(1f).fillMaxWidth().padding(horizontal = 24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    BrandMark(Modifier.size(if (keyboard) 54.dp else 88.dp), "交易有据")
                    Text("交易有据", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 28.sp, color = Mono.Black, modifier = Modifier.padding(top = 14.dp))
                    Text("今天想买什么？", fontSize = 14.sp, color = Mono.Muted, modifier = Modifier.padding(top = 6.dp))
                    if (!keyboard) {
                        Row(Modifier.padding(top = 28.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(
                                Modifier
                                    .ceramicPill(50)
                                    .pressBounce {
                                        chat.send(scope, app, onSessionsChanged, "我想买一个人体工学椅")
                                    }
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                            ) {
                                Text("人体工学椅 ›", fontSize = 13.sp, color = Mono.Black, fontWeight = FontWeight.SemiBold)
                            }
                            Box(
                                Modifier
                                    .ceramicPill(50)
                                    .pressBounce {
                                        chat.draft = "帮我查一下之前的报价"
                                    }
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                            ) {
                                Text("查历史报价", fontSize = 13.sp, color = Mono.Muted, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
            } else {
                // A local reply may finish before this screen re-enters composition.
                // Scroll once for each new turn, never for a return from a child page.
                LaunchedEffect(chat.turns.size) {
                    val count = chat.turns.size
                    if (count > 0 && count != chat.displayedTurns) {
                        scroll.scrollToItem(count - 1)
                        chat.displayedTurns = count
                    }
                }
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = scroll, contentPadding = PaddingValues(18.dp)) {
                    itemsIndexed(chat.turns.toList()) { index, (q, a) ->
                        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            Text(
                                q,
                                Modifier.align(Alignment.End)
                                    .background(Mono.PineTint, RoundedCornerShape(18.dp, 18.dp, 6.dp, 18.dp))
                                    .padding(horizontal = 14.dp, vertical = 11.dp),
                                color = Mono.PineDeep,
                            )
                            if (index == chat.turns.lastIndex && chat.busy) BusyLine("正在整理回答…")
                            else if (a.createdSession == null || !a.text.startsWith("已为你建立"))
                                Text(a.text, fontSize=17.sp, lineHeight=27.sp)
                            a.createdSession?.let { card ->
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .glass(24)
                                        .pressBounce(role = Role.Button, onClick = { openChat(card.sessionId) })
                                        .padding(12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(
                                        Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(Mono.Slot),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        LineIcon(Mark.Chat, Mono.Black, iconSize = 18.dp)
                                    }
                                    Text(
                                        card.title,
                                        Modifier.weight(1f),
                                        color = Mono.Black,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 16.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Row(
                                        Modifier
                                            .clip(CircleShape)
                                            .background(Mono.Pine)
                                            .padding(horizontal = 13.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Text("进入会话", color = Mono.OnPine, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                        LineIcon(Mark.Next, Mono.OnPine, iconSize = 14.dp)
                                    }
                                }
                            }
                            if (a.createdSession == null) a.suggestedPlan?.let { plan ->
                                Column(
                                    Modifier.fillMaxWidth().glass(24).padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text("新建购物计划 · ${plan.title}", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                                    val meta = listOfNotNull(
                                        plan.budgetMinor?.let { "预算 ≤ ${plan.currency} ${java.math.BigDecimal.valueOf(it, 2).stripTrailingZeros().toPlainString()}" },
                                        plan.requiredConditions.joinToString(" · ").takeIf { it.isNotBlank() },
                                    ).joinToString(" · ")
                                    if (meta.isNotBlank()) {
                                        Text(meta, fontSize = 13.sp, color = Mono.Muted)
                                    }
                                    plan.nextSteps.forEachIndexed { idx, step ->
                                        Text("${idx + 1}. $step", fontSize = 14.sp, lineHeight = 20.sp, color = Mono.Black)
                                    }
                                    if (index != chat.turns.lastIndex) {
                                        Text("历史计划建议", color = Mono.Muted, fontSize = 13.sp)
                                    } else Row(
                                        Modifier.fillMaxWidth().padding(top = 4.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Button(
                                            onClick = { createPlan(plan, false) },
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = Mono.Pine,
                                                contentColor = Mono.OnPine,
                                            ),
                                        ) {
                                            Text("建立「${plan.title}」会话")
                                        }
                                        TextButton(onClick = { createPlan(plan, true) }) {
                                            Text("建计划并开自动采集 ›")
                                        }
                                    }
                                }
                            }
                            if (a.createdSession == null) a.sources.forEach { source ->
                                val canOpen = history.any { it.sessionId == source.sessionId }
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .glass(24)
                                        .then(if (canOpen) Modifier.pressBounce(role = Role.Button) { openChat(source.sessionId) } else Modifier)
                                        .padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                        val type = when (source.chunkType) {
                                            "MATERIAL_RAW" -> "商品材料"
                                            "PURCHASE_FACT" -> "购买记录"
                                            "DELIVERY_OUTCOME" -> "交付记录"
                                            "USER_MEMORY" -> "个人记忆"
                                            else -> "会话摘要"
                                        }
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Text(
                                                cleanMaterialLabel(source.title, "商品记录"),
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 15.sp,
                                                color = Mono.Black,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Box(Modifier.clip(CircleShape).background(Mono.Slot).padding(horizontal = 7.dp, vertical = 2.dp)) {
                                                Text(type, color = Mono.Muted, fontSize = 10.sp, fontWeight = FontWeight.Medium)
                                            }
                                        }
                                        Text(
                                            displayMaterialText(source.detail),
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            color = Mono.Muted,
                                            fontSize = 12.sp,
                                            lineHeight = 18.sp,
                                        )
                                    }
                                    if (canOpen) LineIcon(Mark.Next, Mono.Muted, iconSize = 15.dp)
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                }
            }
            var plugins by remember { mutableStateOf(false) }
            Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                AnimatedVisibility(
                    visible = plugins,
                    enter = fadeIn(androidx.compose.animation.core.tween(280)) +
                        androidx.compose.animation.expandVertically(
                            animationSpec = androidx.compose.animation.core.spring(dampingRatio = 0.82f, stiffness = 270f),
                        ),
                    exit = fadeOut(androidx.compose.animation.core.tween(210)) +
                        androidx.compose.animation.shrinkVertically(
                            animationSpec = androidx.compose.animation.core.tween(240),
                        ),
                ) {
                    ChatPluginSheet(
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
                    add = { focus.clearFocus(); plugins = !plugins },
                    enabled = !chat.busy && chat.draft.isNotBlank(),
                    plugins = plugins,
                    localOnly = !chat.online,
                    expanded = keyboard,
                    hint = "想买什么",
                    send = {
                        plugins = false
                        focus.clearFocus()
                        chat.send(scope, app, onSessionsChanged)
                    },
                )
            }
            if (!keyboard) BottomDock(selected = MainTab.CHAT, onSelect = select)
        }
        AnimatedVisibility(
            visible = statusTip != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 56.dp),
        ) {
            Box(
                Modifier
                    .clip(CircleShape)
                    .background(Mono.Pine)
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            ) {
                Text(statusTip.orEmpty(), color = Mono.OnPine, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }
        }
        }
    }
}

@Composable
internal fun NewShoppingChat(chat: GlobalConversation, keyboard: Boolean, back: () -> Unit, send: (String) -> Unit) {
    var item by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    val focus = LocalFocusManager.current
    val self = chat.buyerTarget == BuyerTarget.SELF
    Column(Modifier.fillMaxSize().background(Mono.sky).padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically, horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            GlassCircleIcon(Mark.Back, "返回聊天", Mono.Black, click = back)
            Text("新建商品会话",Modifier.weight(1f),fontWeight=FontWeight.SemiBold,color=Mono.Black)
            ModeBadge(if (self) "本人记忆" else "替他人 · 隔离记忆",isolated=!self) {
                chat.buyerTarget = if (self) BuyerTarget.OTHER else BuyerTarget.SELF
            }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top=24.dp)) {
            Text("这次想买什么？",style=MaterialTheme.typography.headlineMedium)
            Text("说出商品名就可以，也可以补充预算和要求。",Modifier.padding(vertical=12.dp),color=Mono.Muted)
            Text("例如，人体工学椅，预算 1500 元，需要独立腰托。",color=Mono.Muted,fontSize=14.sp)
        }
        if (chat.busy) BusyLine("正在处理上一条消息…")
        Composer(item, { item = it.take(2996) }, null, !chat.busy && item.trim().length >= 2,
            expanded=keyboard, localOnly=!chat.online, hint="输入商品和需求", send={
                focus.clearFocus()
                val value = item.trim()
                send(if (value.startsWith("我想买") || value.startsWith("想买")) value else "我想买$value")
            })
    }
}
