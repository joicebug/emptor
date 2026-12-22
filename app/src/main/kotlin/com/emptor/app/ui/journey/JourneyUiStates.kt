package com.emptor.app.ui.journey

import com.emptor.app.ui.DataState
import com.emptor.app.ui.UiStatus
import com.emptor.engine.api.Anchor
import com.emptor.engine.api.Decision
import com.emptor.engine.api.Intent
import com.emptor.engine.api.MaterialInfo
import com.emptor.engine.api.Offer
import com.emptor.engine.api.OutcomeEvent
import com.emptor.engine.api.Preference
import com.emptor.engine.api.PriceComparison
import com.emptor.engine.api.Purchase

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
    /** 非阻断读取失败（交易标题、商品组、历史订单、提醒）：有数据仍展示，但不能被当成“没有记录”。 */
    val loadWarning: String? = null,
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
    val preferencesLoadError: String? = null,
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
    val purchasesError: String? = null,
    val notice: String? = null,
)
