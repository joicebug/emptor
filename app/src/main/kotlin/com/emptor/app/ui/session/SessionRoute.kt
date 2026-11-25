package com.emptor.app.ui.session

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import com.emptor.app.EmptorApplication

/** Session screens are independent; cross-feature navigation is a callback only. */
sealed interface SessionScreen {
    data object Overview : SessionScreen
    data object Permissions : SessionScreen
}

@Composable
fun SessionRoute(
    screen: SessionScreen,
    model: SessionViewModel,
    onMaterials: () -> Unit,
    onDecisions: () -> Unit,
    onPermissions: () -> Unit,
    onBack: () -> Unit,
    onOpenDesignTools: (() -> Unit)?,
    onCaptured: (String) -> Unit = {},
) {
    val state by model.ui.collectAsState()
    val app = LocalContext.current.applicationContext as? EmptorApplication
    val capture = app?.manualCapture
    when (screen) {
        SessionScreen.Overview -> SessionControls(
            sessionId = state.sessionId,
            sessionNotice = state.sessionNotice,
        recoverableSessionId = state.recoverableSessionId,
            screenReadEnabled = capture?.reading ?: false,
            screenReadNotice = capture?.notice,
            onCreateSession = model::createSession,
        onRestoreSavedSession = model::restoreSavedSession,
            onToggleScreenRead = onPermissions,
            onOpenMaterials = onMaterials,
            onOpenDecisions = onDecisions,
            onOpenPermissions = onPermissions,
            onOpenDesignTools = onOpenDesignTools,
        )
        SessionScreen.Permissions -> if (app != null) ManualCaptureScreen(
            app = app,
            sessionId = state.sessionId,
            onSaved = onCaptured,
            onBack = onBack,
        ) else ScreenPermissionScreen(
            screenReadEnabled = state.screenReadEnabled,
            screenReadNotice = state.screenReadNotice,
            canToggle = state.sessionId != null,
            onToggle = model::toggleScreenRead,
            onBack = onBack,
        )
    }
}
