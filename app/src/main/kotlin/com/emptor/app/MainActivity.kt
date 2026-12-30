package com.emptor.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.core.view.WindowCompat
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import com.emptor.app.domain.PrivateRecoveryJournal
import com.emptor.app.domain.PrivatePendingMaterialStore
import com.emptor.app.domain.PrivateTransactionDraftStore
import com.emptor.app.entry.EntryPoint
import com.emptor.app.entry.IncomingShare
import com.emptor.app.entry.TemporaryImageMaterial
import com.emptor.engine.api.SubmitItem
import com.emptor.app.ui.AppScopeViewModel
import com.emptor.app.ui.DecisionApp
import com.emptor.app.ui.decision.DecisionViewModel
import com.emptor.app.ui.materials.MaterialsViewModel
import com.emptor.app.ui.materials.MaterialsSection
import com.emptor.app.ui.session.SessionViewModel
import com.emptor.app.ui.products.PrecautionViewModel
import com.emptor.app.ui.products.EnginePrecautionGateway
import com.emptor.app.ui.journey.JourneyViewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory

/**
 * Android composition root. Inject one EngineApi and narrow shared contracts
 * (session ID + typed events). All domain logic lives in its own feature ViewModel.
 */
class MainActivity : ComponentActivity() {
    private val guideVisible = mutableStateOf(false)
    private val guidePrefs by lazy { getSharedPreferences("user_guide", MODE_PRIVATE) }

    private fun dismissGuide() {
        guidePrefs.edit().putBoolean("acknowledged", true).apply()
        guideVisible.value = false
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("guide_visible", guideVisible.value)
        super.onSaveInstanceState(outState)
    }

    private val engine by lazy { (application as EmptorApplication).engine }
    private val recoveryJournal by lazy { PrivateRecoveryJournal(applicationContext) }
    private val temporaryImages by lazy { TemporaryImageMaterial(applicationContext) }
    private val appScope: AppScopeViewModel by viewModels()

    private val decisionViewModel: DecisionViewModel by viewModels {
        DecisionViewModel.factory(engine, appScope.activeSession, appScope.events)
    }
    private val materialsViewModel: MaterialsViewModel by viewModels {
        MaterialsViewModel.factory(engine, appScope.activeSession, appScope.events, recoveryJournal,
            stageImages = temporaryImages::stage, releaseImages = temporaryImages::release,
            pendingStore = PrivatePendingMaterialStore(applicationContext), pruneImages = temporaryImages::prune,
            draftStore = PrivateTransactionDraftStore(applicationContext), sameImage=temporaryImages::matchesOriginal)
    }
    private val sessionViewModel: SessionViewModel by viewModels {
        SessionViewModel.factory(engine, appScope.activeSession, recoveryJournal)
    }

    private val journeyViewModel: JourneyViewModel by viewModels {
        JourneyViewModel.factory(engine)
    }

    private val precautionViewModel: PrecautionViewModel by viewModels {
        viewModelFactory { initializer { PrecautionViewModel(activeSessionId = { appScope.activeSession.id.value }, gateway = EnginePrecautionGateway(engine)) } }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }
        guideVisible.value = savedInstanceState?.getBoolean("guide_visible")
            ?: (intent.action == Intent.ACTION_MAIN && !guidePrefs.getBoolean("acknowledged", false))
        setContent {
            val dark = com.emptor.app.ui.theme.Mono.night
            LaunchedEffect(dark) {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
            LaunchedEffect(Unit) {
                appScope.activeSession.id.collect {
                    val app = application as EmptorApplication
                    app.currentSessionId = it
                    app.manualCapture.bind(it)
                    app.productCapture.onSessionChanged(it)
                }
            }
            DecisionApp(appScope.navigator, appScope.activeSession, decisionViewModel,
                materialsViewModel, sessionViewModel, precautionViewModel, journeyViewModel,
                onShowGuide = { guideVisible.value = true },
            )
            if (guideVisible.value) {
                com.emptor.app.ui.UserGuideDialog(onDone = ::dismissGuide)
            }
        }
        if (savedInstanceState == null) handleIncoming(intent)
        if (savedInstanceState == null && sessionViewModel.ui.value.sessionId.isNullOrBlank()) {
            // 冷启自动接回上一次交易，避免一进来就停在「还没有开始的交易」。
            sessionViewModel.restoreSavedSession()
        }
        if (savedInstanceState == null && intent?.action == EmptorApplication.ACTION_CAPTURE_SHORTCUT) openCaptureShortcut()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // An incoming share or capture shortcut takes priority over the guide.
        if (intent.action != Intent.ACTION_MAIN) guideVisible.value = false
        else if (!guidePrefs.getBoolean("acknowledged", false)) guideVisible.value = true
        handleIncoming(intent)
        when (intent.action) {
            EmptorApplication.ACTION_CAPTURE_SHORTCUT -> openCaptureShortcut()
            Intent.ACTION_MAIN -> openCaptureReturnIfNeeded()
        }
    }

    /** A shortcut only opens the UI. It never silently starts reading, saves or submits materials. */
    private fun openCaptureShortcut() {
        val id = appScope.activeSession.id.value
        if (id.isNullOrBlank()) {
            appScope.navigator.openDirectory()
            android.widget.Toast.makeText(this, "请先选择或新建交易，再开始监听。", android.widget.Toast.LENGTH_SHORT).show()
        } else {
            appScope.navigator.returnToCapture(id)
            android.widget.Toast.makeText(this, "已打开页面采集", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    private fun openCaptureReturnIfNeeded() {
        val app=application as EmptorApplication
        val id=appScope.activeSession.id.value ?: return
        if (app.manualCapture.hasReturnableCapture(id)) appScope.navigator.returnToCapture(id)
    }

    override fun onResume() {
        super.onResume()
        (application as EmptorApplication).captureService?.checkNotificationSetting()
    }

    /** Sharing returns to the session directory, with material intake staged locally. */
    private fun openShareDestination() {
        val id = appScope.activeSession.id.value
        if (id != null) appScope.navigator.openSession(id) else appScope.navigator.openDirectory()
    }
    private fun handleIncoming(intent: Intent?) {
        val incoming = try {
            EntryPoint.parse(intent)
        } catch (_: RuntimeException) {
            materialsViewModel.selectSection(MaterialsSection.ADD)
            openShareDestination()
            materialsViewModel.showInputError("这份分享无法读取，请重新分享或在应用内选图。")
            return
        } ?: return
        materialsViewModel.selectSection(MaterialsSection.ADD)
        openShareDestination()
        when (incoming) {
            is IncomingShare.UriFiles ->
                materialsViewModel.prepareImages(incoming.uris.map { it.toString() }, "USER_SHARE")
            is IncomingShare.PlainText ->
                materialsViewModel.receiveSharedItems(
                    listOf(SubmitItem(kind = "TEXT", text = incoming.text, trigger = "USER_SHARE", provenance = "SHARED")),
                )
        }
    }
}
