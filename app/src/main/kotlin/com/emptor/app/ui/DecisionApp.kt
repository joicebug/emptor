package com.emptor.app.ui

import android.Manifest
import com.emptor.app.entry.CardKind
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.emptor.app.ui.products.*
import com.emptor.app.ui.components.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.*
import com.emptor.engine.api.JobState
import com.emptor.app.EmptorApplication
import com.emptor.app.capture.ProductCapture
import com.emptor.app.domain.ActiveSession
import com.emptor.app.ui.decision.*
import com.emptor.app.ui.journey.*
import com.emptor.app.ui.materials.*
import com.emptor.app.ui.navigation.*
import com.emptor.app.ui.session.*
import com.emptor.app.ui.dialogue.*
import com.emptor.app.ui.theme.EmptorTheme
import com.emptor.app.ui.theme.Mono

/** Shell-local view of the material being regrouped; no engine type crosses the boundary. */
private data class GroupEditTarget(val materialId: String, val groupKey: String?)

/** Two global tabs; intake and review are scoped to a real session. */
@Composable
internal fun DecisionApp(
    navigator: AppNavigator,
    activeSession: ActiveSession,
    decisions: DecisionViewModel,
    materials: MaterialsViewModel,
    sessions: SessionViewModel,
    precautionModel: PrecautionViewModel,
    journey: JourneyViewModel,
    onShowGuide: () -> Unit,
) {
    BackHandler(enabled = navigator.canGoBack) { navigator.back() }
    EmptorTheme {
        val logoHeightPx = with(LocalDensity.current) { 108.dp.toPx() }
        val keyboardVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
        val page = navigator.page
        val dialogueStates = rememberSaveableStateHolder()
        val tab = navigator.tab
        val app = LocalContext.current.applicationContext as? EmptorApplication
        val decisionUi by decisions.ui.collectAsState()
        val materialUi by materials.ui.collectAsState()
        val journeyUi = journey
        val sessionUi by sessions.ui.collectAsState()
        val autoSavedRevision = app?.manualCapture?.autoSavedRevision ?: 0L
        LaunchedEffect(autoSavedRevision) {
            if (autoSavedRevision > 0 && (page == AppPage.TradeDialogue || page == AppPage.SessionMaterials)) {
                materials.refreshMaterials()
            }
        }
        val session = sessionUi.history.value.orEmpty().firstOrNull { it.sessionId == sessionUi.sessionId }
        val groupData by sessions.groups.collectAsState()
        val tableData by sessions.groupTable.collectAsState()
        val groupSaving by sessions.groupSaving.collectAsState()
        val groupError by sessions.groupError.collectAsState()
        val journeyDecision by journey.decision.collectAsState()
        val precautionController = precautionModel.controller
        val precautionState by precautionController.state.collectAsState()
        val refreshPrecaution: () -> Unit = {
            when (page) {
                is AppPage.SessionDetail -> precautionController.refresh(page.id)
                is AppPage.ProductDetail -> precautionController.refresh(page.sessionId, page.groupKey.takeUnless { it == "UNGROUPED" })
                else -> Unit
            }
        }
        val rows = groupRows(groupData)
        val processing = materialUi.job?.value?.state in listOf(JobState.QUEUED,JobState.RUNNING) ||
            materialUi.analysis.value?.phase?.name == "PROCESSING" || decisionUi.analysis.value?.phase?.name == "PROCESSING"
        val ended = session?.endedAt != null || decisionUi.analysis.value?.ended == true
        var groupEdit by remember(page,sessionUi.sessionId) { mutableStateOf<GroupEditTarget?>(null) }
        var showGroupEditor by remember(page,sessionUi.sessionId) { mutableStateOf(false) }
        var groupEditedInDialog by remember(page,sessionUi.sessionId) { mutableStateOf(false) }
        val scopedJourneyOffers = scopedOffersForSession(
            decisionSessionId = journeyDecision.sessionId,
            activeSessionId = sessionUi.sessionId,
            offers = journeyDecision.offers,
        )
        val reloadProducts: () -> Unit = { sessions.refreshGroups(); materials.refreshMaterials(); decisions.refreshSummary(); sessions.refreshHistory() }
        val refreshAfterGroupChange: () -> Unit = {
            reloadProducts(); journey.refreshDecision(); materials.analyzePending()
        }
        val refreshInsideGroupDialog: () -> Unit = {
            materials.refreshMaterials(); decisions.refreshSummary(); sessions.refreshHistory(); journey.refreshDecision()
        }
        LaunchedEffect(showGroupEditor) {
            if (showGroupEditor) {
                groupEditedInDialog = false
                sessions.refreshGroups()
                materials.refreshMaterials()
            }
        }
        LaunchedEffect(groupEdit?.materialId, sessionUi.sessionId) {
            val id = sessionUi.sessionId ?: return@LaunchedEffect
            if (groupEdit != null && (journeyDecision.sessionId != id || !journeyDecision.offersLoaded)) {
                journey.loadDecision(id)
            }
        }
        val productCapture = app?.productCapture
        val captureNotice = productCapture?.notice
        LaunchedEffect(captureNotice) {
            if (captureNotice?.saved == true && captureNotice.destination.sessionId == sessionUi.sessionId) reloadProducts()
        }
        val refreshEnabled = page in listOf(AppPage.Root, AppPage.SessionMaterials, AppPage.TradeDialogue, AppPage.LegacyReview, AppPage.Archive, AppPage.Evidence) ||
            page is AppPage.SessionDetail || page is AppPage.ProductDetail || page is AppPage.Comparison || page is AppPage.Point || page is AppPage.Material ||
            page is AppPage.Journey || page is AppPage.JourneyIntent || page is AppPage.JourneyOffer || page is AppPage.JourneyDecision ||
            page is AppPage.JourneyCheckout || page is AppPage.JourneyPurchase || page is AppPage.JourneyPurchases || page is AppPage.JourneyPreferences
        val pullLogoState = rememberPullLogoState {
            fun outcome(vararg status: UiStatus): RefreshResult = when {
                status.any { it == UiStatus.ERROR || it == UiStatus.LOADING } -> RefreshResult.FAILED
                else -> RefreshResult.UPDATED
            }
            when (val destination = page) {
                is AppPage.Point -> {
                    if (decisions.ui.value.actionSubmitting) RefreshResult.UNAVAILABLE
                    else { decisions.refreshForPull(pointId = destination.id); outcome(decisions.ui.value.detail.status) }
                }
                AppPage.Evidence -> {
                    if (decisions.ui.value.anchor == null) RefreshResult.UNAVAILABLE
                    else { decisions.refreshForPull(evidence = true); outcome(decisions.ui.value.image.status, decisions.ui.value.anchorText.status) }
                }
                is AppPage.Material, AppPage.SessionMaterials -> {
                    if (activeSession.id.value == null) RefreshResult.UNAVAILABLE
                    else {
                        materials.refreshForPull(materialId = (destination as? AppPage.Material)?.id)
                        val data = materials.ui.value
                        if (destination is AppPage.Material) outcome(data.materials.status, data.analysis.status, data.image.status, data.originalText.status)
                        else outcome(data.materials.status, data.analysis.status)
                    }
                }
                AppPage.TradeDialogue -> {
                    if (activeSession.id.value == null) RefreshResult.UNAVAILABLE
                    else {
                        materials.refreshForPull(); decisions.refreshForPull()
                        outcome(materials.ui.value.materials.status, decisions.ui.value.points.status, decisions.ui.value.analysis.status)
                    }
                }
                AppPage.LegacyReview -> {
                    if (activeSession.id.value == null) RefreshResult.UNAVAILABLE
                    else { decisions.refreshForPull(); val data = decisions.ui.value; outcome(data.summary.status, data.points.status, data.analysis.status) }
                }
                is AppPage.SessionDetail, is AppPage.ProductDetail, is AppPage.Comparison -> {
                    sessions.refreshForPull()
                    sessions.refreshGroupData(destination is AppPage.Comparison || destination is AppPage.ProductDetail)
                    materials.refreshForPull(); decisions.refreshForPull()
                    refreshPrecaution()
                    outcome(sessions.groups.value.status, materials.ui.value.materials.status, decisions.ui.value.analysis.status, if(destination is AppPage.Comparison || destination is AppPage.ProductDetail) sessions.groupTable.value.status else UiStatus.READY)
                }
                is AppPage.Journey, is AppPage.JourneyIntent, is AppPage.JourneyOffer,
                is AppPage.JourneyDecision, is AppPage.JourneyCheckout,
                is AppPage.JourneyPurchase, is AppPage.JourneyPurchases,
                is AppPage.JourneyPreferences -> refreshJourney(journey, destination)
                AppPage.Archive -> outcome(sessions.refreshArchiveForPull())
                AppPage.Root -> { sessions.refreshForPull(); outcome(sessions.ui.value.history.status) }
                else -> RefreshResult.UNAVAILABLE
            }
        }
        val openMaterials: () -> Unit = {
            materials.selectSection(MaterialsSection.ADD)
            navigator.openMaterials()
        }
        val openReview: () -> Unit = {
            decisions.selectSection(DecisionSection.CHECKLIST)
            navigator.openLegacyReview()
        }
        // Both root tabs consume the same history; a tab switch is not a data invalidation.
        LaunchedEffect(page, session?.endedAt, sessionUi.sessionId) {
            when (page) {
                AppPage.Root -> sessions.refreshHistory()
                is AppPage.SessionDetail -> reloadProducts()
                is AppPage.ProductDetail -> { reloadProducts(); sessions.refreshGroupTable() }
                is AppPage.Comparison -> { reloadProducts(); sessions.refreshGroupTable() }
                AppPage.LegacyReview -> decisions.refreshSummary()
                AppPage.SessionMaterials -> materials.refreshVisible()
                AppPage.TradeDialogue -> { materials.refreshVisible(); decisions.refreshSummary(); sessionUi.sessionId?.let { journey.prepareIntent(it, force = true) } }
                AppPage.Archive -> sessions.refreshArchive()
                // 购买旅程各页在自身内容里只发起一次读取；这里不再重复触发，下拉刷新走 refreshJourney。
                is AppPage.Journey, is AppPage.JourneyIntent, is AppPage.JourneyOffer,
                is AppPage.JourneyDecision, is AppPage.JourneyCheckout,
                is AppPage.JourneyPurchase, is AppPage.JourneyPurchases,
                is AppPage.JourneyPreferences -> Unit
                else -> Unit
            }
        }
        LaunchedEffect(page, sessionUi.sessionId, materialUi.analysis.value?.phase, groupSaving) { refreshPrecaution() }
        // P0-01：返回目录即暂停该交易的自动采集；无明确目标时新页面不得写入旧交易。
        LaunchedEffect(page) {
            if (page == AppPage.Root) app?.manualCapture?.pauseAutoReading()
        }
        LaunchedEffect(tab, page) { pullLogoState.reset() }
        val finishedJob = materialUi.job?.value
        LaunchedEffect(finishedJob?.jobId, finishedJob?.state) {
            if (finishedJob?.state == JobState.DONE || finishedJob?.state == JobState.FAILED) {
                decisions.refreshSummary()
                sessions.refreshHistory()
                sessions.refreshGroups()
                refreshPrecaution()
                if(page is AppPage.Comparison || page is AppPage.ProductDetail) sessions.refreshGroupTable()
                if (page is AppPage.Journey || page is AppPage.JourneyDecision || page is AppPage.JourneyOffer) journey.refreshDecision()
            }
        }
        LaunchedEffect(decisionUi.detail.value?.status) {
            if (decisionUi.detail.value?.status != null && decisionUi.detail.value?.status != "PENDING") { sessions.refreshHistory(); sessions.refreshGroups() }
        }
        groupEdit?.let { target ->
            val targetMaterial = materialUi.materials.value.orEmpty().firstOrNull { it.materialId == target.materialId }
            val materialSummary = targetMaterial?.let { "${it.seq}. ${it.title?.takeIf { t -> t.isNotBlank() } ?: it.kind}" }
            val scopedOffer = scopedJourneyOffers.firstOrNull { it.groupKey == materialGroupKey(target.groupKey) }
            val offerSummary = scopedOffer?.let {
                "商家 ${it.merchant?.takeIf { m -> m.isNotBlank() } ?: "未填写"} · 档位 ${it.selectedSpec.takeIf { s -> s.isNotBlank() } ?: "未填写"}"
            }
            ProductGroupPicker(
                choices = orderedGroupRows(rows.value.orEmpty()).filterNot { it.ungrouped }.map { it.key to it.title } + listOf("UNGROUPED" to "未归类"),
                currentKey = materialGroupKey(target.groupKey), saving=groupSaving, error=groupError,
                materialSummary = materialSummary, offerSummary = offerSummary,
                onDismiss={ groupEdit=null; sessions.clearGroupError() },
                onConfirm={ key -> sessionUi.sessionId?.let { id -> sessions.changeMaterialGroup(id,listOf(target.materialId),key) {
                    groupEdit=null; refreshAfterGroupChange()
                } } },
                onCreate={ title -> sessionUi.sessionId?.let { id -> sessions.createGroup(id,listOf(target.materialId),title) {
                    groupEdit=null; refreshAfterGroupChange()
                } } },
                onUndo={ sessionUi.sessionId?.let { id -> sessions.undoLastGroupChange(id) {
                    groupEdit=null; refreshAfterGroupChange()
                } } },
            )
        }
        if (showGroupEditor) {
            ManualGroupDialog(
                groups = groupData.value.orEmpty(),
                groupsStatus = groupData.status,
                groupsError = groupData.message,
                materials = materialUi.materials.value.orEmpty(),
                offers = scopedJourneyOffers,
                saving = groupSaving,
                processing = processing,
                historical = ended,
                error = groupError,
                onMove = { ids, target, onSuccess -> sessionUi.sessionId?.let { id ->
                    sessions.changeMaterialGroup(id, ids, target) {
                        groupEditedInDialog = true
                        onSuccess()
                        refreshInsideGroupDialog()
                    }
                } },
                onCreate = { ids, title, onSuccess -> sessionUi.sessionId?.let { id ->
                    sessions.createGroup(id, ids, title) {
                        groupEditedInDialog = true
                        onSuccess()
                        refreshInsideGroupDialog()
                    }
                } },
                onUndo = { onSuccess -> sessionUi.sessionId?.let { id ->
                    sessions.undoLastGroupChange(id) {
                        groupEditedInDialog = true
                        onSuccess()
                        refreshInsideGroupDialog()
                    }
                } },
                onReload = { sessions.refreshGroups(); materials.refreshMaterials(); journey.refreshDecision() },
                onDismiss = {
                    showGroupEditor = false
                    sessions.clearGroupError()
                    if (groupEditedInDialog) {
                        groupEditedInDialog = false
                        materials.analyzePending()
                    }
                },
            )
        }
        val global = page == AppPage.Root && tab == MainTab.CHAT
        val chat = remember { GlobalConversation() }
        val chatScope = rememberCoroutineScope()
        val interestStore = remember(app) { app?.let(::InterestStore) }
        val board = remember(sessionUi.sessionId, interestStore) {
            sessionUi.sessionId?.let { id ->
                interestStore?.let { store ->
                    ParameterBoard(id, store,
                        openProduct = { navigator.openProduct(id,it) },
                        compare = { navigator.openComparison(id) },
                        evidence = { decisions.loadAnchor(it, verified = true); navigator.openEvidence() },
                        dialogue = navigator::openDialogue,
                    )
                }
            }
        }
        LaunchedEffect(board, page, materialUi.materials, materialUi.analysis.value?.phase, groupData, tableData, session?.title) {
            if (board == null || app == null || page !is AppPage.ProductDetail &&
                page !is AppPage.Comparison && page != AppPage.TradeDialogue) return@LaunchedEffect
            try {
                board.data = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    readParameters(app.engine, board.sessionId, session?.title.orEmpty())
                }
                board.problem = false
                board.ready = true
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (_: Exception) {
                board.problem = true
                board.ready = false
            }
        }
        Scaffold(
            modifier = Modifier.fillMaxSize().background(Mono.White).imePadding(),
            containerColor = Mono.Paper,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            bottomBar = {
                if (!global && !keyboardVisible && page == AppPage.Root) BottomDock(
                    selected = tab, onSelect = navigator::selectTab,
                )
            },
        ) { padding ->
            Box(
                modifier = Modifier.fillMaxSize()
                    .then(if (refreshEnabled) Modifier.nestedScroll(pullLogoState.nestedConnection)
                        .releasePullLogoOnPointerUp(pullLogoState)
                        .semantics { customActions = listOf(CustomAccessibilityAction("刷新当前页面") { pullLogoState.requestRefresh(); true }) }
                    else Modifier)
                    .padding(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding())
                    .statusBarsPadding()
                    .then(if (page != AppPage.Root) Modifier.navigationBarsPadding() else Modifier)
                    .background(Mono.sky),
            ) {
                PullLogoOverlay(pullLogoState, logoHeightPx) {
                    CompositionLocalProvider(LocalParameters provides board) {
                    SpatialPage(Pair(tab, page)) {
                        when (page) {
                            AppPage.Root -> if (tab == MainTab.CHAT) GlobalPage(
                                chat,chatScope,sessionUi.history.value.orEmpty(),keyboardVisible,
                                select=navigator::selectTab,
                                configure=navigator::openChatModel,
                                openChat={ id ->
                                    app?.manualCapture?.stop()
                                    if (sessions.selectSession(id)) navigator.openSessionChat()
                                    else sessions.refreshHistoryThen {
                                        if (navigator.tab == MainTab.CHAT && navigator.page == AppPage.Root &&
                                            sessions.selectSession(id)
                                        ) navigator.openSessionChat()
                                    }
                                },
                                onSessionsChanged={ sessions.refreshHistory() },
                                create=navigator::openNewProductSession,
                                createPlan={ plan, openCapture ->
                                    app?.manualCapture?.stop()
                                    sessions.createSessionWithIntent(
                                        title = plan.title,
                                        intent = com.emptor.engine.api.IntentDraft(
                                            purpose = plan.purpose,
                                            budgetMinor = plan.budgetMinor,
                                            currency = plan.currency,
                                            requiredConditions = plan.requiredConditions,
                                            usePersonalHistory = chat.buyerTarget != com.emptor.engine.api.BuyerTarget.OTHER,
                                        ),
                                        onCreated = { _ ->
                                            navigator.openSessionChat()
                                            if (openCapture) navigator.openSessionPermissions()
                                        },
                                        onError = { msg ->
                                            app?.let { android.widget.Toast.makeText(it, msg, android.widget.Toast.LENGTH_SHORT).show() }
                                        },
                                    )
                                },
                                purchases={navigator.openJourneyPurchases()},
                                memory={navigator.openJourneyPreferences()}
                            ) else if (tab == MainTab.DECISIONS) SessionDirectoryScreen(
                                sessionUi, navigator::openNewProductSession,
                                onOpen = { id ->
                                    app?.manualCapture?.stop()
                                    // 收口材料页入口：点进会话直接进入新版极净瓷白会话页，消除 v3/v4 割裂感
                                    if (sessions.selectSession(id)) navigator.openSessionChat()
                                },
                                onOpenProduct = { id, key ->
                                    app?.manualCapture?.stop()
                                    if (sessions.selectSession(id)) {
                                        navigator.openSession(id)
                                        navigator.openProduct(id,key)
                                    }
                                },
                                onRefresh = pullLogoState::requestRefresh,
                                processingSessionId = sessionUi.sessionId.takeIf { processing },
                                pendingShareCount=materialUi.pendingShare.size,
                                intakeNotice=materialUi.intakeError,
                                onDelete = { id ->
                                    if (sessionUi.sessionId == id) app?.manualCapture?.stop()
                                    sessions.deleteSession(id) { interestStore?.remove(id) }
                                },
                            ) else MyScreen(
                                sessionUi, navigator::openArchive, navigator::openPrivacy,
                                navigator::openCaptureSettings, navigator::openSessionModel, navigator::openAbout,
                                onShowGuide = onShowGuide,
                                onRefresh = pullLogoState::requestRefresh,
                                onPurchases = { navigator.openJourneyPurchases() },
                                onPreferences = { navigator.openJourneyPreferences() },
                            )
                            is AppPage.SessionDetail -> {
                                if (sessionUi.sessionId != page.id || session == null) {
                                    Column(Modifier.padding(20.dp)) { BackRow("交易目录", { navigator.back() }); CalmMeta("正在读取交易…"); TextButton(onClick=reloadProducts){Text("重新读取")} }
                                } else ProductDirectory(
                                    title=session.title.ifBlank { "未命名交易 · " + directoryTime(session.createdAt) },
                                    groups=rows, historical=ended, onBack={navigator.back()},
                                    onCapture=navigator::openSessionPermissions, onComparison={navigator.openComparison(page.id)},
                                    onGroup={key -> navigator.openProduct(page.id,key)}, onRetry=pullLogoState::requestRefresh,
                                    onDialogue=navigator::openDialogue, onEnd={app?.manualCapture?.stop();sessions.endCurrentSession()},
                                    onDelete={ app?.manualCapture?.stop(); sessions.deleteSession(page.id) { interestStore?.remove(page.id) }; navigator.back() },
                                    processing=processing, changing=sessionUi.changing || groupSaving, notice=sessionUi.sessionNotice ?: materialUi.recoveryNotice ?: materialUi.intakeError,
                                    pendingShareCount=materialUi.pendingShare.size,
                                    headline=analysisHeadline(materialUi.analysis,materialUi.job),
                                    roundLines=if (!ended && materialUi.analysis.status == UiStatus.READY &&
                                        materialUi.job?.status !in listOf(UiStatus.LOADING, UiStatus.ERROR))
                                        modelRoundLines(roundJobFor(materialUi.analysis, materialUi.job?.value))
                                    else emptyList(),
                                    sessionId=page.id,
                                    leads=if(decisionUi.leadSessionId == page.id) decisionUi.leads else DataState(UiStatus.EMPTY),
                                    onLeadAnchor={ anchor -> decisions.loadAnchor(anchor, verified = false); navigator.openEvidence() },
                                    precaution=precautionState.scoped(page.id), onRetryPrecaution=refreshPrecaution,
                                    onSaveUseCase={ input -> precautionController.save(page.id, input) },
                                    onRecheckPrecaution=materials::analyzePending,
                                    onJourney={ navigator.openJourney(page.id) },
                                )
                            }
                            is AppPage.ProductDetail -> {
                                val group=rows.value.orEmpty().firstOrNull { it.key==page.groupKey }.takeIf { sessionUi.sessionId==page.sessionId }
                                if (group == null) Column(Modifier.padding(20.dp)) {
                                    BackRow("商品目录",{navigator.back()})
                                    CalmMeta(if(rows.status==UiStatus.LOADING) "正在读取商品…" else if(rows.status==UiStatus.ERROR) "商品读取失败" else "该商品组已无材料或不存在")
                                    TextButton(onClick=reloadProducts){Text("重新读取")}
                                } else {
                                    val scopedMaterials=groupMaterials(page.groupKey,materialUi.materials.value.orEmpty())
                                    val scopedPoints=groupPoints(page.groupKey,decisionUi.points.value.orEmpty().filter{it.sessionId==page.sessionId},scopedMaterials)
                                    val destination = ProductCapture.Destination(page.sessionId, page.groupKey, group.title)
                                    val hasCaptureRequest = productCapture?.pending?.let {
                                        it.sessionId == page.sessionId && it.groupKey == page.groupKey
                                    } == true
                                    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
                                        productCapture?.prepare(destination)
                                    }
                                    ProductDetail(group,scopedPoints,scopedMaterials,ended,
                                        onBack={navigator.back()},
                                        onCaptureOne={
                                            if (app != null && Build.VERSION.SDK_INT >= 33 &&
                                                app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                                            ) notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                                            else productCapture?.prepare(destination)
                                        },
                                        captureInProgress=productCapture?.pending != null,
                                        onCancelCapture=if (hasCaptureRequest && productCapture?.saving == false)
                                            ({ productCapture.cancel(destination) }) else null,
                                        captureNotice=captureNotice?.takeIf {
                                            it.destination.sessionId == page.sessionId && it.destination.groupKey == page.groupKey
                                        }?.text,
                                        onCaptureSettings=navigator::openSessionPermissions,
                                        onPoint={id -> decisions.loadPoint(id); navigator.openPoint(id)},
                                        onMaterial={m -> materials.loadMaterialImage(m); navigator.openMaterial(m.materialId)},
                                        onChangeGroup={m -> sessions.clearGroupError(); groupEdit=GroupEditTarget(m.materialId,m.groupKey)},
                                        onAnchor={a -> decisions.loadAnchor(a); navigator.openEvidence()},
                                        materialsStatus=materialUi.materials.status, pointsStatus=decisionUi.points.status,
                                        processing=processing || groupSaving || rows.status!=UiStatus.READY,
                                        onRetry=reloadProducts, onRecheck=materials::analyzePending,
                                        notice=materialUi.submission?.message ?: materialUi.recoveryNotice,
                                        analysisPhase=decisionUi.analysis.value?.phase,
                                        analysisJob=decisionUi.analysis.value?.latestJob,
                                        groupSummary=if (tableData.status==UiStatus.READY) DataState(UiStatus.READY,tableData.value?.let(::comparisonColumns)?.firstOrNull{it.groupKey==page.groupKey}) else DataState(tableData.status,message=tableData.message),
                                        onRetrySummary=sessions::refreshGroupTable,
                                        sessionId=page.sessionId, readText=materials::readDialogueText, readImage=materials::readDialogueImage,
                                        onRename={name -> sessions.renameGroup(page.sessionId,page.groupKey,name){ reloadProducts() }},
                                        onSupplementText={ text -> materials.submitGroupText(page.sessionId,page.groupKey,text) },
                                        onSupplementImages={ uris -> materials.submitGroupImages(page.sessionId,page.groupKey,uris) },
                                        precaution=precautionState.scoped(page.sessionId, page.groupKey.takeUnless { it == "UNGROUPED" }),
                                        onRetryPrecaution=refreshPrecaution,
                                    )
                                }
                            }
                            is AppPage.Comparison -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
                                BackRow("商品目录",{navigator.back()})
                                if (sessionUi.sessionId == page.sessionId) ParameterPanel(comparing=true,historical=ended)
                                val columns=tableData.value?.let(::comparisonColumns)?.filter { it.groupKey !in board?.choices?.excluded.orEmpty() }
                                when {
                                    sessionUi.sessionId!=page.sessionId -> CalmMeta("交易已切换，请返回目录")
                                    tableData.status==UiStatus.LOADING -> CalmMeta("正在读取横向对照…")
                                    tableData.status==UiStatus.ERROR || columns==null -> { CalmNote("无法读取对照表",tableData.message ?: "对照数据格式不完整"); TextButton(onClick=sessions::refreshGroupTable){Text("重试")} }
                                    else -> ProductComparison(columns,
                                        onOpenPoint={id -> decisions.loadPoint(id);navigator.openPoint(id)},
                                        onOpenGroup={key -> navigator.openProduct(page.sessionId,key)},
                                        onOpenAnchor={a -> decisions.loadAnchor(a); navigator.openEvidence()},
                                    )
                                }
                            }
                            AppPage.TradeDialogue -> dialogueStates.SaveableStateProvider("dialogue:" + (sessionUi.sessionId ?: "none")) {
                                val intentState by journey.intentAction.collectAsState()
                                val current = intentState.takeIf { it.sessionId == sessionUi.sessionId }
                                TradeDialogueScreen(
                                    initialIntent = current?.loadedIntent,
                                    intentLoading = current == null || current.loading || current.saving,
                                    intentError = current?.readError,
                                    retryIntent = { sessionUi.sessionId?.let { journey.prepareIntent(it, force = true) } },
                                    sessionId = sessionUi.sessionId,
                                    title = session?.title?.ifBlank { "未命名交易" } ?: "交易记录",
                                    ended = session == null || session.endedAt != null || decisionUi.analysis.value?.ended == true,
                                    onIntentUpdated = journey::acceptSessionChatIntent,
                                    onCard = { kind -> sessionUi.sessionId?.let { id ->
                                        when(kind) {
                                            CardKind.requirement_bar -> navigator.openJourneyIntent(id)
                                            CardKind.comparison_table -> navigator.openComparison(id)
                                            CardKind.confirmation_card -> openMaterials()
                                            CardKind.checkout_verify -> navigator.openJourneyCheckout(id)
                                            CardKind.delivery_verify -> navigator.openJourneyPurchases(id)
                                            CardKind.memory_hint_banner -> navigator.openJourneyPreferences()
                                        }
                                    } },
                                    intake = DialogueIntake(
                                        materials = materialUi.materials, analysis = materialUi.analysis,
                                        submission = materialUi.submission, job = materialUi.job,
                                        pendingShareCount = materialUi.pendingShare.size,
                                        textDraft = materialUi.textDraft, intakeReady = materialUi.intakeReady,
                                        intakeError = materialUi.intakeError, preparingImages = materialUi.preparingImages,
                                        uncertainSubmission = materialUi.uncertainSubmission,
                                        recoveryNotice = materialUi.recoveryNotice,
                                        taskRecoveryVerified = materialUi.taskRecoveryVerified,
                                        recoverableJob = materialUi.recoverableJob != null,
                                        receiptText=materialUi.receiptText.takeIf { materialUi.receiptJobId==(materialUi.job?.value ?: materialUi.analysis.value?.latestJob)?.jobId },
                                    ),
                                    review = DialogueReview(decisionUi.analysis, decisionUi.points,
                                        if (decisionUi.leadSessionId == sessionUi.sessionId) decisionUi.leads else DataState(UiStatus.EMPTY)),
                                    onOpenLeadAnchor = { anchor -> decisions.loadAnchor(anchor, verified = false); navigator.openEvidence() },
                                    onBack = { navigator.back() }, onRefresh = pullLogoState::requestRefresh,
                                    onDraft = materials::updateTextDraft,
                                    onSubmit = { text -> materials.submitText(text) },
                                    onAttach = openMaterials,
                                    onPrepareImages = { uris -> materials.prepareImages(uris, "USER_CAPTURE") },
                                    onCapture = navigator::openSessionPermissions,
                                    onResumeTask = materials::retryPendingJob,
                                    onReloadIntake = materials::reloadIntake,
                                    onOpenMaterial = { material -> materials.loadMaterialImage(material); navigator.openMaterial(material.materialId) },
                                    onOpenCitation = { material, box, quote ->
                                        materials.loadMaterialImage(material, box)
                                        if (quote.isNullOrBlank()) navigator.openMaterial(material.materialId)
                                        else navigator.openCitation(material.materialId, quote)
                                    },
                                    onPoint = { id -> decisions.loadPoint(id); navigator.openPoint(id) },
                                    onProgress = { materials.selectSection(MaterialsSection.ADD); navigator.openMaterials() },
                                    onRetryAnalysis = materials::analyzePending,
                                    onCopySuggestion = { suggestion ->
                                        app?.getSystemService(android.content.ClipboardManager::class.java)
                                            ?.setPrimaryClip(android.content.ClipData.newPlainText("交易确认问法", suggestion))
                                        app?.let { android.widget.Toast.makeText(it, "已复制问法", android.widget.Toast.LENGTH_SHORT).show() }
                                    },
                                    onModelSettings = navigator::openReviewModel,
                                    readText = materials::readDialogueText,
                                    readImage = materials::readDialogueImage,
                                )
                            }
                            AppPage.LegacyReview, is AppPage.Point, AppPage.Evidence -> DecisionRoute(
                                screen = when (page) {
                                    is AppPage.Point -> DecisionScreen.Detail(page.id)
                                    AppPage.Evidence -> DecisionScreen.Evidence
                                    else -> DecisionScreen.Summary
                                },
                                model = decisions, session = activeSession,
                                onOpenPoint = navigator::openPoint, onOpenEvidence = navigator::openEvidence,
                                onMaterials = { if(navigator.productOrigin!=null) navigator.back() else openMaterials() }, onSession = navigator::openDirectory,
                                onBack = { navigator.back() }, onRoot = { navigator.back() },
                                onModelSettings = navigator::openReviewModel,
                                legacyReadOnly = navigator.productOrigin == null || ended || processing || groupSaving,
                                expectedGroupKey = navigator.productOrigin?.groupKey,
                                evidenceBackLabel = evidenceBackLabelFor(navigator.previousPage),
                                detailBackLabel = if (navigator.previousPage == AppPage.TradeDialogue) "商品会话" else "决策清单",
                            )
                            AppPage.SessionMaterials, is AppPage.Material -> MaterialsRoute(
                                citation = (page as? AppPage.Material)?.quote,
                                screen = if (page is AppPage.Material) MaterialsScreen.Preview(page.id) else MaterialsScreen.List,
                                model = materials, session = activeSession,
                                onOpenMaterial = navigator::openMaterial, onDecisions = { sessionUi.sessionId?.let(navigator::openSession) },
                                onSession = navigator::openDirectory, onBack = { navigator.back() },
                                onRoot = navigator::openMaterials, onReadScreen = navigator::openSessionPermissions,
                                onModelSettings = navigator::openReviewModel, sessionTitle = session?.title,
                            )
                            AppPage.SessionNewProduct, AppPage.SessionPermissions, AppPage.SessionModel ->
                            if (page == AppPage.SessionNewProduct && tab == MainTab.CHAT && app != null) {
                                NewShoppingChat(chat, keyboardVisible, { navigator.back() }) { question ->
                                    chat.send(chatScope, app, { sessions.refreshHistory() }, newQuestion=question)
                                    navigator.back()
                                }
                            } else SessionRoute(
                                screen = when (page) {
                                    AppPage.SessionNewProduct -> SessionScreen.NewProduct
                                    AppPage.SessionPermissions -> SessionScreen.Permissions
                                    else -> SessionScreen.Model
                                },
                                model = sessions,
                                onMaterials = {
                                    sessionUi.sessionId?.let { navigator.openSession(it); navigator.openDialogue() }
                                },
                                onDecisions = { sessionUi.sessionId?.let(navigator::openSession) }, onPermissions = navigator::openSessionPermissions,
                                onBack = { navigator.back() },
                                onCaptured = { id ->
                                    if (id == sessionUi.sessionId) {
                                        materials.refreshMaterials()
                                        navigator.openDialogue()
                                    }
                                },
                                onModelChanged = { decisions.refreshSummary(); materials.refreshMaterials() },
                                modelBackLabel = when (tab) { MainTab.CHAT -> "聊天"; MainTab.DECISIONS -> "核对"; MainTab.SESSION -> "我的" },
                                onModelSettings = navigator::openSessionModel,
                            )
                            AppPage.Archive -> ArchiveScreen(sessions, onBack = { navigator.back() }, onRefresh = pullLogoState::requestRefresh)
                            AppPage.Privacy -> MyInformationScreen("数据与隐私", "交易材料保存于本机；启用模型核对时，经隐私检查的内容会发送至你配置的模型服务。", { navigator.back() })
                            AppPage.CaptureSettings -> CaptureSettingsScreen(app, { navigator.back() })
                            AppPage.About -> MyInformationScreen("关于", "交易有据 · 买前核验助手", { navigator.back() })
                            is AppPage.Journey -> JourneyHomeScreen(
                                page.sessionId, session?.title ?: page.sessionId, journey,
                                onBack = { navigator.back() },
                                onOpenIntent = { navigator.openJourneyIntent(page.sessionId) },
                                onOpenOffer = { groupKey, groupTitle ->
                                    navigator.openJourneyOffer(page.sessionId, groupKey, groupTitle)
                                },
                                onOpenDecision = { groupKey, offerId ->
                                    navigator.openJourneyDecision(page.sessionId, groupKey, offerId)
                                },
                                onOpenCheckout = { offerId -> navigator.openJourneyCheckout(page.sessionId, offerId) },
                                onOpenPurchase = { purchaseId -> navigator.openJourneyPurchase(purchaseId) },
                                onAnchor = { anchor ->
                                    decisions.loadAnchor(anchor, verified = false)
                                    navigator.openEvidence()
                                },
                                onOpenGroupEditor = { showGroupEditor = true },
                                historical = ended,
                            )
                            is AppPage.JourneyIntent -> JourneyIntentScreen(
                                page.sessionId, session?.title ?: page.sessionId, journey,
                                backLabel = if (navigator.previousPage == AppPage.TradeDialogue) "商品会话" else "交易详情",
                                onBack = { navigator.back() },
                                onContinue = { navigator.openJourneyDecision(page.sessionId) },
                            )
                            is AppPage.JourneyOffer -> JourneyOfferScreen(
                                page.sessionId, session?.title ?: page.groupTitle, page.groupKey, page.groupTitle,
                                journey, onAnchor = { anchor ->
                                    decisions.loadAnchor(anchor, verified = false)
                                    navigator.openEvidence()
                                },
                                onBack = { navigator.back() },
                                onSaved = { navigator.openJourneyDecision(page.sessionId, page.groupKey) },
                            )
                            is AppPage.JourneyDecision -> JourneyDecisionScreen(
                                page.sessionId, page.groupKey, page.offerId, journey,
                                onBack = { navigator.back() },
                                onCheckout = { offerId -> navigator.openJourneyCheckout(page.sessionId, offerId) },
                                onOpenPurchase = { purchaseId -> navigator.openJourneyPurchase(purchaseId) },
                                onAnchor = { anchor ->
                                    decisions.loadAnchor(anchor, verified = false)
                                    navigator.openEvidence()
                                },
                            )
                            is AppPage.JourneyCheckout -> JourneyCheckoutScreen(
                                page.sessionId, journeyUi.checkout.collectAsState().value, model = journey,
                                initialOfferId = page.offerId,
                                sessionTitle = session?.title,
                                onBack = { navigator.back() },
                                onSaved = { purchaseId -> navigator.openJourneyPurchase(purchaseId) },
                                onOfferEditor = { navigator.openJourneyDecision(page.sessionId) },
                                onOpenPurchase = { purchaseId -> navigator.openJourneyPurchase(purchaseId) },
                                onAnchor = { anchor ->
                                    decisions.loadAnchor(anchor, verified = false)
                                    navigator.openEvidence()
                                },
                            )
                            is AppPage.JourneyPurchase -> JourneyPurchaseDetailScreen(
                                page.purchaseId, journeyUi.purchaseDetail.collectAsState().value, model = journey,
                                onBack = { navigator.back() },
                                onPreferences = { navigator.openJourneyPreferences(page.purchaseId) },
                                onDeleted = { navigator.back() },
                                onAnchor = { anchor ->
                                    decisions.loadAnchor(anchor, verified = false)
                                    navigator.openEvidence()
                                },
                            )
                            is AppPage.JourneyPurchases -> JourneyPurchasesScreen(
                                sessionId = page.sessionId,
                                state = journeyUi.purchases.collectAsState().value, model = journey,
                                onBack = { navigator.back() },
                                onOpen = { purchaseId -> navigator.openJourneyPurchase(purchaseId) },
                            )
                            is AppPage.JourneyPreferences -> JourneyPreferencesScreen(
                                page.purchaseId, journeyUi.preferences.collectAsState().value, model = journey,
                                onBack = { navigator.back() },
                                onOpenPurchase = { purchaseId -> navigator.openJourneyPurchase(purchaseId) },
                            )
                            else -> {}
                        }
                    }
                    }
                }
            }
        }
    }
}

