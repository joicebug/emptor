package com.emptor.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.ime
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.emptor.engine.api.JobState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.emptor.app.domain.ActiveSession
import com.emptor.app.ui.decision.DecisionRoute
import com.emptor.app.ui.decision.DecisionScreen
import com.emptor.app.ui.decision.DecisionViewModel
import com.emptor.app.ui.decision.DecisionSection
import com.emptor.app.ui.materials.MaterialsSection
import com.emptor.app.ui.components.FeatureNavItem
import com.emptor.app.ui.components.FeatureSidebar
import com.emptor.app.ui.components.FullScreenFeatureDrawer
import com.emptor.app.ui.components.LocalFeatureDrawerVisible
import com.emptor.app.ui.materials.MaterialsRoute
import com.emptor.app.ui.materials.MaterialsScreen
import com.emptor.app.ui.materials.MaterialsViewModel
import com.emptor.app.ui.navigation.AppNavigator
import com.emptor.app.ui.navigation.AppPage
import com.emptor.app.ui.navigation.BottomDock
import com.emptor.app.ui.navigation.MainTab
import com.emptor.app.ui.navigation.captureBackdrop
import com.emptor.app.ui.navigation.liquidGlassSupported
import com.emptor.app.ui.navigation.rememberScrollAwareCapture
import com.emptor.app.ui.navigation.trackRootPosition
import com.emptor.app.ui.session.SessionRoute
import com.emptor.app.ui.session.SessionScreen
import com.emptor.app.ui.session.SessionViewModel
import com.emptor.app.ui.theme.EmptorTheme
import com.emptor.app.ui.theme.Mono

private val sessionMenu = listOf(
    FeatureNavItem("overview", "会话", "○", "管理当前交易"),
    FeatureNavItem("permissions", "读屏", "▧", "读取页面与授权"),
    FeatureNavItem("model", "设置", "⚙", "模型服务与密钥"),
)

