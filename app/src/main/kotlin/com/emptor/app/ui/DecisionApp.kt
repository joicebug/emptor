package com.emptor.app.ui

import android.content.pm.ApplicationInfo
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.emptor.app.domain.ActiveSession
import com.emptor.app.ui.decision.DecisionRoute
import com.emptor.app.ui.decision.DecisionScreen
import com.emptor.app.ui.decision.DecisionViewModel
import com.emptor.app.ui.design.DesignRoute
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

/** The shell renders destinations and owns only the Dock and pull-to-reveal Logo. */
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
        val pullLogoState = rememberPullLogoState()
        val logoHeightPx = with(LocalDensity.current) { 92.dp.toPx() }
        val page = navigator.page
        val tab = navigator.tab

        LaunchedEffect(tab, page) { pullLogoState.reset() }
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = Mono.Paper,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            bottomBar = {
                BottomDock(
                    selected = tab,
                    onSelect = navigator::selectTab,
                    backdrop = if (glassActive) backdropLayer else null,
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
                    .trackRootPosition { contentOriginInRoot = it }
                    .captureBackdrop(if (glassActive) backdropLayer else null, capturing)
                    .background(Mono.Paper),
            ) {
                PullLogoOverlay(pullLogoState, logoHeightPx) {
                    when (page) {
                        is AppPage.Design -> DesignRoute(page, navigator)
                        is AppPage.Point -> DecisionSection(
                            DecisionScreen.Detail(page.id), navigator, decisions, activeSession,
                        )
                        AppPage.Evidence -> DecisionSection(
                            DecisionScreen.Evidence, navigator, decisions, activeSession,
                        )
                        is AppPage.Material -> MaterialsSection(
                            MaterialsScreen.Preview(page.id), navigator, materials, activeSession,
                        )
                        AppPage.SessionPermissions -> SessionSection(
                            SessionScreen.Permissions, navigator, sessions, materials::analyzeCaptured,
                        )
                        AppPage.Root -> when (tab) {
                            MainTab.DECISIONS -> DecisionSection(
                                DecisionScreen.Summary, navigator, decisions, activeSession,
                            )
                            MainTab.MATERIALS -> MaterialsSection(
                                MaterialsScreen.List, navigator, materials, activeSession,
                            )
                            MainTab.SESSION -> SessionSection(
                                SessionScreen.Overview, navigator, sessions, materials::analyzeCaptured,
                            )
                        }
                    }
                }
            }
        }
    }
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
    onBack = { nav.back() },
    onRoot = { nav.selectTab(MainTab.DECISIONS) },
)

@Composable
private fun MaterialsSection(
    screen: MaterialsScreen,
    nav: AppNavigator,
    model: MaterialsViewModel,
    session: ActiveSession,
) = MaterialsRoute(
    screen = screen,
    model = model,
    session = session,
    onOpenMaterial = nav::openMaterial,
    onDecisions = { nav.selectTab(MainTab.DECISIONS) },
    onSession = { nav.selectTab(MainTab.SESSION) },
    onBack = { nav.back() },
    onRoot = { nav.selectTab(MainTab.MATERIALS) },
    onReadScreen = nav::openSessionPermissions,
)

@Composable
private fun SessionSection(
    screen: SessionScreen,
    nav: AppNavigator,
    model: SessionViewModel,
    onCaptured: (String) -> Unit,
) {
    val context = LocalContext.current
    val debuggable = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
    SessionRoute(
        screen = screen,
        model = model,
        onMaterials = { nav.selectTab(MainTab.MATERIALS) },
        onDecisions = { nav.selectTab(MainTab.DECISIONS) },
        onPermissions = nav::openSessionPermissions,
        onBack = { nav.back() },
        onCaptured = { id -> onCaptured(id); nav.selectTab(MainTab.MATERIALS) },
        onOpenDesignTools = if (debuggable) {
            { nav.openDesign(DesignPage.CATALOG) }
        } else null,
    )
}
