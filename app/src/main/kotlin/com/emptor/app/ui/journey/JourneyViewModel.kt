package com.emptor.app.ui.journey

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.emptor.app.ui.DataState
import com.emptor.app.ui.UiStatus
import com.emptor.app.ui.userFacingMessage
import com.emptor.engine.api.Anchor
import com.emptor.engine.api.Decision
import com.emptor.engine.api.EngineApi
import com.emptor.engine.api.EngineResult
import com.emptor.engine.api.Intent
import com.emptor.engine.api.IntentDraft
import com.emptor.engine.api.MaterialInfo
import com.emptor.engine.api.Offer
import com.emptor.engine.api.OfferDraft
import com.emptor.engine.api.OutcomeDraft
import com.emptor.engine.api.OutcomeEvent
import com.emptor.engine.api.Preference
import com.emptor.engine.api.PreferenceDraft
import com.emptor.engine.api.PriceComparison
import com.emptor.engine.api.Purchase
import com.emptor.engine.api.PurchaseDraft
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

internal data class IntentActionState(
    val sessionId: String = "",
    val saving: Boolean = false,
    val error: String? = null,
    val saved: Intent? = null,
    val loadedIntent: Intent? = null,
)

internal data class OfferEditorState(
    val sessionId: String = "",
    val groupKey: String = "",
    val loading: Boolean = false,
    val materials: DataState<List<MaterialInfo>> = DataState(UiStatus.EMPTY),
    val existing: Offer? = null,
    val saving: Boolean = false,
    val error: String? = null,
    val saved: Offer? = null,
)

internal data class DecisionUiState(
    val sessionId: String = "",
    val sessionTitle: String = "",
    val groupKey: String? = null,
    val groups: List<JourneyGroup> = emptyList(),
    val loading: Boolean = false,
    val offers: List<Offer> = emptyList(),
    val offersLoaded: Boolean = false,
    val purchases: List<Purchase> = emptyList(),
    val preferences: List<Preference> = emptyList(),
    val selectedOfferId: String? = null,
    val selectedPurchaseId: String? = null,
    val decision: Decision? = null,
    val comparison: DataState<PriceComparison> = DataState(UiStatus.EMPTY),
    val error: String? = null,
    val errorCode: String? = null,
    val expanded: Boolean = false,
)

internal data class JourneyGroup(
    val groupKey: String,
    val title: String,
    val materialCount: Int,
)

internal data class CheckoutUiState(
    val sessionId: String = "",
    val requestedOfferId: String? = null,
    val loading: Boolean = false,
    val offer: Offer? = null,
    val materials: DataState<List<MaterialInfo>> = DataState(UiStatus.EMPTY),
    val error: String? = null,
    val errorCode: String? = null,
    val saving: Boolean = false,
    val saveError: String? = null,
    val saveErrorCode: String? = null,
    val saved: Purchase? = null,
    val pendingRequestId: String? = null,
    val pendingFingerprint: String? = null,
)

internal data class PurchaseInput(
    val offerId: String,
    val offerVersion: Int,
    val paidMinor: Long,
    val quantityValue: String? = null,
    val quantityUnit: String? = null,
    val quantityCount: Int? = null,
    val comparisonKey: String? = null,
    val currency: String? = null,
    val feeScope: String? = null,
    val sourceOrderNo: String? = null,
    val note: String? = null,
    val evidence: List<Anchor> = emptyList(),
)

internal data class OutcomeInput(
    val commitment: String,
    val actualResult: String = "",
    val status: String = "PENDING",
    val refundMinor: Long? = null,
    val provenance: String = "USER_NOTE",
    val note: String? = null,
    val evidence: List<Anchor> = emptyList(),
    val correctsOutcomeId: String? = null,
)

internal data class PurchaseDetailUiState(
    val purchaseId: String = "",
    val loading: Boolean = false,
    val purchase: DataState<Purchase> = DataState(UiStatus.EMPTY),
    val outcomes: DataState<List<OutcomeEvent>> = DataState(UiStatus.EMPTY),
    val preferences: List<Preference> = emptyList(),
    val materials: DataState<List<MaterialInfo>> = DataState(UiStatus.EMPTY),
    val savingOutcome: Boolean = false,
    val outcomeError: String? = null,
    val outcomeErrorCode: String? = null,
    val outcomeNotice: String? = null,
    val savedOutcome: OutcomeEvent? = null,
    val pendingOutcomeRequestId: String? = null,
    val pendingOutcomeFingerprint: String? = null,
    val savingPreference: Boolean = false,
    val preferenceError: String? = null,
    val preferenceErrorCode: String? = null,
    val preferenceNotice: String? = null,
    val savedPreference: Preference? = null,
    val pendingPreferenceRequestId: String? = null,
    val pendingPreferenceFingerprint: String? = null,
    val deleting: Boolean = false,
    val deleteError: String? = null,
    val deleted: Boolean = false,
)

