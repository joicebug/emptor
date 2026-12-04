package com.emptor.app.ui.session

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.emptor.app.ui.components.BackRow
import com.emptor.app.ui.components.EditHeadline
import com.emptor.app.ui.components.CalmMeta
import com.emptor.app.ui.components.CalmRow
import com.emptor.app.ui.components.VisualBanner
import com.emptor.app.ui.components.EvidenceMotif
import com.emptor.app.EmptorApplication

/** Session screens are independent; cross-feature navigation is a callback only. */
sealed interface SessionScreen {
    data object Overview : SessionScreen
    data object Permissions : SessionScreen
    data object Model : SessionScreen
    data object NewProduct : SessionScreen
}

@Composable
fun SessionRoute(
    screen: SessionScreen,
    model: SessionViewModel,
    onMaterials: () -> Unit,
    onDecisions: () -> Unit,
    onPermissions: () -> Unit,
    onBack: () -> Unit,
    onCaptured: (String) -> Unit = {},
    onModelChanged: () -> Unit = {},
    onModelSettings: () -> Unit = {},
    modelBackLabel: String = "我的",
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
            history = state.history,
            changing = state.changing,
            onSelectSession = { capture?.stop(); model.selectSession(it) },
            onRefreshHistory = model::refreshHistory,
            onEndSession = { capture?.stop(); model.endCurrentSession() },
            modelSettings = { CalmRow("模型接入", "配置模型服务与密钥", onModelSettings, leading = "⚙") },
        )
        SessionScreen.Permissions -> if (app != null) ManualCaptureScreen(
            app = app,
            sessionId = state.sessionId?.takeUnless { id -> state.history.value.orEmpty().any { it.sessionId == id && it.endedAt != null } },
            onSaved = onCaptured,
            onBack = onBack,
        ) else ScreenPermissionScreen(
            screenReadEnabled = state.screenReadEnabled,
            screenReadNotice = state.screenReadNotice,
            canToggle = state.sessionId != null,
            onToggle = model::toggleScreenRead,
            onBack = onBack,
        )
        SessionScreen.NewProduct -> NewProductSessionScreen(
            sessionId = state.sessionId,
            changing = state.changing,
            notice = state.sessionNotice,
            onCreate = model::createSession,
            onCreated = onMaterials,
            onBack = onBack,
        )
        SessionScreen.Model -> Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            BackRow(modelBackLabel, onBack)
            EditHeadline("模型设置")
            VisualBanner("连接模型服务","使用自己的模型服务进行核对。未配置时，材料只保存在本机。",EvidenceMotif.MODEL)
            if (app != null) ModelSettings(app, onModelChanged)
        }
    }
}
