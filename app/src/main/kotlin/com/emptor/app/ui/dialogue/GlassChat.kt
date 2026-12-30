package com.emptor.app.ui.dialogue

import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.animation.core.*
import com.emptor.app.ui.theme.Mono
import com.emptor.app.ui.components.*
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.emptor.app.EmptorApplication
import com.emptor.app.entry.*
import com.emptor.collect.capture.MaterialAttachment
import com.emptor.collect.capture.attachmentPages
import com.emptor.engine.api.BuyerTarget
import com.emptor.engine.api.ChatReply
import com.emptor.engine.api.EngineResult
import com.emptor.engine.api.FactOrigin
import com.emptor.engine.api.MaterialInfo
import com.emptor.engine.api.SpecPatchEvent
import kotlinx.coroutines.*

/** L1 悬浮液态玻璃主卡：日间高明度透白大环境影 + 仅顶部镜面高光；夜间深墨烟熏实感表面 + 柔和顶光，告别线框图。 */
internal fun Modifier.glass(radius: Int = 24, focus: Boolean = false): Modifier {
    val shape = RoundedCornerShape(radius.dp)
    val dark = Mono.night
    return shadow(
        elevation = if (focus) 18.dp else if (dark) 16.dp else 14.dp,
        shape = shape,
        ambientColor = Color.Black.copy(if (dark) 0.50f else 0.055f),
        spotColor = Color.Black.copy(if (dark) 0.68f else 0.095f),
    )
        .clip(shape)
        .background(
            Brush.verticalGradient(
                if (dark) listOf(
                    Color(0xFF1E2724).copy(alpha = 0.94f),
                    Color(0xFF161D1A).copy(alpha = 0.90f),
                ) else listOf(
                    Color.White.copy(alpha = 0.95f),
                    Color.White.copy(alpha = 0.86f),
                ),
            ),
        )
        .border(
            width = if (focus) 1.dp else 0.6.dp,
            brush = if (focus) {
                Brush.verticalGradient(listOf(Mono.Pine.copy(0.45f), Mono.Pine.copy(0.18f)))
            } else if (dark) {
                Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.14f), Color.White.copy(alpha = 0.02f)))
            } else {
                Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.98f), Color(0xFF151917).copy(alpha = 0.045f)))
            },
            shape = shape,
        )
}

@Composable
internal fun BusyLine(label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        CircularProgressIndicator(Modifier.size(15.dp), color = Mono.Pine, strokeWidth = 2.dp)
        Text(label, color = Mono.Muted, fontSize = 13.sp)
    }
}

