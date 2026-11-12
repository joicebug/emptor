package com.emptor.app.ui.session

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue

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
) {
    val state by model.ui.collectAsState()
    when (screen) {
        SessionScreen.Overview -> SessionControls(
            sessionId = state.sessionId,
            sessionNotice = state.sessionNotice,
        recoverableSessionId = state.recoverableSessionId,
            screenReadEnabled = state.screenReadEnabled,
            screenReadNotice = state.screenReadNotice,
            onCreateSession = model::createSession,
        onRestoreSavedSession = model::restoreSavedSession,
            onToggleScreenRead = model::toggleScreenRead,
            onOpenMaterials = onMaterials,
            onOpenDecisions = onDecisions,
            onOpenPermissions = onPermissions,
            onOpenDesignTools = onOpenDesignTools,
        )
        SessionScreen.Permissions -> ScreenPermissionScreen(
            screenReadEnabled = state.screenReadEnabled,
            screenReadNotice = state.screenReadNotice,
            canToggle = state.sessionId != null,
            onToggle = model::toggleScreenRead,
            onBack = onBack,
        )
    }
}