/**
 * 下拉刷新不能只回一个成功：必须真的重发当前 journey 页的读取，并等它落定后按状态反馈。
 * 页面首次进入的读取仍由各自的 screen 发起；这里只处理显式刷新，不重复加载。
 */
private suspend fun refreshJourney(journey: JourneyViewModel, page: AppPage): RefreshResult {
    when (page) {
        is AppPage.Journey -> {
            journey.refreshDecision()
            journey.loadPurchases(page.sessionId)
        }
        is AppPage.JourneyIntent -> journey.prepareIntent(page.sessionId, force = true)
        is AppPage.JourneyOffer -> journey.loadOfferEditor(page.sessionId, page.groupKey)
        is AppPage.JourneyDecision -> {
            if (journey.decision.value.sessionId == page.sessionId) journey.refreshDecision()
            else journey.loadDecision(page.sessionId, page.groupKey, page.offerId)
        }
        is AppPage.JourneyCheckout -> journey.loadCheckout(page.sessionId, page.offerId)
        is AppPage.JourneyPurchase -> journey.loadPurchaseDetail(page.purchaseId)
        is AppPage.JourneyPurchases -> journey.loadPurchases(page.sessionId)
        is AppPage.JourneyPreferences -> journey.loadPreferences()
        else -> return RefreshResult.UNAVAILABLE
    }
    journey.awaitLoads()
    return when (page) {
        is AppPage.Journey -> {
            val decision = journey.decision.value
            when {
                decision.sessionId != page.sessionId -> RefreshResult.FAILED
                decision.error != null || decision.loadWarning != null ||
                    journey.purchases.value.error != null -> RefreshResult.FAILED
                else -> RefreshResult.UPDATED
            }
        }
        is AppPage.JourneyIntent -> when {
            journey.intentAction.value.error != null -> RefreshResult.FAILED
            else -> RefreshResult.UPDATED
        }
        is AppPage.JourneyOffer -> {
            val state = journey.offerEditor.value
            when {
                state.error != null || state.materials.status == UiStatus.ERROR -> RefreshResult.FAILED
                else -> RefreshResult.UPDATED
            }
        }
        is AppPage.JourneyDecision -> {
            val state = journey.decision.value
            when {
                state.error != null || state.loadWarning != null -> RefreshResult.FAILED
                else -> RefreshResult.UPDATED
            }
        }
        is AppPage.JourneyCheckout -> {
            val state = journey.checkout.value
            when {
                state.error != null || state.materials.status == UiStatus.ERROR -> RefreshResult.FAILED
                else -> RefreshResult.UPDATED
            }
        }
        is AppPage.JourneyPurchase -> {
            val state = journey.purchaseDetail.value
            when {
                state.purchase.status == UiStatus.ERROR || state.outcomes.status == UiStatus.ERROR ||
                    state.preferencesLoadError != null -> RefreshResult.FAILED
                else -> RefreshResult.UPDATED
            }
        }
        is AppPage.JourneyPurchases -> when {
            journey.purchases.value.error != null -> RefreshResult.FAILED
            else -> RefreshResult.UPDATED
        }
        is AppPage.JourneyPreferences -> {
            val state = journey.preferences.value
            when {
                state.error != null || state.purchasesError != null -> RefreshResult.FAILED
                else -> RefreshResult.UPDATED
            }
        }
        else -> RefreshResult.UNAVAILABLE
    }
}

/** A single live destination eases into place with subtle spring scale & fade; no duplicated routes. */
@Composable
private fun SpatialPage(destination: Any, content: @Composable () -> Unit) {
    val entrance = remember(destination) { Animatable(0f) }
    LaunchedEffect(entrance) {
        entrance.animateTo(
            targetValue = 1f,
            animationSpec = androidx.compose.animation.core.spring(
                dampingRatio = 0.94f,
                stiffness = 185f,
            ),
        )
    }
    Box(Modifier.fillMaxSize().graphicsLayer {
        val progress = entrance.value.coerceIn(0f, 1f)
        val remaining = 1f - progress
        alpha = 0.84f + 0.16f * progress
        translationY = size.height * 0.012f * remaining
        scaleX = 1f - 0.012f * remaining
        scaleY = scaleX
        transformOrigin = TransformOrigin(0.5f, 0.5f)
    }) { content() }
}