@Composable
internal fun Composer(
    text: String,
    change: (String) -> Unit,
    add: (() -> Unit)?,
    enabled: Boolean,
    plugins: Boolean = false,
    localOnly: Boolean = false,
    send: () -> Unit,
    expanded: Boolean = false,
    hint: String = "说说你的需求",
) {
    val context = LocalContext.current
    val app = context.applicationContext as? EmptorApplication
    val modelLabel = remember(app, expanded, localOnly) {
        val name = app?.engine?.currentModelName()
        if (name.isNullOrBlank()) "未配置模型 · 本机检索" else if (localOnly) "仅本机检索" else name
    }
    val currentText by rememberUpdatedState(text)
    val currentChange by rememberUpdatedState(change)
    val voiceScope = rememberCoroutineScope()
    val recorder = remember { VoiceRecorder() }
    var voiceRecording by remember { mutableStateOf(false) }
    var voiceTranscribing by remember { mutableStateOf(false) }
    var voiceSeconds by remember { mutableIntStateOf(0) }

    DisposableEffect(recorder) {
        onDispose { recorder.cancel() }
    }
    fun beginRecording() {
        if (recorder.start()) {
            voiceRecording = true
        } else {
            Toast.makeText(context, "麦克风初始化失败，请确认权限后重试", Toast.LENGTH_SHORT).show()
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) beginRecording()
        else Toast.makeText(context, "需要麦克风权限才能语音输入", Toast.LENGTH_SHORT).show()
    }

    val toggleVoiceInput: () -> Unit = {
        if (voiceTranscribing) {
            // 正在转写时不重复触发
        } else if (voiceRecording) {
            voiceRecording = false
            voiceTranscribing = true
            voiceScope.launch {
                try {
                    val wav = withContext(Dispatchers.IO) { recorder.stopAndBuildWav() }
                    if (wav == null) {
                        Toast.makeText(context, "说话时间太短，请再试一次", Toast.LENGTH_SHORT).show()
                        return@launch
                    }
                    val engine = app?.engine
                    if (engine == null) {
                        Toast.makeText(context, "引擎未就绪", Toast.LENGTH_SHORT).show()
                        return@launch
                    }
                    when (val res = engine.transcribeAudio(wav)) {
                        is EngineResult.Ok -> {
                            val spoken = res.data.trim()
                            if (spoken.isNotEmpty()) {
                                val base = currentText
                                currentChange(if (base.isBlank()) spoken else "$base $spoken")
                            } else {
                                Toast.makeText(context, "未识别到清晰语音，请重试", Toast.LENGTH_SHORT).show()
                            }
                        }
                        is EngineResult.Err -> {
                            val hint = if (engine.currentModelName().isNullOrBlank()) "请先配置语音转写模型" else "语音转写失败，请检查网络和模型配置"
                            Toast.makeText(context, hint, Toast.LENGTH_SHORT).show()
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    Toast.makeText(context, "语音转写失败，请重试", Toast.LENGTH_SHORT).show()
                } finally {
                    voiceTranscribing = false
                }
            }
        } else {
            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
            if (granted) beginRecording()
            else micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    LaunchedEffect(voiceRecording) {
        voiceSeconds = 0
        while (voiceRecording && voiceSeconds < 30) {
            delay(1000)
            if (voiceRecording) voiceSeconds++
        }
        if (voiceRecording) toggleVoiceInput()
    }
    val angle by animateFloatAsState(if (plugins) 45f else 0f, label = "附件")
    val attach: @Composable () -> Unit = {
        if (add != null) IconButton(onClick = add, modifier = Modifier.semantics {
            contentDescription = if (plugins) "收起功能" else "添加附件与功能"
        }) { LineIcon(Mark.Plus, modifier = Modifier.rotate(angle)) }
    }
    val controls: @Composable () -> Unit = {
        IconButton(onClick = toggleVoiceInput, enabled = !voiceTranscribing,
            modifier = Modifier.semantics { contentDescription = if (voiceRecording) "停止录音" else "语音输入" }) {
            if (voiceRecording) LineIcon(Mark.Stop, Mono.Clay, iconSize = 16.dp)
            else LineIcon(Mark.Mic, Mono.Muted, iconSize = 17.dp)
        }
        FilledIconButton(onClick = send, enabled = enabled && !voiceRecording && !voiceTranscribing,
            modifier = Modifier.size(34.dp).semantics { contentDescription = "发送" },
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = Mono.Pine,
                contentColor = Mono.White,
                disabledContainerColor = Mono.PineTint,
                disabledContentColor = Mono.Pine.copy(alpha = 0.55f),
            )) {
            LineIcon(Mark.Send, LocalContentColor.current, iconSize = 16.dp)
        }
    }
    // 键盘改变布局时保留同一输入节点及输入连接。
    var focused by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().glass(26, expanded || focused).padding(horizontal = if (expanded || add == null) 12.dp else 8.dp, vertical = if (expanded) 10.dp else 5.dp)) {
        if (voiceRecording) {
            val alpha by rememberInfiniteTransition(label="录音").animateFloat(.35f,1f,
                infiniteRepeatable(tween(700), RepeatMode.Reverse), label="录音提示")
            Row(Modifier.fillMaxWidth().background(Mono.ClayTint, RoundedCornerShape(20.dp)).padding(horizontal=12.dp, vertical=2.dp),
                verticalAlignment=Alignment.CenterVertically, horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(7.dp).background(Mono.Clay.copy(alpha), RoundedCornerShape(50)))
                Text("正在聆听 00:" + voiceSeconds.toString().padStart(2,'0') + " · 轻点完成",
                    Modifier.weight(1f).clickable(onClick = toggleVoiceInput), color=Mono.Clay, fontSize=12.sp)
                TextButton(onClick = { voiceRecording = false; recorder.cancel() }) { Text("取消", fontSize = 12.sp, color = Mono.Muted) }
            }
        } else if (voiceTranscribing) BusyLine("正在转写语音…")
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!expanded) attach()
            BasicTextField(
                value = text,
                onValueChange = change,
                modifier = Modifier
                    .weight(1f)
                    .onFocusChanged { focused = it.isFocused }
                    .heightIn(min = 32.dp, max = 148.dp)
                    .verticalScroll(rememberScrollState()),
                maxLines = 6,
                textStyle = TextStyle(fontSize = 17.sp, color = Mono.Black, lineHeight = 24.sp),
                decorationBox = { inner ->
                    Box(Modifier.wrapContentHeight(Alignment.CenterVertically)) {
                        if (text.isEmpty()) Text(hint, color = Mono.Hint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        inner()
                    }
                },
            )
            if (!expanded) controls()
        }
        if (expanded) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                attach()
                Text(modelLabel, Modifier.weight(1f), fontSize=12.sp, color=Mono.Muted, maxLines=1, overflow=TextOverflow.Ellipsis)
                controls()
            }
        }
    }
}