internal data class PurchasesUiState(
    val sessionFilter: String? = null,
    val loading: Boolean = false,
    val purchases: DataState<List<Purchase>> = DataState(UiStatus.EMPTY),
    val deletingId: String? = null,
    val error: String? = null,
    val notice: String? = null,
)

internal data class PreferencesUiState(
    val loading: Boolean = false,
    val preferences: DataState<List<Preference>> = DataState(UiStatus.EMPTY),
    val purchases: List<Purchase> = emptyList(),
    val revokingId: String? = null,
    val error: String? = null,
    val notice: String? = null,
)

/**
 * A-side state owner for the provincial purchase journey.
 * Every amount, decision item and comparison comes from EngineApi; this class only formats and
 * keeps request IDs stable across retries of the same draft.
 */
internal class JourneyViewModel(
    private val engine: EngineApi,
    private val idFactory: () -> String = { UUID.randomUUID().toString() },
) : ViewModel() {
    private val knownIntents = mutableMapOf<String, Intent>()

    private val mutableIntent = MutableStateFlow(IntentActionState())
    val intentAction = mutableIntent.asStateFlow()

    private val mutableOffer = MutableStateFlow(OfferEditorState())
    val offerEditor = mutableOffer.asStateFlow()

    private val mutableDecision = MutableStateFlow(DecisionUiState())
    val decision = mutableDecision.asStateFlow()

    private val mutableDecisionOffers = MutableStateFlow(DataState<List<Offer>>(UiStatus.LOADING))
    val decisionOffers = mutableDecisionOffers.asStateFlow()

    private val mutableCheckout = MutableStateFlow(CheckoutUiState())
    val checkout = mutableCheckout.asStateFlow()

    private val mutablePurchaseDetail = MutableStateFlow(PurchaseDetailUiState())
    val purchaseDetail = mutablePurchaseDetail.asStateFlow()

    private val mutablePurchases = MutableStateFlow(PurchasesUiState())
    val purchases = mutablePurchases.asStateFlow()

    private val mutablePreferences = MutableStateFlow(PreferencesUiState())
    val preferences = mutablePreferences.asStateFlow()

    private val mutableGlobalPurchases = MutableStateFlow(DataState<List<Purchase>>(UiStatus.LOADING))
    val globalPurchases = mutableGlobalPurchases.asStateFlow()

    private var globalPurchasesJob: Job? = null
    private var globalPurchasesToken = 0

    private var offerJob: Job? = null
    private var decisionJob: Job? = null
    private var checkoutJob: Job? = null
    private var detailJob: Job? = null
    private var purchasesJob: Job? = null
    private var preferencesJob: Job? = null
    private var offerToken = 0
    private var decisionToken = 0
    private var checkoutToken = 0
    private var detailToken = 0
    private var purchasesToken = 0
    private var preferencesToken = 0

    fun knownIntent(sessionId: String): Intent? = knownIntents[sessionId]

    fun prepareIntent(sessionId: String) {
        val cached = knownIntents[sessionId]
        mutableIntent.value = IntentActionState(sessionId = sessionId, loadedIntent = cached)
        if (cached != null) return
        // No dedicated getIntent in EngineApi: getDecision carries the intent when any offer exists.
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { engine.getDecision(sessionId) }
            val intent = (result as? EngineResult.Ok)?.data?.intent ?: return@launch
            knownIntents[sessionId] = intent
            val latest = mutableIntent.value
            if (latest.sessionId == sessionId && !latest.saving && latest.loadedIntent == null) {
                mutableIntent.value = latest.copy(loadedIntent = intent)
            }
        }
    }

    fun saveIntent(sessionId: String, draft: IntentDraft) {
        val current = mutableIntent.value
        if (current.saving) return
        mutableIntent.value = IntentActionState(sessionId = sessionId, saving = true)
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { engine.saveIntent(sessionId, draft) }
            if (mutableIntent.value.sessionId != sessionId) return@launch
            mutableIntent.value = when (result) {
                is EngineResult.Ok -> {
                    knownIntents[sessionId] = result.data
                    IntentActionState(sessionId = sessionId, saved = result.data, loadedIntent = result.data)
                }
                is EngineResult.Err -> IntentActionState(sessionId = sessionId, error = result.userFacingMessage())
            }
        }
    }

    fun loadOfferEditor(sessionId: String, groupKey: String) {
        offerToken += 1
        val token = offerToken
        offerJob?.cancel()
        mutableOffer.value = OfferEditorState(sessionId = sessionId, groupKey = groupKey, loading = true)
        offerJob = viewModelScope.launch {
            val materials = withContext(Dispatchers.IO) { engine.getMaterials(sessionId) }
            val offers = withContext(Dispatchers.IO) { engine.listOffers(sessionId) }
            if (token != offerToken) return@launch
            val materialState = when (materials) {
                is EngineResult.Ok -> DataState(UiStatus.READY, materials.data)
                is EngineResult.Err -> DataState(UiStatus.ERROR, message = materials.userFacingMessage())
            }
            when (offers) {
                is EngineResult.Ok -> mutableOffer.value = OfferEditorState(
                    sessionId = sessionId, groupKey = groupKey, loading = false,
                    materials = materialState,
                    existing = offers.data.firstOrNull { it.groupKey == groupKey && it.current },
                )
                is EngineResult.Err -> mutableOffer.value = OfferEditorState(
                    sessionId = sessionId, groupKey = groupKey, loading = false,
                    materials = materialState, error = offers.userFacingMessage(),
                )
            }
        }
    }

    fun saveOffer(sessionId: String, groupKey: String, draft: OfferDraft) {
        val current = mutableOffer.value
        if (current.saving || current.sessionId != sessionId || current.groupKey != groupKey) return
        mutableOffer.value = current.copy(saving = true, error = null, saved = null)
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { engine.confirmOffer(sessionId, groupKey, draft) }
            val latest = mutableOffer.value
            if (latest.sessionId != sessionId || latest.groupKey != groupKey) return@launch
            mutableOffer.value = when (result) {
                is EngineResult.Ok -> latest.copy(
                    saving = false, existing = result.data, saved = result.data, error = null,
                )
                is EngineResult.Err -> latest.copy(saving = false, error = result.userFacingMessage())
            }
        }
    }

    fun loadDecision(sessionId: String, groupKey: String? = null, offerId: String? = null) {
        val keepPurchase = mutableDecision.value.selectedPurchaseId
            .takeIf { mutableDecision.value.sessionId == sessionId }
        startDecisionLoad(sessionId, groupKey, offerId, keepPurchase)
    }

    fun refreshDecision() {
        val current = mutableDecision.value
        if (current.sessionId.isBlank()) return
        startDecisionLoad(current.sessionId, current.groupKey, current.selectedOfferId, current.selectedPurchaseId)
    }

    fun selectDecisionOffer(offerId: String) {
        val current = mutableDecision.value
        if (current.offers.none { it.offerId == offerId }) return
        val target = current.offers.first { it.offerId == offerId }
        startDecisionLoad(current.sessionId, target.groupKey, offerId, current.selectedPurchaseId)
    }

    fun selectDecisionPurchase(purchaseId: String?) {
        val current = mutableDecision.value
        if (current.sessionId.isBlank()) return
        if (current.selectedOfferId == null) return
        if (current.selectedPurchaseId == purchaseId) return
        startDecisionLoad(current.sessionId, current.groupKey, current.selectedOfferId, purchaseId)
    }

    fun toggleDecisionExpanded() {
        mutableDecision.value = mutableDecision.value.copy(expanded = !mutableDecision.value.expanded)
    }

    private fun startDecisionLoad(
        sessionId: String,
        groupKey: String?,
        offerId: String?,
        purchaseId: String?,
    ) {
        decisionToken += 1
        val token = decisionToken
        decisionJob?.cancel()
        val previous = mutableDecision.value
        mutableDecisionOffers.value = DataState(UiStatus.LOADING)
        mutableDecision.value = DecisionUiState(
            sessionId = sessionId,
            sessionTitle = previous.sessionTitle.takeIf { previous.sessionId == sessionId }.orEmpty(),
            groupKey = groupKey ?: previous.groupKey.takeIf { previous.sessionId == sessionId },
            groups = previous.groups.takeIf { previous.sessionId == sessionId }.orEmpty(),
            offers = previous.offers.takeIf { previous.sessionId == sessionId }.orEmpty(),
            offersLoaded = false,
            purchases = previous.purchases.takeIf { previous.sessionId == sessionId }.orEmpty(),
            preferences = previous.preferences.takeIf { previous.sessionId == sessionId }.orEmpty(),
            selectedOfferId = offerId,
            selectedPurchaseId = purchaseId,
            expanded = false,
            loading = false,
        )
        decisionJob = viewModelScope.launch {
            val sessionResult = withContext(Dispatchers.IO) { engine.listSessions() }
            val groupsResult = withContext(Dispatchers.IO) { engine.listGroups(sessionId) }
            val offersResult = withContext(Dispatchers.IO) { engine.listOffers(sessionId) }
            if (token != decisionToken) return@launch
            val sessionTitle = (sessionResult as? EngineResult.Ok)?.data
                ?.firstOrNull { it.sessionId == sessionId }?.title.orEmpty()
            val groups = (groupsResult as? EngineResult.Ok)?.data.orEmpty()
                .filter { it.groupKey.isNotBlank() }
                .sortedBy { it.title }
            val groupRows = groups.map { JourneyGroup(it.groupKey, it.title, it.materialCount) }
            mutableDecisionOffers.value = when (offersResult) {
                is EngineResult.Ok -> DataState(UiStatus.READY, offersResult.data)
                is EngineResult.Err -> DataState(UiStatus.ERROR, message = offersResult.userFacingMessage())
            }
            mutableDecision.value = mutableDecision.value.copy(
                sessionTitle = sessionTitle,
                groups = groupRows,
                loading = true,
            )
            val offers = (offersResult as? EngineResult.Ok)?.data.orEmpty()
            if (offersResult is EngineResult.Err) {
                mutableDecision.value = mutableDecision.value.copy(
                    loading = false, offersLoaded = true, error = offersResult.userFacingMessage(),
                    errorCode = offersResult.code,
                )
                return@launch
            }
            val purchasesResult = withContext(Dispatchers.IO) { engine.listPurchases(null) }
            val preferencesResult = withContext(Dispatchers.IO) { engine.listPreferences(true) }
            if (token != decisionToken) return@launch
            val purchases = (purchasesResult as? EngineResult.Ok)?.data.orEmpty()
            val preferences = (preferencesResult as? EngineResult.Ok)?.data.orEmpty()
            val resolvedOfferId = when {
                offerId != null -> offerId
                else -> previous.groupKey
                    ?.let { key -> offers.firstOrNull { it.groupKey == key }?.offerId }
                    ?: offers.maxByOrNull { it.updatedAt }?.offerId
            }
            val selected = offers.firstOrNull { it.offerId == resolvedOfferId }
            val nextPurchaseId = selected?.let { offer ->
                purchaseId?.takeIf { id -> purchases.any { it.purchaseId == id } } ?: purchases.firstOrNull {
                    it.offerSnapshot.offerId == offer.offerId ||
                        (it.comparisonKey != null && it.comparisonKey == offer.comparisonKey)
                }?.purchaseId
            }
            mutableDecision.value = mutableDecision.value.copy(
                offers = offers, offersLoaded = true, purchases = purchases, preferences = preferences,
                selectedOfferId = selected?.offerId,
                selectedPurchaseId = nextPurchaseId,
            )
            if (selected == null) {
                mutableDecision.value = mutableDecision.value.copy(
                    loading = false, decision = null,
                    comparison = DataState(UiStatus.EMPTY), error = null, errorCode = null,
                )
                return@launch
            }
            val decisionResult = withContext(Dispatchers.IO) {
                engine.getDecision(sessionId, selected.offerId, selected.version, purchaseId = nextPurchaseId)
            }
            if (token != decisionToken) return@launch
            when (decisionResult) {
                is EngineResult.Err -> mutableDecision.value = mutableDecision.value.copy(
                    loading = false, offersLoaded = true, offers = offers, purchases = purchases,
                    preferences = preferences, selectedOfferId = selected.offerId, decision = null,
                    comparison = DataState(UiStatus.EMPTY),
                    error = decisionResult.userFacingMessage(), errorCode = decisionResult.code,
                )
                is EngineResult.Ok -> {
                    val decision = decisionResult.data
                    decision.intent?.let { knownIntents[sessionId] = it }
                    // getDecision already embeds comparePaid when purchaseId != null.
                    val comparison = when (nextPurchaseId) {
                        null -> decision.comparison?.let { DataState(UiStatus.READY, it) }
                            ?: DataState<PriceComparison>(UiStatus.EMPTY)
                        else -> DataState(UiStatus.READY, decision.comparison)
                    }
                    mutableDecision.value = mutableDecision.value.copy(
                        loading = false, offers = offers, offersLoaded = true, purchases = purchases,
                        preferences = preferences, selectedOfferId = selected.offerId,
                        selectedPurchaseId = nextPurchaseId, decision = decision, comparison = comparison,
                        error = null, errorCode = null,
                    )
                }
            }
        }
    }

    fun loadCheckout(sessionId: String, offerId: String? = null) {
        checkoutToken += 1
        val token = checkoutToken
        checkoutJob?.cancel()
        mutableCheckout.value = CheckoutUiState(sessionId = sessionId, requestedOfferId = offerId, loading = true)
        checkoutJob = viewModelScope.launch {
            val offers = withContext(Dispatchers.IO) { engine.listOffers(sessionId) }
            val materials = withContext(Dispatchers.IO) { engine.getMaterials(sessionId) }
            if (token != checkoutToken) return@launch
            val materialState = when (materials) {
                is EngineResult.Ok -> DataState(UiStatus.READY, materials.data)
                is EngineResult.Err -> DataState(UiStatus.ERROR, message = materials.userFacingMessage())
            }
            when (offers) {
                is EngineResult.Err -> mutableCheckout.value = CheckoutUiState(
                    sessionId = sessionId, requestedOfferId = offerId, loading = false,
                    materials = materialState, error = offers.userFacingMessage(), errorCode = offers.code,
                )
                is EngineResult.Ok -> {
                    val selected = if (offerId == null) offers.data.maxByOrNull { it.updatedAt }
                    else offers.data.firstOrNull { it.offerId == offerId && it.current }
                    if (selected == null) {
                        mutableCheckout.value = CheckoutUiState(
                            sessionId = sessionId, requestedOfferId = offerId, loading = false,
                            materials = materialState,
                            error = if (offers.data.isEmpty())
                                "还没有确认所选档位和应付金额，请先回选档页确认。"
                            else "所选报价已不在当前版本中，请回选档页重新确认。",
                            errorCode = if (offers.data.isEmpty()) "E_OFFER_TIER_REQUIRED" else "E_OFFER_CHANGED",
                        )
                    } else {
                        mutableCheckout.value = CheckoutUiState(
                            sessionId = sessionId, requestedOfferId = offerId, loading = false,
                            offer = selected, materials = materialState,
                        )
                    }
                }
            }
        }
    }

    fun savePurchase(sessionId: String, input: PurchaseInput) {
        val current = mutableCheckout.value
        if (current.saving || current.saved != null) return
        val fingerprint = listOf(
            sessionId, input.offerId, input.offerVersion, input.paidMinor,
            input.quantityValue, input.quantityUnit, input.quantityCount,
            input.comparisonKey, input.currency, input.feeScope, input.sourceOrderNo,
            input.note, input.evidence.joinToString(",") { "${it.materialId}:${it.quote}" },
        ).joinToString("|")
        val requestId = if (current.pendingFingerprint == fingerprint && current.pendingRequestId != null)
            current.pendingRequestId else idFactory()
        mutableCheckout.value = current.copy(
            saving = true, saveError = null, saveErrorCode = null,
            pendingRequestId = requestId, pendingFingerprint = fingerprint,
        )
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                engine.savePurchase(sessionId, PurchaseDraft(
                    requestId = requestId, offerId = input.offerId, offerVersion = input.offerVersion,
                    paidMinor = input.paidMinor, quantityValue = input.quantityValue,
                    quantityUnit = input.quantityUnit, quantityCount = input.quantityCount,
                    comparisonKey = input.comparisonKey, currency = input.currency,
                    feeScope = input.feeScope, sourceOrderNo = input.sourceOrderNo,
                    note = input.note, evidence = input.evidence,
                ))
            }
            val latest = mutableCheckout.value
            if (latest.sessionId != sessionId) return@launch
            mutableCheckout.value = when (result) {
                is EngineResult.Ok -> latest.copy(
                    saving = false, saved = result.data, saveError = null, saveErrorCode = null,
                    pendingRequestId = null, pendingFingerprint = null,
                )
                is EngineResult.Err -> latest.copy(
                    saving = false, saveError = result.userFacingMessage(), saveErrorCode = result.code,
                )
            }
        }
    }

    fun loadPurchaseDetail(purchaseId: String) {
        detailToken += 1
        val token = detailToken
        detailJob?.cancel()
        mutablePurchaseDetail.value = PurchaseDetailUiState(purchaseId = purchaseId, loading = true)
        detailJob = viewModelScope.launch {
            val purchaseResult = withContext(Dispatchers.IO) { engine.getPurchase(purchaseId) }
            if (token != detailToken) return@launch
            if (purchaseResult is EngineResult.Err) {
                mutablePurchaseDetail.value = PurchaseDetailUiState(
                    purchaseId = purchaseId, loading = false,
                    purchase = DataState(UiStatus.ERROR, message = purchaseResult.userFacingMessage()),
                    outcomes = DataState(UiStatus.EMPTY),
                )
                return@launch
            }
            val purchase = (purchaseResult as EngineResult.Ok).data
            val outcomesResult = withContext(Dispatchers.IO) { engine.listOutcomes(purchaseId) }
            val preferencesResult = withContext(Dispatchers.IO) { engine.listPreferences(true) }
            val materialsResult = withContext(Dispatchers.IO) { engine.getMaterials(purchase.sessionId) }
            if (token != detailToken) return@launch
            mutablePurchaseDetail.value = PurchaseDetailUiState(
                purchaseId = purchaseId, loading = false,
                purchase = DataState(UiStatus.READY, purchase),
                outcomes = when (outcomesResult) {
                    is EngineResult.Ok -> DataState(
                        if (outcomesResult.data.isEmpty()) UiStatus.EMPTY else UiStatus.READY,
                        outcomesResult.data,
                    )
                    is EngineResult.Err -> DataState(UiStatus.ERROR, message = outcomesResult.userFacingMessage())
                },
                preferences = (preferencesResult as? EngineResult.Ok)?.data.orEmpty()
                    .filter { it.sourcePurchaseId == purchaseId },
                materials = when (materialsResult) {
                    is EngineResult.Ok -> DataState(UiStatus.READY, materialsResult.data)
                    is EngineResult.Err -> DataState(UiStatus.ERROR, message = materialsResult.userFacingMessage())
                },
            )
        }
    }

    fun appendOutcome(purchaseId: String, input: OutcomeInput) {
        val current = mutablePurchaseDetail.value
        if (current.savingOutcome || current.purchaseId != purchaseId) return
        val fingerprint = listOf(
            input.commitment, input.actualResult, input.status, input.refundMinor,
            input.provenance, input.note, input.correctsOutcomeId,
            input.evidence.joinToString(",") { "${it.materialId}:${it.quote}" },
        ).joinToString("|")
        val requestId = if (current.pendingOutcomeFingerprint == fingerprint && current.pendingOutcomeRequestId != null)
            current.pendingOutcomeRequestId else idFactory()
        mutablePurchaseDetail.value = current.copy(
            savingOutcome = true, outcomeError = null, outcomeErrorCode = null, outcomeNotice = null,
            savedOutcome = null, pendingOutcomeRequestId = requestId,
            pendingOutcomeFingerprint = fingerprint,
        )
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                engine.appendOutcome(purchaseId, OutcomeDraft(
                    commitment = input.commitment, actualResult = input.actualResult,
                    status = input.status, refundMinor = input.refundMinor,
                    provenance = input.provenance, note = input.note, evidence = input.evidence,
                    requestId = requestId, correctsOutcomeId = input.correctsOutcomeId,
                ))
            }
            val latest = mutablePurchaseDetail.value
            if (latest.purchaseId != purchaseId) return@launch
            mutablePurchaseDetail.value = when (result) {
                is EngineResult.Ok -> {
                    val existing = latest.outcomes.value.orEmpty()
                    val updated = (existing + result.data).distinctBy { it.outcomeId }
                    latest.copy(
                        savingOutcome = false, outcomes = DataState(UiStatus.READY, updated),
                        outcomeNotice = "已追加履约记录", savedOutcome = result.data,
                        outcomeError = null, outcomeErrorCode = null,
                        pendingOutcomeRequestId = null, pendingOutcomeFingerprint = null,
                    )
                }
                is EngineResult.Err -> latest.copy(
                    savingOutcome = false, outcomeError = result.userFacingMessage(),
                    outcomeErrorCode = result.code,
                )
            }
        }
    }

    fun savePreference(sessionId: String, draft: PreferenceDraft) {
        val current = mutablePurchaseDetail.value
        if (current.savingPreference) return
        val fingerprint = listOf(
            sessionId, draft.condition, draft.reminder, draft.scope,
            draft.sourcePurchaseId, draft.sourceOutcomeId, draft.authorized,
        ).joinToString("|")
        val requestId = draft.requestId?.takeIf { it.isNotBlank() }
            ?: if (current.pendingPreferenceFingerprint == fingerprint && current.pendingPreferenceRequestId != null)
                current.pendingPreferenceRequestId else idFactory()
        mutablePurchaseDetail.value = current.copy(
            savingPreference = true, preferenceError = null, preferenceErrorCode = null,
            preferenceNotice = null, savedPreference = null,
            pendingPreferenceRequestId = requestId, pendingPreferenceFingerprint = fingerprint,
        )
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                engine.savePreference(sessionId, draft.copy(requestId = requestId))
            }
            val latest = mutablePurchaseDetail.value
            if (latest.purchaseId.isNotBlank() && latest.purchase.value?.sessionId != sessionId &&
                latest.purchase.value != null
            ) return@launch
            mutablePurchaseDetail.value = when (result) {
                is EngineResult.Ok -> {
                    val updated = (latest.preferences.filterNot { it.preferenceId == result.data.preferenceId } + result.data)
                    latest.copy(
                        savingPreference = false, preferences = updated,
                        preferenceNotice = "已保存为下次提醒", savedPreference = result.data,
                        preferenceError = null, preferenceErrorCode = null,
                        pendingPreferenceRequestId = null, pendingPreferenceFingerprint = null,
                    )
                }
                is EngineResult.Err -> latest.copy(
                    savingPreference = false, preferenceError = result.userFacingMessage(),
                    preferenceErrorCode = result.code,
                )
            }
        }
    }

    fun loadPurchases(sessionId: String? = null) {
        purchasesToken += 1
        val token = purchasesToken
        purchasesJob?.cancel()
        mutablePurchases.value = PurchasesUiState(sessionFilter = sessionId, loading = true)
        purchasesJob = viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { engine.listPurchases(sessionId) }
            if (token != purchasesToken) return@launch
            mutablePurchases.value = when (result) {
                is EngineResult.Ok -> PurchasesUiState(
                    sessionFilter = sessionId, loading = false,
                    purchases = DataState(
                        if (result.data.isEmpty()) UiStatus.EMPTY else UiStatus.READY, result.data,
                    ),
                )
                is EngineResult.Err -> PurchasesUiState(
                    sessionFilter = sessionId, loading = false,
                    purchases = DataState(UiStatus.ERROR, message = result.userFacingMessage()),
                    error = result.userFacingMessage(),
                )
            }
        }
    }

    fun loadGlobalPurchases(force: Boolean = false) {
        if (!force && mutableGlobalPurchases.value.status == UiStatus.READY) return
        globalPurchasesToken += 1
        val token = globalPurchasesToken
        globalPurchasesJob?.cancel()
        globalPurchasesJob = viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { engine.listPurchases(null) }
            if (token != globalPurchasesToken) return@launch
            mutableGlobalPurchases.value = when (result) {
                is EngineResult.Ok -> DataState(UiStatus.READY, result.data)
                is EngineResult.Err -> DataState(UiStatus.ERROR, message = result.userFacingMessage())
            }
        }
    }

    fun loadPreferences() {
        preferencesToken += 1
        val token = preferencesToken
        preferencesJob?.cancel()
        mutablePreferences.value = mutablePreferences.value.copy(loading = true, error = null, notice = null)
        preferencesJob = viewModelScope.launch {
            val prefs = withContext(Dispatchers.IO) { engine.listPreferences(true) }
            val purchases = withContext(Dispatchers.IO) { engine.listPurchases(null) }
            if (token != preferencesToken) return@launch
            mutableGlobalPurchases.value = when (purchases) {
                is EngineResult.Ok -> DataState(UiStatus.READY, purchases.data)
                is EngineResult.Err -> DataState(UiStatus.ERROR, message = purchases.userFacingMessage())
            }
            mutablePreferences.value = when (prefs) {
                is EngineResult.Ok -> PreferencesUiState(
                    loading = false,
                    preferences = DataState(
                        if (prefs.data.isEmpty()) UiStatus.EMPTY else UiStatus.READY, prefs.data,
                    ),
                    purchases = (purchases as? EngineResult.Ok)?.data.orEmpty(),
                )
                is EngineResult.Err -> PreferencesUiState(
                    loading = false,
                    preferences = DataState(UiStatus.ERROR, message = prefs.userFacingMessage()),
                    error = prefs.userFacingMessage(),
                )
            }
        }
    }

    fun revokePreference(preferenceId: String) {
        val current = mutablePreferences.value
        if (current.revokingId != null) return
        mutablePreferences.value = current.copy(revokingId = preferenceId, error = null, notice = null)
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { engine.revokePreference(preferenceId) }
            val latest = mutablePreferences.value
            mutablePreferences.value = when (result) {
                is EngineResult.Ok -> {
                    val updated = latest.preferences.value.orEmpty().map {
                        if (it.preferenceId == preferenceId) result.data else it
                    }
                    latest.copy(
                        revokingId = null,
                        preferences = DataState(
                            if (updated.isEmpty()) UiStatus.EMPTY else UiStatus.READY, updated,
                        ),
                        notice = "已撤销这条提醒；原购买与履约记录保留，下次选档不再出现。",
                        error = null,
                    )
                }
                is EngineResult.Err -> latest.copy(
                    revokingId = null, error = result.userFacingMessage(),
                )
            }
            if (result is EngineResult.Ok) {
                val decision = mutableDecision.value
                if (decision.sessionId.isNotBlank() && !decision.loading) refreshDecision()
                val detail = mutablePurchaseDetail.value
                if (detail.preferences.any { it.preferenceId == preferenceId }) {
                    mutablePurchaseDetail.value = detail.copy(
                        preferences = detail.preferences.map {
                            if (it.preferenceId == preferenceId) result.data else it
                        },
                    )
                }
            }
        }
    }

    fun deletePurchase(purchaseId: String) {
        val detail = mutablePurchaseDetail.value
        val list = mutablePurchases.value
        if (detail.deleting || list.deletingId != null) return
        if (detail.purchaseId == purchaseId) {
            mutablePurchaseDetail.value = detail.copy(deleting = true, deleteError = null)
        }
        mutablePurchases.value = list.copy(deletingId = purchaseId, error = null, notice = null)
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { engine.deletePurchase(purchaseId) }
            when (result) {
                is EngineResult.Ok -> {
                    val latestList = mutablePurchases.value
                    val remaining = latestList.purchases.value.orEmpty().filterNot { it.purchaseId == purchaseId }
                    mutablePurchases.value = latestList.copy(
                        deletingId = null,
                        purchases = DataState(
                            if (remaining.isEmpty()) UiStatus.EMPTY else UiStatus.READY, remaining,
                        ),
                        notice = "订单、履约事件与派生偏好已删除；关联原会话未删除。",
                        error = null,
                    )
                    val latestDetail = mutablePurchaseDetail.value
                    if (latestDetail.purchaseId == purchaseId) {
                        mutablePurchaseDetail.value = latestDetail.copy(
                            deleting = false, deleted = true, deleteError = null,
                        )
                    }
                    val prefs = mutablePreferences.value
                    val kept = prefs.preferences.value.orEmpty().filterNot { it.sourcePurchaseId == purchaseId }
                    mutablePreferences.value = prefs.copy(
                        preferences = DataState(
                            if (kept.isEmpty()) UiStatus.EMPTY else UiStatus.READY, kept,
                        ),
                    )
                }
                is EngineResult.Err -> {
                    val message = result.userFacingMessage()
                    val latestList = mutablePurchases.value
                    mutablePurchases.value = latestList.copy(deletingId = null, error = message)
                    val latestDetail = mutablePurchaseDetail.value
                    if (latestDetail.purchaseId == purchaseId) {
                        mutablePurchaseDetail.value = latestDetail.copy(
                            deleting = false, deleteError = message,
                        )
                    }
                }
            }
        }
    }

    companion object {
        fun factory(engine: EngineApi): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(JourneyViewModel::class.java))
                    return JourneyViewModel(engine) as T
                }
            }
    }
}
