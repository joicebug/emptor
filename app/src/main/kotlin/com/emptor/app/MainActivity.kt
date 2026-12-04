package com.emptor.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.core.view.WindowCompat
import androidx.compose.runtime.LaunchedEffect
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

/**
 * Android composition root. Inject one EngineApi and narrow shared contracts
 * (session ID + typed events). All domain logic lives in its own feature ViewModel.
 */
class MainActivity : ComponentActivity() {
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
            draftStore = PrivateTransactionDraftStore(applicationContext))
    }
    private val sessionViewModel: SessionViewModel by viewModels {
        SessionViewModel.factory(engine, appScope.activeSession, recoveryJournal)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }
        setContent {
            LaunchedEffect(Unit) {
                appScope.activeSession.id.collect {
                    val app = application as EmptorApplication
                    app.currentSessionId = it
                    app.manualCapture.bind(it)
                    app.productCapture.onSessionChanged(it)
                }
            }
            DecisionApp(appScope.navigator, appScope.activeSession, decisionViewModel,
                materialsViewModel, sessionViewModel)
        }
        if (savedInstanceState == null) handleIncoming(intent)
        if (savedInstanceState == null && sessionViewModel.ui.value.sessionId.isNullOrBlank()) {
            // 冷启自动接回上一次交易，避免一进来就停在「还没有开始的交易」。
            sessionViewModel.restoreSavedSession()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncoming(intent)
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
                    listOf(SubmitItem(kind = "TEXT", text = incoming.text, trigger = "USER_SHARE")),
                )
        }
    }
}
