package com.emptor.app.ui.decision

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.lazy.rememberLazyListState
import com.emptor.app.data.PointAction
import com.emptor.app.domain.ActiveSession
import com.emptor.app.ui.components.BackRow
import com.emptor.app.ui.components.FeatureSidebar
import com.emptor.engine.api.Anchor

/** Only Decision pages and their local navigation callbacks are known here. */
sealed interface DecisionScreen {
    data object Summary : DecisionScreen
    data class Detail(val id: String) : DecisionScreen
    data object Evidence : DecisionScreen
}

@Composable
fun DecisionRoute(
    screen: DecisionScreen,
    model: DecisionViewModel,
    session: ActiveSession,
    onOpenPoint: (String) -> Unit,
    onOpenEvidence: () -> Unit,
    onMaterials: () -> Unit,
    onSession: () -> Unit,
    onBack: () -> Unit,
    onRoot: () -> Unit,
    onModelSettings: () -> Unit = onSession,
    onSeparateSession: () -> Unit = onSession,
) {
    val ui by model.ui.collectAsState()
    val sessionId by session.id.collectAsState()
    val context = LocalContext.current
    val listState = rememberLazyListState()

    val copySuggestion: (String) -> Unit = { suggestion ->
        context.getSystemService(ClipboardManager::class.java)
            ?.setPrimaryClip(ClipData.newPlainText("交易确认问法", suggestion))
        Toast.makeText(context, "已复制 · 可以发给卖家", Toast.LENGTH_SHORT).show()
    }

    FeatureSidebar(
        feature = "决策",
        items = DecisionSection.entries.map(DecisionSection::navItem),
        selectedId = ui.selectedSection.name,
        showSections = screen == DecisionScreen.Summary,
        onSelect = { id ->
            model.selectSection(DecisionSection.valueOf(id))
            if (screen != DecisionScreen.Summary) onRoot()
        },
    ) {
        when (screen) {
            DecisionScreen.Summary -> HomeScreen(
                section = ui.selectedSection,
                sessionId = sessionId,
                summaryState = ui.summary,
                analysisState = ui.analysis,
                onModelSettings = onModelSettings,
                onOpenPoint = { id ->
                    model.loadPoint(id)
                    onOpenPoint(id)
                },
                onSelectSection = model::selectSection,
                onRetry = model::refreshSummary,
                onAddMaterial = onMaterials,
                onOpenSession = onSession,
                onSeparateSession = onSeparateSession,
                listState = listState,
                pointsState = ui.points,
                onOpenAnchor = { anchor -> model.loadAnchor(anchor); onOpenEvidence() },
                onCopySuggestion = copySuggestion,
            )
            is DecisionScreen.Detail -> Column(Modifier.fillMaxSize()) {
            BackRow("决策清单", onBack = onBack)
            Box(Modifier.weight(1f)) {
                PointDetailScreen(
                    detail = ui.detail,
                    actionNotice = ui.actionNotice,
                    actionSubmitting = ui.actionSubmitting,
                    actionError = ui.actionError,
                    readOnly = ui.analysis.value?.ended == true,
                    onOpenAnchor = { anchor ->
                        model.loadAnchor(anchor)
                        onOpenEvidence()
                    },
                    onCopySuggestion = copySuggestion,
                    onRecordAction = { action -> model.recordAction(screen.id, action) },
                    onAddMaterial = onMaterials,
                    onBackToList = onBack,
                )
            }
        }
            DecisionScreen.Evidence -> Column(Modifier.fillMaxSize()) {
            BackRow("返回", onBack = onBack)
            Box(Modifier.weight(1f)) {
                val anchor = ui.anchor
                if (anchor != null) {
                    EvidenceScreen(anchor, ui.image, ui.anchorText)
                } else {
                    com.emptor.app.ui.components.CalmNote(
                        "暂无原文信息", "请返回确认点详情，重新选择出处。",
                    )
                }
            }
            }
        }
    }
}
