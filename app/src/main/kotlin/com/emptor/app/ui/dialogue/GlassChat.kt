package com.emptor.app.ui.dialogue

import android.Manifest
import androidx.compose.ui.geometry.Offset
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

/**
 * 极净瓷白 / 三层黑曜石锐边微浮容器（遵循 design-studio 场景 A 规范）：
 * - 去除绿灰多段渐变与斜向高光带，保持干净可读的语义表面；
 * - 日间以纯白瓷釉 + 0.85dp 精准细银边 + 柔和贴地投影呈现轻盈浮感；
 * - 夜间以烟熏深墨表面 + 极轻顶缘银边 + 10% 柔白细边拉开层级，不靠黑影堆厚。
 */
internal fun Modifier.glass(radius: Int = 24, focus: Boolean = false): Modifier {
    val shape = RoundedCornerShape(radius.dp)
    val dark = Mono.night
    val surface = Mono.White
    val topRim = Mono.SurfaceTopRim
    val borderBrush = if (focus) {
        Brush.verticalGradient(listOf(Mono.Pine.copy(alpha = 0.55f), Mono.Pine.copy(alpha = 0.32f)))
    } else {
        Brush.verticalGradient(listOf(topRim, Mono.Border))
    }
    return shadow(
        elevation = if (focus) 11.dp else if (dark) 8.dp else 7.dp,
        shape = shape,
        ambientColor = Color.Black.copy(if (dark) 0.34f else 0.035f),
        spotColor = Color.Black.copy(if (dark) 0.46f else 0.065f),
    )
        .clip(shape)
        .background(surface)
        .drawWithCache {
            val hairlinePx = 1.dp.toPx()
            onDrawBehind {
                drawLine(
                    color = topRim,
                    start = Offset(0f, hairlinePx * 0.5f),
                    end = Offset(size.width, hairlinePx * 0.5f),
                    strokeWidth = hairlinePx,
                )
            }
        }
        .border(if (focus) 1.2.dp else 0.85.dp, borderBrush, shape)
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
            modifier = Modifier.size(36.dp).semantics { contentDescription = "发送" },
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = Mono.Pine,
                contentColor = Mono.OnPine,
                disabledContainerColor = Mono.PineTint,
                disabledContentColor = Mono.Muted,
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
            .glass(24)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        androidx.activity.compose.BackHandler(onBack = onDismiss)
        actions.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { (icon, labels, click) ->
                    Column(
                        Modifier
                            .weight(1f)
                            .height(84.dp)
                            .insetSlot(12)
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
    liveBudgetMinor: Long? = null,
    sessionTitle: String = "",
) {
    val app = LocalContext.current.applicationContext as EmptorApplication
    val visible = rows.filter { it.state != "DELETED" }
    val pages = attachmentPages(visible.map { MaterialAttachment(it.materialId, it.hasImage) })
    if (pages.isEmpty()) return
    var selectedPage by androidx.compose.runtime.saveable.rememberSaveable(session) { mutableIntStateOf(0) }
    val batch = selectedPage.coerceIn(pages.indices)
    var excluded by androidx.compose.runtime.saveable.rememberSaveable(session) { mutableStateOf(emptyList<String>()) }
    val page = pages[batch]
    val info = visible.associateBy { it.materialId }
    val pageRows = page.mapNotNull { info[it.materialId] }
    val ids = page.map { it.materialId }.filterNot { it in excluded }
    var ignoredChunkIds by androidx.compose.runtime.saveable.rememberSaveable(session) { mutableStateOf(emptyList<String>()) }

    key(session, ids, buyerTarget) {
        val owner = generateSequence(LocalContext.current) { (it as? android.content.ContextWrapper)?.baseContext }
            .filterIsInstance<androidx.activity.ComponentActivity>().first()
        val model = remember(owner, session) { ViewModelProvider(owner)["cards-$session", ReplyModel::class.java] }
        LaunchedEffect(ids, buyerTarget) { model.bind(ids, buyerTarget) }
        val error = model.errorMessage
        val reply = model.current(ids, buyerTarget)
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // 1:1 复刻参考图二右屏：自动采集开关 + 待发送 N 张 + 可删缩略图队列 + 炭黑生成主钮
            AutoCapturePendingStrip(
                app = app,
                pageRows = pageRows,
                excluded = excluded,
                pageIndex = batch,
                pageCount = pages.size,
                loading = model.loading,
                onPrevPage = { selectedPage = (batch - 1).coerceAtLeast(0) },
                onNextPage = { selectedPage = (batch + 1).coerceAtMost(pages.lastIndex) },
                onToggleExclude = { id -> excluded = if (id in excluded) excluded - id else excluded + id },
                onSend = { model.load(app, session, ids, buyerTarget) },
            )
            if (model.loading) {
                InferenceStageStrip(active = true, ragCount = 0, materialCount = ids.size)
            }
            if (error != null) Text(error, color = Mono.Clay, fontSize = 13.sp)
            reply?.let { result ->
                InferenceStageStrip(
                    active = false,
                    ragCount = result.memoryHits.size,
                    materialCount = ids.size,
                )
                Text(
                    if (result.multimodalUsed) "模型已直接读取图片 · 引文由本机核对"
                    else "已整理本轮文字材料",
                    fontSize = 12.sp,
                    color = Mono.Muted,
                )
                val dropped = result.rejectedCitations - result.visualClues.size
                if (dropped > 0) Text("已过滤 $dropped 条无法核对的引用", fontSize = 12.sp, color = Mono.Muted)
                if (result.visualClues.isNotEmpty()) {
                    Column(Modifier.fillMaxWidth().glass(22).padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("图片线索 · 待确认", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = Mono.Black)
                        Text("以下内容来自模型，未通过本机原文校验。", fontSize = 12.sp, color = Mono.Muted)
                        result.visualClues.forEach { clue ->
                            val row = info[clue.materialId] ?: return@forEach
                            Row(
                                Modifier.fillMaxWidth().ceramicSubcard(12).pressBounce { open(row, null, clue.text) }.padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text("#${row.seq} ${clue.text}", Modifier.weight(1f), fontSize = 12.sp, color = Mono.Black, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text("查看原图 ›", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = Mono.Muted)
                            }
                        }
                    }
                }
                if (result.lead.isNotBlank()) {
                    Box(Modifier.insetSlot(18).padding(horizontal = 14.dp, vertical = 11.dp)) {
                        Text(result.lead, fontSize = 14.sp, lineHeight = 22.sp, color = Mono.Black)
                    }
                }
                val activeHits = result.memoryHits.filterNot { it.chunkId in model.revokedChunkIds || it.chunkId in ignoredChunkIds }
                if (activeHits.isNotEmpty()) {
                    CeramicMemoryHitCard(
                        hits = activeHits,
                        onViewHistory = { action(CardKind.memory_hint_banner) },
                        onIgnore = { cid -> ignoredChunkIds = ignoredChunkIds + cid },
                        onRevoke = { cid -> model.revokeMemory(app, cid) },
                    )
                }
                result.cards.forEach { card ->
                    CeramicWhitelistCard(
                        card = card,
                        info = info,
                        buyerTarget = buyerTarget,
                        specLoading = model.specLoading,
                        specPatches = model.specPatches,
                        onOpenCitation = open,
                        onCopyQuestion = copy,
                        onAction = action,
                        liveBudgetMinor = liveBudgetMinor,
                        sessionTitle = sessionTitle,
                    )
                }
            }
        }
    }
}