@Composable
internal fun ChatPluginSheet(
    onSearchHint: () -> Unit,
    onCompare: () -> Unit,
    onPurchases: () -> Unit,
    onMemory: () -> Unit,
    onDismiss: () -> Unit,
) {
    val actions = listOf(
        Triple(Mark.Search, "跨会话检索" to "查历史报价与避坑", onSearchHint),
        Triple(Mark.Plus, "新建商品会话" to "一句话开专属对比", onCompare),
        Triple(Mark.Order, "履约追踪" to "核验已购与交付", onPurchases),
        Triple(Mark.Shield, "个人记忆" to "管理 RAG 偏好授权", onMemory),
    )
    Column(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 10.dp)
            .glass(26)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        androidx.activity.compose.BackHandler(onBack = onDismiss)
        actions.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                pair.forEach { (icon, labels, click) ->
                    Column(
                        Modifier
                            .weight(1f)
                            .height(86.dp)
                            .insetSlot(18)
                            .pressBounce(onClick = click)
                            .padding(12.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Box(
                            Modifier
                                .size(32.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Mono.PineTint),
                            contentAlignment = Alignment.Center,
                        ) {
                            LineIcon(icon, Mono.Pine, iconSize = 16.dp)
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text(labels.first, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = Mono.Black, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(labels.second, fontSize = 11.sp, color = Mono.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

internal class ReplyModel : ViewModel() {
    var reply by mutableStateOf<ChatReply?>(null)
    var loading by mutableStateOf(false)
    var errorMessage by mutableStateOf<String?>(null)
    var specLoading by mutableStateOf(false)
    var specPatches by mutableStateOf<List<SpecPatchEvent>>(emptyList())
    var revokedChunkIds by mutableStateOf<Set<String>>(emptySet())
    private var request: Job? = null
    private var specJob: Job? = null
    private var sourceKey: Pair<List<String>, String> = emptyList<String>() to BuyerTarget.SELF

    fun bind(ids: List<String>, buyerTarget: String) {
        val next = ids to buyerTarget
        if (sourceKey == next) return
        request?.cancel()
        specJob?.cancel()
        sourceKey = next
        reply = null
        errorMessage = null
        loading = false
        specLoading = false
        specPatches = emptyList()
    }

    fun load(app: EmptorApplication, session: String, ids: List<String>, buyerTarget: String) {
        bind(ids, buyerTarget)
        if (loading) return
        val key = ids to buyerTarget
        loading = true
        errorMessage = null
        specPatches = emptyList()
        request = viewModelScope.launch {
            try {
                when (val res = generateCards(app.engine, session, ids, buyerTarget)) {
                    is EngineResult.Ok -> {
                        if (sourceKey != key) return@launch
                        reply = res.data
                        if (res.data.webLookups.isNotEmpty()) {
                            specLoading = true
                            specJob = viewModelScope.launch {
                                val patches = runCatching {
                                    lookupMissingSpecs(app.engine, session, res.data.webLookups)
                                }.getOrDefault(emptyList())
                                if (sourceKey == key) {
                                    specPatches = patches
                                    specLoading = false
                                }
                            }
                        }
                    }
                    is EngineResult.Err -> {
                        if (sourceKey == key) {
                            errorMessage = res.message.ifBlank { "未能生成卡片，请检查模型配置后重试。" }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (sourceKey == key) {
                    errorMessage = "未能生成卡片，请检查模型配置和材料识别状态后重试。"
                }
            } finally {
                if (sourceKey == key) loading = false
            }
        }
    }

    fun revokeMemory(app: EmptorApplication, chunkId: String) {
        if (app.engine.setRagChunkAuthorized(chunkId, false) is EngineResult.Ok) {
            revokedChunkIds = revokedChunkIds + chunkId
        }
    }

    fun current(ids: List<String>, buyerTarget: String) = reply.takeIf { sourceKey == (ids to buyerTarget) }
}

@Composable
internal fun OutputCards(
    session: String,
    rows: List<MaterialInfo>,
    open: (MaterialInfo, List<Double>?, String?) -> Unit,
    copy: (String) -> Unit,
    action: (CardKind) -> Unit,
    buyerTarget: String = BuyerTarget.SELF,
) {
    val app = LocalContext.current.applicationContext as EmptorApplication
    val visible = rows.filter { it.state != "DELETED" }
    val pages = attachmentPages(visible.map { MaterialAttachment(it.materialId, it.hasImage) })
    if (pages.isEmpty()) return
    var selectedPage by androidx.compose.runtime.saveable.rememberSaveable(session) { mutableIntStateOf(0) }
    val batch = selectedPage.coerceIn(pages.indices)
    var excluded by androidx.compose.runtime.saveable.rememberSaveable(session) { mutableStateOf(emptyList<String>()) }
    val page = pages[batch]
    val ids = page.map { it.materialId }.filterNot { it in excluded }
    val info = visible.associateBy { it.materialId }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("待发材料  ${ids.size} / ${page.size}", modifier = Modifier.weight(1f))
            if (pages.size > 1) {
                TextButton(enabled = batch > 0, onClick = { selectedPage = batch - 1 }) { Text("较新") }
                Text("${batch + 1} / ${pages.size}")
                TextButton(enabled = batch < pages.lastIndex, onClick = { selectedPage = batch + 1 }) { Text("较早") }
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(page.size, key = { page[it].materialId }) { index ->
                val id = page[index].materialId
                val row = info.getValue(id)
                FilterChip(
                    selected = id !in excluded,
                    onClick = { excluded = if (id in excluded) excluded - id else excluded + id },
                    label = { Text("#${row.seq} " + (row.title?.take(12)?.takeIf { it.isNotBlank() }
                        ?: if (row.hasImage) "图片" else "文字")) },
                    shape = RoundedCornerShape(50),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = Mono.PineTint,
                        selectedLabelColor = Mono.Pine,
                    ),
                )
            }
        }
    }
    key(session, ids, buyerTarget) {
        val owner = generateSequence(LocalContext.current) { (it as? android.content.ContextWrapper)?.baseContext }
            .filterIsInstance<androidx.activity.ComponentActivity>().first()
        val model = remember(owner, session) { ViewModelProvider(owner)["cards-$session", ReplyModel::class.java] }
        LaunchedEffect(ids, buyerTarget) { model.bind(ids, buyerTarget) }
        val error = model.errorMessage
        val reply = model.current(ids, buyerTarget)
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("发送会将所选材料（可能包含原图）和相关历史参考交给已配置的模型。", fontSize = 12.sp)
            TextButton(
                enabled = ids.isNotEmpty() && !model.loading,
                onClick = { model.load(app, session, ids, buyerTarget) },
            ) {
                Text(
                    if (model.loading) "正在整理 ${ids.size} 份材料…"
                    else if (ids.isEmpty()) "请选择材料"
                    else "发送本批已选 ${ids.size} 份材料（图文+RAG），生成卡片",
                )
            }
            if (error != null) Text(error, color = Color(0xFF994121), fontSize = 13.sp)
            reply?.let { result ->
                Text(
                    if (result.multimodalUsed) "模型已直接读取图片 · 引文由本机核对"
                    else "已整理本轮文字材料",
                    fontSize = 12.sp,
                    color = Mono.Muted,
                )
                val dropped = result.rejectedCitations - result.visualClues.size
                if (dropped > 0) Text("已过滤 $dropped 条无法核对的引用", fontSize = 13.sp)
                if (result.visualClues.isNotEmpty()) {
                    Column(Modifier.fillMaxWidth().glass().padding(16.dp)) {
                        Text("图片线索 · 待确认", fontWeight = FontWeight.Bold)
                        Text("以下内容来自模型，未通过本机原文校验。", fontSize = 13.sp)
                        result.visualClues.forEach { clue ->
                            val row = info[clue.materialId] ?: return@forEach
                            TextButton(onClick = { open(row, null, clue.text) }) {
                                Text("#${row.seq}  ${clue.text}    查看原图 ›")
                            }
                        }
                    }
                }
                Text(result.lead, fontSize = 17.sp, lineHeight = 26.sp)
                val activeHits = result.memoryHits.filterNot { it.chunkId in model.revokedChunkIds }
                if (activeHits.isNotEmpty()) {
                    Column(
                        Modifier.fillMaxWidth().glass(18).padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text("本地 RAG 个性化提醒", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        activeHits.forEach { hit ->
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(hit.reason, Modifier.weight(1f), fontSize = 13.sp, color = Mono.Muted)
                                TextButton(onClick = { model.revokeMemory(app, hit.chunkId) }) {
                                    Text("撤销", fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
                result.cards.forEach { card ->
                    Column(Modifier.fillMaxWidth().glass().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(card.kind.label, fontWeight = FontWeight.Bold, fontSize = 19.sp)
                        if (card.kind in listOf(CardKind.comparison_table, CardKind.delivery_verify)) {
                            card.facts.chunked(2).forEach { pair ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    pair.forEach { fact ->
                                        Column(
                                            Modifier.weight(1f).glass(16).clickable(onClickLabel = "查看原文") {
                                                info[fact.materialId]?.let { open(it, fact.box, fact.quote) }
                                            }.padding(12.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Text(fact.label, fontWeight = FontWeight.SemiBold)
                                            Text(fact.quote, fontSize = 16.sp)
                                            Text("[${fact.origin.tag}]  查看原文 ›", color = Mono.Muted, fontSize = 11.sp)
                                        }
                                    }
                                }
                            }
                            if (card.kind == CardKind.comparison_table) {
                                if (model.specLoading) {
                                    Text("漏截的公开客观参数联网补查中…", fontSize = 12.sp, color = Mono.Muted)
                                }
                                if (model.specPatches.isNotEmpty()) {
                                    HorizontalDivider(color = Color(0x18000000))
                                    Text("异步补齐的公开客观参数（不覆盖商家承诺）", fontSize = 12.sp, color = Mono.Muted)
                                    model.specPatches.forEach { patch ->
                                        Row(
                                            Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text("${patch.modelName} · ${patch.specName}", Modifier.weight(1f), fontSize = 13.sp, color = Mono.Muted)
                                            Text(patch.value, Modifier.weight(1f), fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                            Text(
                                                "[${patch.origin.tag}]",
                                                fontSize = 11.sp,
                                                color = if (patch.origin == FactOrigin.EXTERNAL_VERIFIED) Color(0xFF1F5F3A) else Mono.Muted,
                                            )
                                        }
                                    }
                                }
                            }
                        } else {
                            card.facts.forEach { fact ->
                                Row(
                                    Modifier.fillMaxWidth().clickable(onClickLabel = "查看原文") {
                                        info[fact.materialId]?.let { open(it, fact.box, fact.quote) }
                                    }.heightIn(min = 48.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(fact.label, Modifier.weight(1f), color = Mono.Muted)
                                    Text(fact.quote, Modifier.weight(2f), fontWeight = FontWeight.Medium)
                                    Text("原文 ›", fontSize = 12.sp)
                                }
                            }
                        }
                        if (card.question.isNotEmpty()) {
                            Text(card.question)
                            TextButton(onClick = { copy(card.question) }) { Text("复制问法") }
                        }
                        Button(
                            onClick = { action(card.kind) },
                            colors = ButtonDefaults.buttonColors(containerColor = Mono.Pine),
                        ) {
                            Text(
                                when (card.kind) {
                                    CardKind.requirement_bar -> "编辑条件"
                                    CardKind.comparison_table -> "查看对比"
                                    CardKind.confirmation_card -> "补充材料"
                                    CardKind.checkout_verify -> "核对并记录已购"
                                    CardKind.delivery_verify -> "查看订单与交付"
                                    CardKind.memory_hint_banner -> "管理记忆"
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}