/** The shell owns full-screen navigation, the Dock and pull-to-reveal Logo. */
@Composable
fun DecisionApp(
    navigator: AppNavigator,
    activeSession: ActiveSession,
    decisions: DecisionViewModel,
    materials: MaterialsViewModel,
    sessions: SessionViewModel,
) {
    BackHandler(enabled = navigator.canGoBack) { navigator.back() }
    EmptorTheme {
        val glassActive = remember { liquidGlassSupported }
        val backdropLayer = rememberGraphicsLayer()
        var contentOriginInRoot by remember { mutableStateOf(Offset.Zero) }
        val (capturing, scrollCapture) = rememberScrollAwareCapture()
        val logoHeightPx = with(LocalDensity.current) { 108.dp.toPx() }
        val keyboardVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
        val page = navigator.page
        val tab = navigator.tab
        val pullLogoState = rememberPullLogoState {
            when (val destination = page) {
                is AppPage.Point -> decisions.refreshForPull(pointId = destination.id)
                AppPage.Evidence -> decisions.refreshForPull(evidence = true)
                is AppPage.Material -> materials.refreshForPull(materialId = destination.id)
                else -> when (tab) {
                    MainTab.DECISIONS -> decisions.refreshForPull()
                    MainTab.MATERIALS -> materials.refreshForPull()
                    MainTab.SESSION -> sessions.refreshForPull()
                }
            }
        }
        val decisionUi by decisions.ui.collectAsState()
        val materialUi by materials.ui.collectAsState()
        val sessionUi by sessions.ui.collectAsState()
        val currentSessionTitle = sessionUi.history.value.orEmpty().firstOrNull {
            it.sessionId == sessionUi.sessionId
        }?.title
        val currentSessionEndedAt = sessionUi.history.value.orEmpty().firstOrNull {
            it.sessionId == sessionUi.sessionId
        }?.endedAt

        LaunchedEffect(tab, currentSessionEndedAt) {
            when (tab) {
                MainTab.DECISIONS -> decisions.refreshSummary()
                MainTab.MATERIALS -> {
                    // 材料页每次从底部进来都落在「添加」：上次停在「清单」会让人以为点了添加却没跳。
                    materials.selectSection(MaterialsSection.ADD)
                    materials.refreshVisible()
                }
                MainTab.SESSION -> sessions.refreshHistory()
            }
        }
        // 核对跑完后决策页要自己跟上：以前停在材料页看「处理完成」，再切到决策页
        // 才发现没刷新（LaunchedEffect 只在换 tab 时触发，同一个 tab 内不重跑）。
        val finishedJob = materialUi.job?.value
        LaunchedEffect(finishedJob?.jobId, finishedJob?.state) {
            if (finishedJob?.state == JobState.DONE || finishedJob?.state == JobState.FAILED) {
                decisions.refreshSummary()
            }
        }
        val menuItems = when (tab) {
            MainTab.DECISIONS -> DecisionSection.entries.map { it.navItem() }
            MainTab.MATERIALS -> MaterialsSection.entries.map { it.navItem() }
            MainTab.SESSION -> sessionMenu
        }
        val selectedSection = when (tab) {
            MainTab.DECISIONS -> decisionUi.selectedSection.name
            MainTab.MATERIALS -> materialUi.selectedSection.name
            MainTab.SESSION -> when (page) {
                AppPage.SessionPermissions -> "permissions"
                AppPage.SessionModel -> "model"
                else -> "overview"
            }
        }

        LaunchedEffect(tab, page, selectedSection) { pullLogoState.reset() }
        FullScreenFeatureDrawer(
            feature = tab.label,
            items = menuItems,
            selectedId = selectedSection,
            onSelect = { id ->
                when (tab) {
                    MainTab.DECISIONS -> { decisions.selectSection(DecisionSection.valueOf(id)); navigator.selectTab(tab) }
                    MainTab.MATERIALS -> { materials.selectSection(MaterialsSection.valueOf(id)); navigator.selectTab(tab) }
                    MainTab.SESSION -> when (id) {
                        "permissions" -> navigator.openSessionPermissions()
                        "model" -> navigator.openSessionModel()
                        else -> navigator.selectTab(tab)
                    }
                }
            },
        ) {
        val drawerVisible = LocalFeatureDrawerVisible.current
        Scaffold(
            modifier = Modifier.fillMaxSize().imePadding(),
            containerColor = Mono.Paper,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            bottomBar = {
                if (!keyboardVisible) BottomDock(
                    selected = tab,
                    onSelect = navigator::selectTab,
                    backdrop = if (glassActive && !drawerVisible) backdropLayer else null,
                    backdropOriginInRoot = contentOriginInRoot,
                )
            },
        ) { padding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .nestedScroll(scrollCapture)
                    .nestedScroll(pullLogoState.nestedConnection)
                    .releasePullLogoOnPointerUp(pullLogoState)
                    .padding(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding())
                    .statusBarsPadding()
                    .trackRootPosition { if (!drawerVisible) contentOriginInRoot = it }
                    .captureBackdrop(if (glassActive) backdropLayer else null) { !drawerVisible && capturing() }
                    .background(Mono.Paper),
            ) {
                PullLogoOverlay(pullLogoState, logoHeightPx) {
                    SpatialPage(Triple(tab, page, selectedSection)) {
                    when (page) {
                        is AppPage.Point -> DecisionSection(
                            DecisionScreen.Detail(page.id), navigator, decisions, activeSession,
                        )
                        AppPage.Evidence -> DecisionSection(
                            DecisionScreen.Evidence, navigator, decisions, activeSession,
                        )
                        is AppPage.Material -> MaterialsSection(
                            MaterialsScreen.Preview(page.id), navigator, materials, activeSession, currentSessionTitle,
                        )
                        AppPage.SessionPermissions -> SessionSection(
                            SessionScreen.Permissions, navigator, sessions, materials::analyzeCaptured,
                            { decisions.refreshSummary(); materials.refreshMaterials() },
                        )
                        AppPage.SessionNewProduct -> SessionSection(
                            SessionScreen.NewProduct, navigator, sessions, materials::analyzeCaptured,
                            { decisions.refreshSummary(); materials.refreshMaterials() },
                        )
                        AppPage.SessionModel -> SessionSection(
                            SessionScreen.Model, navigator, sessions, materials::analyzeCaptured,
                            { decisions.refreshSummary(); materials.refreshMaterials() },
                        )
                        AppPage.Root -> when (tab) {
                            MainTab.DECISIONS -> DecisionSection(
                                DecisionScreen.Summary, navigator, decisions, activeSession,
                            )
                            MainTab.MATERIALS -> MaterialsSection(
                                MaterialsScreen.List, navigator, materials, activeSession, currentSessionTitle,
                            )
                            MainTab.SESSION -> FeatureSidebar(
                                feature = "会话",
                                items = sessionMenu,
                                selectedId = "overview",
                                onSelect = { if (it == "permissions") navigator.openSessionPermissions() else if (it == "model") navigator.openSessionModel() },
                            ) {
                                SessionSection(SessionScreen.Overview, navigator, sessions, materials::analyzeCaptured,
                                    { decisions.refreshSummary(); materials.refreshMaterials() })
                            }
                        }
                    }
                    }
                }
            }
        }
        }
    }
}

