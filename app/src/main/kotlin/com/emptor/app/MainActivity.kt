package com.emptor.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.core.view.WindowCompat
import com.emptor.app.data.PointFeedbackStore
import com.emptor.app.entry.EntryPoint
import com.emptor.app.entry.IncomingShare
import com.emptor.app.entry.TemporaryTextMaterial
import com.emptor.app.fixture.FixtureEngineApi
import com.emptor.app.ui.DecisionApp
import com.emptor.app.ui.DecisionViewModel
import com.emptor.app.ui.navigation.MainTab

/**
 * A 的 Android 宿主，业务数据只取自 EngineApi。
 * 现在绑定 A 的 FixtureEngineApi；D 提供正式实现后换掉注入即可。
 */
class MainActivity : ComponentActivity() {
    private val engine by lazy { FixtureEngineApi(applicationContext) }
    private val viewModel: DecisionViewModel by viewModels {
        DecisionViewModel.factory(
            engine = engine,
            initialSessionId = FixtureEngineApi.READY_SESSION,
            feedback = PointFeedbackStore(applicationContext),
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }
        setContent { DecisionApp(viewModel) }
        if (savedInstanceState == null) handleIncoming(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncoming(intent)
    }

    private fun handleIncoming(intent: Intent?) {
        val incoming = EntryPoint.parse(intent) ?: return
        viewModel.selectTab(MainTab.MATERIALS)
        when (incoming) {
            is IncomingShare.UriFiles ->
                viewModel.submitMaterials(incoming.uris.map { it.toString() })
            is IncomingShare.PlainText -> try {
                val uri = TemporaryTextMaterial(this).createUri(incoming.text)
                viewModel.submitMaterials(listOf(uri.toString()))
            } catch (failure: Exception) {
                viewModel.showInputError(failure.message ?: "无法提交文本")
            }
        }
    }
}
