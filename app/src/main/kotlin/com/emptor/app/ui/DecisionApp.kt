package com.emptor.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.emptor.app.entry.MaterialInputSection
import com.emptor.app.entry.TemporaryTextMaterial
import com.emptor.app.ui.components.MonoPill
import com.emptor.app.ui.navigation.BottomDock
import com.emptor.app.ui.navigation.MainTab
import com.emptor.app.ui.navigation.captureBackdrop
import com.emptor.app.ui.navigation.liquidGlassSupported
import com.emptor.app.ui.navigation.rememberScrollAwareCapture
import com.emptor.app.ui.navigation.trackRootPosition
import com.emptor.app.ui.theme.EmptorTheme
import com.emptor.app.ui.theme.Mono

/**
 * 纯白画布 + 黑色 Dock：三个主模块常驻底部。
 * 子页面（确认点详情/原文）仍保留 Dock；所有业务接口走 EngineApi。
 */
@Composable
fun DecisionApp(viewModel: DecisionViewModel) {
    val state by viewModel.ui.collectAsState()
    val context = LocalContext.current
    val tempText = remember(context) { TemporaryTextMaterial(context) }
    // Keep the decision list scroll position when moving between Dock tabs.
    val homeListState = rememberLazyListState()
    LaunchedEffect(state.sessionId) { homeListState.scrollToItem(0) }
    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) viewModel.submitMaterials(uris.map { it.toString() })
    }

    val onCopy: (String) -> Unit = { text ->
        context.getSystemService(ClipboardManager::class.java)
            ?.setPrimaryClip(ClipData.newPlainText("交易确认问法", text))
        Toast.makeText(context, "问法已复制", Toast.LENGTH_SHORT).show()
    }

    val onPaste: () -> Unit = {
        try {
            val clipboard = context.getSystemService(ClipboardManager::class.java)
            val text = clipboard?.primaryClip?.getItemAt(0)
                ?.coerceToText(context)?.toString().orEmpty()
            if (text.isBlank()) {
                viewModel.showInputError("剪贴板中没有可用文字")
            } else {
                val uri = tempText.createUri(text)
                viewModel.submitMaterials(listOf(uri.toString()))
            }
        } catch (failure: Exception) {
            viewModel.showInputError(failure.message ?: "粘贴失败")
        }
    }

    BackHandler(enabled = state.pointId != null || state.tab != MainTab.DECISIONS) {
        if (state.pointId != null) viewModel.goBack()
        else viewModel.selectTab(MainTab.DECISIONS)
    }

    EmptorTheme {
        // 背景层：把顶栏以下、Dock 身后的真实画面录下来交给玻璃折射。
        // 低版本没有 RenderEffect，录制纯属浪费，因此只在支持折射时才启用。
        val glassActive = remember { liquidGlassSupported }
        val backdropLayer = rememberGraphicsLayer()
        var contentOriginInRoot by remember { mutableStateOf(Offset.Zero) }
        // 滚动中暂停背景录制（每帧整屏录 GraphicsLayer 是滚动态最大的一笔额外开销），
        // 停下 90ms 再恢复；玻璃只有 58dp 高，短暂沿用旧画面看不出来。
        val (capturing, scrollCapture) = rememberScrollAwareCapture()

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = Mono.Paper,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            topBar = { BrandTopBar() },
            bottomBar = {
                BottomDock(
                    selected = state.tab,
                    onSelect = viewModel::selectTab,
                    backdrop = if (glassActive) backdropLayer else null,
                    backdropOriginInRoot = contentOriginInRoot,
                )
            },
        ) { scaffoldPadding ->
            // 只避开顶栏：内容要一直铺到屏幕底部、从 Dock 下面穿过去，
            // 玻璃才有东西可折射；底部余量由各页自己的滚动留白负责。
            //
            // 顺序有讲究：`background` 必须排在 `captureBackdrop` **之后**（即更靠内），
            // 否则纸面底色由外层节点先画、不进录制内容，玻璃采样到的是透明像素，
            // 整条 Dock 会变成近黑的一块（踩过）。
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .nestedScroll(scrollCapture)
                    .padding(top = scaffoldPadding.calculateTopPadding())
                    .trackRootPosition { contentOriginInRoot = it }
                    .captureBackdrop(if (glassActive) backdropLayer else null, capturing)
                    .background(Mono.Paper),
            ) {
                when {
                    state.tab == MainTab.MATERIALS -> {
                        MaterialInputSection(
                            submission = state.submission,
                            onChooseImages = { imagePicker.launch(arrayOf("image/*")) },
                            onPaste = onPaste,
                        )
                    }
                    state.tab == MainTab.SESSION -> {
                        SessionControls(
                            sessionId = state.sessionId,
                            onSelectFixture = viewModel::loadSession,
                        )
                    }
                    state.anchor != null -> {
                        Column(modifier = Modifier.fillMaxSize()) {
                            BackRow(
                                label = "返回确认点",
                                onClick = viewModel::goBack,
                            )
                            Box(Modifier.weight(1f)) {
                                HighlightBox(state.anchor!!, state.image)
                            }
                        }
                    }
                    state.pointId != null -> {
                        Column(modifier = Modifier.fillMaxSize()) {
                            BackRow(
                                label = "返回待确认事项",
                                onClick = viewModel::goBack,
                            )
                            Box(Modifier.weight(1f)) {
                                PointDetailScreen(
                                    detail = state.detail,
                                    action = state.pointId?.let { state.feedback[it] },
                                    onOpenAnchor = viewModel::openAnchor,
                                    onCopySuggestion = onCopy,
                                    onRecordAction = { action ->
                                        state.pointId?.let { id ->
                                            state.detail.value?.let { point ->
                                                viewModel.recordFeedback(id, point.dim, action)
                                            }
                                        }
                                    },
                                )
                            }
                        }
                    }
                    else -> {
                        HomeScreen(
                            summaryState = state.summary,
                            onOpenPoint = viewModel::openPoint,
                            onRetry = { state.sessionId?.let(viewModel::loadSession) },
                            onCopySuggestion = onCopy,
                            onAddMaterial = { viewModel.selectTab(MainTab.MATERIALS) },
                            listState = homeListState,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BrandTopBar() {
    Column(
        Modifier
            .fillMaxWidth()
            .background(Mono.Paper)
            .statusBarsPadding()
            .padding(top = 8.dp, bottom = 2.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 22.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                Surface(
                    modifier = Modifier.size(38.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = Mono.PineDeep,
                    shadowElevation = 6.dp,
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.background(
                            Brush.linearGradient(listOf(Mono.HeroTop, Mono.PineDeep)),
                            RoundedCornerShape(12.dp),
                        ),
                    ) {
                        Text("E", color = Mono.Mint, fontWeight = FontWeight.Bold, fontSize = 21.sp)
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text("交易有据", style = MaterialTheme.typography.titleMedium, color = Mono.Black)
                    Text("买之前，先问清楚", color = Mono.Muted, fontSize = 10.sp, letterSpacing = .3.sp)
                }
            }
            MonoPill("演示数据")
        }
    }
}

@Composable
private fun BackRow(label: String, onClick: () -> Unit) {
    Column {
        TextButton(
            onClick = onClick,
            modifier = Modifier.padding(start = 10.dp, top = 6.dp, bottom = 1.dp),
        ) {
            Text("‹   $label", style = MaterialTheme.typography.labelLarge, color = Mono.Pine)
        }
    }
}