/** A single live destination eases into place; no duplicated routes or business callbacks. */
@Composable
private fun SpatialPage(destination: Any, content: @Composable () -> Unit) {
    val entrance = remember(destination) { Animatable(0f) }
    LaunchedEffect(entrance) {
        entrance.animateTo(1f, tween(280, easing = FastOutSlowInEasing))
    }
    Box(Modifier.fillMaxSize().graphicsLayer {
        val remaining = 1f - entrance.value
        translationX = size.width * .045f * remaining
        scaleX = 1f - .035f * remaining
        scaleY = scaleX
        rotationY = -4f * remaining
        cameraDistance = size.width.coerceAtLeast(1f) * 2.5f
        transformOrigin = TransformOrigin(.5f, .5f)
        alpha = 1f - .12f * remaining
    }) { content() }
}

@Composable
private fun DecisionSection(
    screen: DecisionScreen,
    nav: AppNavigator,
    model: DecisionViewModel,
    session: ActiveSession,
) = DecisionRoute(
    screen = screen,
    model = model,
    session = session,
    onOpenPoint = nav::openPoint,
    onOpenEvidence = nav::openEvidence,
    onMaterials = { nav.selectTab(MainTab.MATERIALS) },
    onSession = { nav.selectTab(MainTab.SESSION) },
    onModelSettings = nav::openSessionModel,
    onSeparateSession = nav::openNewProductSession,
    onBack = { nav.back() },
    onRoot = { nav.selectTab(MainTab.DECISIONS) },
)

@Composable
private fun MaterialsSection(
    screen: MaterialsScreen,
    nav: AppNavigator,
    model: MaterialsViewModel,
    session: ActiveSession,
    sessionTitle: String?,
) = MaterialsRoute(
    screen = screen,
    model = model,
    session = session,
    onOpenMaterial = nav::openMaterial,
    onDecisions = { nav.selectTab(MainTab.DECISIONS) },
    onSession = { nav.selectTab(MainTab.SESSION) },
    onModelSettings = nav::openSessionModel,
    onBack = { nav.back() },
    onRoot = { nav.selectTab(MainTab.MATERIALS) },
    onReadScreen = nav::openSessionPermissions,
    sessionTitle = sessionTitle,
    onSeparateSession = nav::openNewProductSession,
)

@Composable
private fun SessionSection(
    screen: SessionScreen,
    nav: AppNavigator,
    model: SessionViewModel,
    onCaptured: (String) -> Unit,
    onModelChanged: () -> Unit,
) {
    SessionRoute(
        screen = screen,
        model = model,
        onMaterials = { nav.selectTab(MainTab.MATERIALS) },
        onDecisions = { nav.selectTab(MainTab.DECISIONS) },
        onPermissions = nav::openSessionPermissions,
        onBack = { nav.back() },
        onCaptured = { id -> onCaptured(id); nav.selectTab(MainTab.MATERIALS) },
        onModelChanged = onModelChanged,
        onModelSettings = nav::openSessionModel,
    )
}
