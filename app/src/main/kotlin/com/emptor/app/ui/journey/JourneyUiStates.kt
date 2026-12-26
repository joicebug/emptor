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
    val loading: Boolean = false,
    val readError: String? = null,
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
    /**
     * A1「仅本次忽略」：只在当前会话视图内隐藏的已授权偏好 ID。
     * 不写引擎存储，不影响「我的 → 下次提醒」；重新进入对照页后重置。
     */
    val ignoredPreferenceIds: Set<String> = emptySet(),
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
    /** T2 退款结清：勾选后比价按净实付恢复计算；默认未结清拒算。 */
    val refundSettled: Boolean = false,
)

/** M4 无会话补录历史旧单的用户输入（contracts/README §13.1）。 */
internal data class ManualPurchaseInput(
    val title: String,
    val merchant: String? = null,
    val selectedSpec: String = "",
    val deliveryKind: String = "UNKNOWN",
    val paidMinor: Long,
    val currency: String = "CNY",
    val quantityValue: String? = null,
    val quantityUnit: String? = null,
    val quantityCount: Int = 1,
    val comparisonKey: String? = null,
    val feeScope: String? = null,
    val validity: String? = null,
    val sourceOrderNo: String? = null,
    val note: String? = null,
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
    /** A4 无会话补录旧单：保存中与结果提示；requestId 幂等重试复用。 */
    val savingManual: Boolean = false,
    val manualError: String? = null,
    val savedManual: Purchase? = null,
    val pendingManualRequestId: String? = null,
    val pendingManualFingerprint: String? = null,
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
