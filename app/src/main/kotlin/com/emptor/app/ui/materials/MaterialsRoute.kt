package com.emptor.app.ui.materials

import android.content.ClipboardManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.emptor.app.domain.ActiveSession
import com.emptor.app.ui.components.BackRow
import com.emptor.app.ui.components.CalmNote
import com.emptor.app.ui.components.LocalTaskTabs

/** Materials owns its four menu destinations, without knowing the Decision feature. */
sealed interface MaterialsScreen {
    data object List : MaterialsScreen
    data class Preview(val id: String) : MaterialsScreen
}

@Composable
fun MaterialsRoute(
    screen: MaterialsScreen,
    model: MaterialsViewModel,
    session: ActiveSession,
    onOpenMaterial: (String) -> Unit,
    onDecisions: () -> Unit,
    onSession: () -> Unit,
    onBack: () -> Unit,
    onRoot: () -> Unit,
    onReadScreen: () -> Unit = onSession,
    onModelSettings: () -> Unit = onSession,
    sessionTitle: String? = null,
    citation: String? = null,
) {
    val state by model.ui.collectAsState()
    val sessionId by session.id.collectAsState()
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            model.submitImages(uris.map { it.toString() }, "USER_CAPTURE")
        }
    }
    val paste: () -> Unit = {
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        val text = clipboard?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
        if (text.isBlank()) {
            model.showInputError("剪贴板里还没有文字，请复制内容后重试。")
        } else {
            model.submitText(text)
            model.selectSection(MaterialsSection.ADD)
        }
    }

    Column(Modifier.fillMaxSize()) {
        if (screen == MaterialsScreen.List) {
            BackRow("交易", onBack)
            LocalTaskTabs(MaterialsSection.entries, state.selectedSection, { it.label }, model::selectSection)
        }
        Box(Modifier.weight(1f)) {
        when (screen) {
            MaterialsScreen.List -> MaterialInputSection(
                section = state.selectedSection,
                sessionId = sessionId,
                materials = state.materials,
                submission = state.submission,
                job = state.job,
                recoverableJob = state.recoverableJob,
                recoveryNotice = state.recoveryNotice,
                analysis = state.analysis,
                recentJobs = state.recentJobs,
                pendingShareCount = state.pendingShare.size,
                pendingShares = state.pendingShare,
                uncertainItems = state.uncertainItems,
                receiptText=state.receiptText.takeIf { state.receiptJobId==(state.job?.value ?: state.analysis.value?.latestJob)?.jobId },
                intakeReady = state.intakeReady,
                intakeError = state.intakeError,
                pendingOtherSessions = state.pendingOtherSessions,
                uncertainSubmission = state.uncertainSubmission,
                taskRecoveryVerified = state.taskRecoveryVerified,
                onReloadIntake = model::reloadIntake,
                draft = state.textDraft,
                onDraftChange = model::updateTextDraft,
                preparingImages = state.preparingImages > 0,
                onSubmitPendingShare = model::submitPendingShare,
                onDiscardPendingShare = model::discardPendingShare,
                onRemovePending = model::discardPendingItem,
                readText=model::readDialogueText, readImage=model::readDialogueImage,
                onChooseImages = { picker.launch(arrayOf("image/*")) },
                onPaste = paste,
                onSubmitText = { text ->
                    model.submitText(text)
                    model.selectSection(MaterialsSection.ADD)
                },
                onSelectSection = model::selectSection,
                onOpenSession = onSession,
                onOpenMaterial = { material ->
                    model.loadMaterialImage(material)
                    onOpenMaterial(material.materialId)
                },
                onRefresh = model::refreshVisible,
                onResumePendingJob = model::retryPendingJob,
                onForgetPendingJob = model::dismissPendingJob,
                onAnalyzePending = model::analyzePending,
                onReadScreen = onReadScreen,
                onModelSettings = onModelSettings,
                sessionTitle = sessionTitle,
            )
            is MaterialsScreen.Preview -> Column(Modifier.fillMaxSize()) {
                BackRow("材料清单", onBack)
                Box(Modifier.weight(1f)) {
                    val material = state.previewMaterial?.takeIf { it.materialId == screen.id }
                    if (material == null) {
                        CalmNote("材料暂不可用", "请返回清单重新打开。")
                    } else {
                        MaterialPreviewScreen(
                            citation = citation,
                            material = material,
                            image = state.image,
                            originalText = state.originalText,
                            lines=state.lines, onSelectLine=model::selectMaterialLine, onRetry={model.loadMaterialImage(material)},
                            onBack = onBack,
                            onDecisions = onDecisions,
                        )
                    }
                }
            }
        }
    }
}
}
