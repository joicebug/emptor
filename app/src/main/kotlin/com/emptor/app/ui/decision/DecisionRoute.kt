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
import com.emptor.app.ui.components.LocalTaskTabs
import com.emptor.app.ui.components.CalmMeta
import com.emptor.engine.api.Anchor

/**
 * 判断确认点当前的归属是否仍是用户点进来时看到的那个组。
 *
 * 「未归类」在数据里是空 groupKey、在页面上是 `GroupStore.UNGROUPED`，
 * 直接 `==` 会让每个未归类的确认点一打开就报「归属已变化」——而用户什么都没改。
 */
private fun sameGroup(expected: String?, actual: String?): Boolean {
    fun norm(value: String?) = value?.takeIf { it.isNotBlank() && it != "UNGROUPED" }
    return norm(expected) == norm(actual)
}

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
    legacyReadOnly: Boolean = false,
    expectedGroupKey: String? = null,
    evidenceBackLabel: String = "确认点",
    detailBackLabel: String = "决策清单",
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

    Column(Modifier.fillMaxSize()) {
        if (screen == DecisionScreen.Summary) {
            BackRow("交易", onBack)
            CalmMeta("旧版会话核对 · 未按商品分组")
            LocalTaskTabs(DecisionSection.entries, ui.selectedSection, { it.label }, model::selectSection)
        }
        Box(Modifier.weight(1f)) {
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
                listState = listState,
                pointsState = ui.points,
                onOpenAnchor = { anchor -> model.loadAnchor(anchor); onOpenEvidence() },
                onCopySuggestion = copySuggestion,
                leadsState = if (ui.leadSessionId == sessionId) ui.leads else com.emptor.app.ui.DataState(com.emptor.app.ui.UiStatus.EMPTY),
                onOpenLeadAnchor = { anchor -> model.loadAnchor(anchor, verified = false); onOpenEvidence() },
            )
            is DecisionScreen.Detail -> Column(Modifier.fillMaxSize()) {
            BackRow(detailBackLabel, onBack = onBack)
            if (legacyReadOnly) CalmMeta("当前结果 · 仅供查看")
            Box(Modifier.weight(1f)) {
                val point = ui.detail.value
                if (point != null && expectedGroupKey != null && !sameGroup(expectedGroupKey, point.groupKey)) {
                    com.emptor.app.ui.components.CalmNote("确认点归属已变化", "请返回商品详情刷新后再查看。")
                } else PointDetailScreen(
                    detail = ui.detail,
                    actionNotice = ui.actionNotice,
                    actionSubmitting = ui.actionSubmitting,
                    actionError = ui.actionError,
                    readOnly = legacyReadOnly || ui.analysis.value?.ended == true,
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
            // BackRow 自己会在前面加「返回」，这里只写目标页名；文案按入口生成（P2-01）。
            BackRow(evidenceBackLabel, onBack = onBack)
            Box(Modifier.weight(1f)) {
                val anchor = ui.anchor
                if (anchor != null) {
                    EvidenceScreen(anchor, ui.image, ui.anchorText, verified = ui.anchorVerified)
                } else {
                    com.emptor.app.ui.components.CalmNote(
                        "暂无原文信息", "请返回${evidenceBackLabel}，重新选择出处。",
                    )
                }
            }
            }
        }
    }
}
}
