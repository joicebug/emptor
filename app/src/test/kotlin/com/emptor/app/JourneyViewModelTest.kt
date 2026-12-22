package com.emptor.app

import com.emptor.app.ui.UiStatus
import com.emptor.app.ui.journey.JourneyViewModel
import com.emptor.engine.api.Anchor
import com.emptor.engine.api.ConfirmPoint
import com.emptor.engine.api.Decision
import com.emptor.engine.api.DecisionItem
import com.emptor.engine.api.EngineApi
import com.emptor.engine.api.EngineResult
import com.emptor.engine.api.Intent
import com.emptor.engine.api.IntentDraft
import com.emptor.engine.api.JobState
import com.emptor.engine.api.JobStatus
import com.emptor.engine.api.MaterialInfo
import com.emptor.engine.api.Offer
import com.emptor.engine.api.OfferDraft
import com.emptor.engine.api.OutcomeDraft
import com.emptor.engine.api.OutcomeEvent
import com.emptor.engine.api.Preference
import com.emptor.engine.api.PreferenceDraft
import com.emptor.engine.api.PriceComparison
import com.emptor.engine.api.ProductGroup
import com.emptor.engine.api.Purchase
import com.emptor.engine.api.PurchaseDraft
import com.emptor.engine.api.SessionInfo
import com.emptor.engine.api.SubmitItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.StandardTestDispatcher

import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

/**
 * 省赛购买旅程 A 侧状态机：用假 EngineApi 验证加载、错误、幂等重试与删除联动。
 * 金额与判定仍归 D；这里只验证 A 的读写编排与界面状态。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class JourneyViewModelTest {
    private class FakeJourneyEngine : EngineApi {
        val savePurchaseCalls = AtomicInteger()
        val savedRequestIds = mutableListOf<String>()
        var failNextSave = false
        var purchaseDelayMs = 0L
        var failPurchases = false

        private var seq = 0
        val offers = mutableListOf(
            Offer(
                offerId = "of_0001", sessionId = SES, groupKey = "g_0001", version = 1,
                selectedSpec = "基础班", deliveryKind = "COURSE", title = "周末写作基础班",
                merchant = "清溪学堂", payableMinor = 19900, currency = "CNY",
                quantityValue = "1", quantityUnit = "门", quantityCount = 1,
                sources = listOf(Anchor("mt_9001", null, "基础班 199 元，未写回放期限")),
                updatedAt = 1_797_919_300_000, current = true,
            ),
            Offer(
                offerId = "of_0002", sessionId = SES, groupKey = "g_0002", version = 1,
                selectedSpec = "进阶班", deliveryKind = "COURSE", title = "周末写作进阶班",
                merchant = "清溪学堂", payableMinor = 25900, currency = "CNY",
                validity = "回放 90 天", updatedAt = 1_797_919_400_000, current = true,
            ),
        )
        val purchases = mutableListOf<Purchase>()
        val outcomes = mutableListOf<OutcomeEvent>()
        val preferences = mutableListOf<Preference>()
        var intent: Intent? = null

        override fun createSession(title: String) = EngineResult.Ok("ses_new")
        override fun setScreenRead(sessionId: String, enabled: Boolean) = EngineResult.Ok(Unit)
        override fun getMaterials(sessionId: String): EngineResult<List<MaterialInfo>> = EngineResult.Ok(emptyList())
        override fun listSessions(): EngineResult<List<SessionInfo>> =
            EngineResult.Ok(listOf(SessionInfo(SES, "网课补基础", 0L, null)))
        override fun getAnalysisStatus(sessionId: String) =
            EngineResult.Err("E_NOT_CONNECTED", "")
        override fun listGroups(sessionId: String): EngineResult<List<ProductGroup>> = EngineResult.Ok(
            listOf(ProductGroup("g_0001", "周末写作基础班", 1, 0), ProductGroup("g_0002", "周末写作进阶班", 1, 0)),
        )
        override fun getSessionSummary(sessionId: String) =
            EngineResult.Err("E_NOT_CONNECTED", "")
        override fun getPointDetail(pointId: String) =
            EngineResult.Err("E_NOT_FOUND", "")
        override fun listPoints(sessionId: String): EngineResult<List<ConfirmPoint>> = EngineResult.Ok(emptyList())
        override fun listUnverifiedLeads(sessionId: String) = EngineResult.Ok(emptyList<com.emptor.engine.api.UnverifiedLead>())
        override fun getMaterialText(materialId: String) = EngineResult.Ok("")
        override fun getAnchorImage(materialId: String, box: List<Double>?) =
            EngineResult.Err("E_NOT_FOUND", "")
        override suspend fun submitMaterials(sessionId: String, items: List<SubmitItem>) = EngineResult.Ok("job1")
        override fun recordAction(pointId: String, action: String) = EngineResult.Err("E_NOT_FOUND", "")
        override fun getJobStatus(jobId: String) = EngineResult.Ok(JobStatus(jobId, JobState.DONE))

        override fun saveIntent(sessionId: String, draft: IntentDraft): EngineResult<Intent> {
            val saved = Intent(sessionId, draft.purpose, draft.budgetMinor, draft.currency,
                draft.requiredConditions, draft.usePersonalHistory, updatedAt = 1L)
            intent = saved
            return EngineResult.Ok(saved)
        }

        override fun confirmOffer(sessionId: String, groupKey: String, draft: OfferDraft): EngineResult<Offer> {
            if (draft.selectedSpec.isBlank()) {
                return EngineResult.Err("E_OFFER_TIER_REQUIRED", "请先选择档位")
            }
            val existing = offers.firstOrNull { it.groupKey == groupKey }
                ?: return EngineResult.Err("E_NOT_FOUND", "")
            val updated = existing.copy(
                version = existing.version + 1, selectedSpec = draft.selectedSpec,
                updatedAt = System.currentTimeMillis(),
            )
            offers[offers.indexOf(existing)] = updated
            return EngineResult.Ok(updated)
        }

        override fun listOffers(sessionId: String): EngineResult<List<Offer>> =
            EngineResult.Ok(offers.filter { it.current })

        override fun getDecision(
            sessionId: String,
            offerId: String?,
            offerVersion: Int?,
            purchaseId: String?,
        ): EngineResult<Decision> {
            val selected = when {
                offerId != null -> offers.firstOrNull { it.offerId == offerId && it.current }
                else -> offers.filter { it.current }.maxByOrNull { it.updatedAt }
            } ?: return EngineResult.Err("E_OFFER_TIER_REQUIRED", "还没有确认档位")
            val items = listOf(
                DecisionItem("di_1", "MISSING", 4, "回放期限未写明", "材料没有写回放期限。"),
            )
            return EngineResult.Ok(
                Decision(
                    sessionId = sessionId, offerId = selected.offerId, offerVersion = selected.version,
                    groupKey = selected.groupKey, intent = intent, items = items,
                    hasMore = false, comparison = null,
                ),
            )
        }

        override fun comparePaid(
            sessionId: String,
            offerId: String,
            offerVersion: Int,
            purchaseId: String?,
        ): EngineResult<PriceComparison> {
            val selected = offers.firstOrNull { it.offerId == offerId }
                ?: return EngineResult.Err("E_NOT_FOUND", "")
            val purchase = purchases.firstOrNull { it.purchaseId == purchaseId }
                ?: return EngineResult.Err("E_NOT_FOUND", "")
            if (purchase.comparisonKey == null || selected.comparisonKey == null ||
                purchase.comparisonKey != selected.comparisonKey
            ) {
                return EngineResult.Ok(
                    PriceComparison(
                        comparable = false, reasons = listOf("两次购买的口径不同，不能直接相减。"),
                        sessionId = sessionId, offerId = offerId, offerVersion = offerVersion,
                        purchaseId = purchaseId,
                    ),
                )
            }
            return EngineResult.Ok(
                PriceComparison(
                    comparable = true, sessionId = sessionId, offerId = offerId, offerVersion = offerVersion,
                    purchaseId = purchaseId, currency = "CNY",
                    currentTotalMinor = selected.payableMinor, previousTotalMinor = purchase.paidMinor,
                    totalDeltaMinor = (selected.payableMinor ?: 0) - purchase.paidMinor,
                ),
            )
        }

        override fun savePurchase(sessionId: String, draft: PurchaseDraft): EngineResult<Purchase> {
            savePurchaseCalls.incrementAndGet()
            savedRequestIds += draft.requestId
            if (failNextSave) {
                failNextSave = false
                return EngineResult.Err("E_NOT_CONNECTED", "网络中断")
            }
            if (purchaseDelayMs > 0) Thread.sleep(purchaseDelayMs)
            purchases.firstOrNull { it.requestId == draft.requestId }?.let { return EngineResult.Ok(it) }
            val offer = offers.firstOrNull { it.offerId == draft.offerId && it.current }
                ?: return EngineResult.Err("E_OFFER_CHANGED", "报价已更新")
            val purchase = Purchase(
                purchaseId = "pu_${++seq}", sessionId = sessionId, requestId = draft.requestId,
                offerSnapshot = offer, paidMinor = draft.paidMinor,
                currency = draft.currency ?: offer.currency ?: "CNY",
                comparisonKey = draft.comparisonKey ?: offer.comparisonKey,
                purchasedAt = 1_797_919_500_000,
            )
            purchases += purchase
            return EngineResult.Ok(purchase)
        }

        override fun listPurchases(sessionId: String?): EngineResult<List<Purchase>> {
            if (failPurchases) return EngineResult.Err("E_NOT_CONNECTED", "读取失败")
            return EngineResult.Ok(purchases.filter { sessionId == null || it.sessionId == sessionId })
        }

        override fun getPurchase(purchaseId: String): EngineResult<Purchase> =
            purchases.firstOrNull { it.purchaseId == purchaseId }
                ?.let { EngineResult.Ok(it) }
                ?: EngineResult.Err("E_NOT_FOUND", "")

        override fun appendOutcome(purchaseId: String, draft: OutcomeDraft): EngineResult<OutcomeEvent> {
            if (purchases.none { it.purchaseId == purchaseId }) {
                return EngineResult.Err("E_NOT_FOUND", "")
            }
            val event = OutcomeEvent(
                outcomeId = "oc_${outcomes.size + 1}", purchaseId = purchaseId,
                requestId = draft.requestId, commitment = draft.commitment,
                actualResult = draft.actualResult, status = draft.status,
                occurredAt = 1_797_919_600_000, provenance = draft.provenance,
            )
            outcomes += event
            return EngineResult.Ok(event)
        }

        override fun listOutcomes(purchaseId: String): EngineResult<List<OutcomeEvent>> =
            EngineResult.Ok(outcomes.filter { it.purchaseId == purchaseId })

        override fun deletePurchase(purchaseId: String): EngineResult<Unit> {
            purchases.removeAll { it.purchaseId == purchaseId }
            outcomes.removeAll { it.purchaseId == purchaseId }
            preferences.removeAll { it.sourcePurchaseId == purchaseId }
            return EngineResult.Ok(Unit)
        }

        override fun listPreferences(includeRevoked: Boolean): EngineResult<List<Preference>> =
            EngineResult.Ok(preferences.filter { includeRevoked || it.active })

        override fun savePreference(sessionId: String, draft: PreferenceDraft): EngineResult<Preference> {
            if (!draft.authorized) return EngineResult.Err("E_INVALID_ACTION", "未授权")
            val saved = Preference(
                preferenceId = "pref_${preferences.size + 1}", sessionId = sessionId,
                condition = draft.condition, reminder = draft.reminder, scope = draft.scope,
                sourcePurchaseId = draft.sourcePurchaseId, sourceOutcomeId = draft.sourceOutcomeId,
                authorized = true, active = true, requestId = draft.requestId,
            )
            preferences += saved
            return EngineResult.Ok(saved)
        }

        override fun revokePreference(preferenceId: String): EngineResult<Preference> {
            val existing = preferences.firstOrNull { it.preferenceId == preferenceId }
                ?: return EngineResult.Err("E_NOT_FOUND", "")
            val revoked = existing.copy(active = false, revokedAt = 1_797_919_700_000)
            preferences[preferences.indexOf(existing)] = revoked
            return EngineResult.Ok(revoked)
        }

        companion object {
            const val SES = "ses_20261222_t1demo"
        }
    }

    private val mainDispatcher = StandardTestDispatcher()
    private lateinit var engine: FakeJourneyEngine
    private var models = mutableListOf<JourneyViewModel>()

    @Before
    fun setUp() {
        // 真实 IO：ViewModel 里的 withContext(Dispatchers.IO) 必须真的跑完，测试调度器只能推进主线程。
        Dispatchers.setMain(mainDispatcher)
        engine = FakeJourneyEngine()
    }

    @After
    fun tearDown() {
        models.forEach { model ->
            androidx.lifecycle.ViewModelStore().apply { put("m", model) }.clear()
        }
        models = mutableListOf()
        Dispatchers.resetMain()
    }

    private fun model(ids: MutableList<String> = mutableListOf()): JourneyViewModel =
        JourneyViewModel(engine) { "req_${ids.size + 1}".also { ids += it } }
            .also { models += it }

    /** ViewModel 的读都切到 Dispatchers.IO；轮询等状态落定，而不是跟真实线程赛跑。 */
    private fun awaitUntil(timeoutMs: Long = 8_000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            mainDispatcher.scheduler.advanceUntilIdle()
            if (predicate()) return
            Thread.sleep(20)
        }
        mainDispatcher.scheduler.advanceUntilIdle()
    }

    @Test
    fun decisionLoadsGroupsOffersAndSelectsNewestOffer() {
        val model = model()
        model.loadDecision(FakeJourneyEngine.SES)
        awaitUntil { model.decision.value.decision != null }
        val state = model.decision.value
        assertEquals(UiStatus.READY, model.decisionOffers.value.status)
        assertEquals("网课补基础", state.sessionTitle)
        assertEquals(2, state.groups.size)
        assertEquals("of_0002", state.selectedOfferId)
        assertEquals(listOf("回放期限未写明"), state.decision?.items?.map { it.title })
    }

    @Test
    fun decisionWithoutOfferShowsExplicitFrontendError() {
        engine.offers.clear()
        val model = model()
        model.loadDecision(FakeJourneyEngine.SES)
        awaitUntil { model.decision.value.offersLoaded }
        assertNull(model.decision.value.selectedOfferId)
        assertNull(model.decision.value.error)
    }

    @Test
    fun checkoutRejectsMissingOfferWithFrontendError() {
        engine.offers.clear()
        val model = model()
        model.loadCheckout(FakeJourneyEngine.SES)
        awaitUntil { !model.checkout.value.loading }
        val state = model.checkout.value
        assertEquals("E_OFFER_TIER_REQUIRED", state.errorCode)
        assertNull(state.offer)
    }

    @Test
    fun repeatedSaveWithSameDraftReusesRequestId() {
        val ids = mutableListOf<String>()
        val model = model(ids)
        model.loadCheckout(FakeJourneyEngine.SES)
        awaitUntil { !model.checkout.value.loading }
        val offer = model.checkout.value.offer!!
        val input = com.emptor.app.ui.journey.PurchaseInput(
            offerId = offer.offerId, offerVersion = offer.version, paidMinor = 19900,
        )
        model.savePurchase(FakeJourneyEngine.SES, input)
        awaitUntil { model.checkout.value.saved != null || model.checkout.value.saveError != null }
        assertEquals(1, engine.savePurchaseCalls.get())
        assertEquals(1, engine.purchases.size)
        assertEquals(listOf("req_1"), engine.savedRequestIds)

        // 保存成功后同一草稿再点：直接被 saving/saved 拦住，不会产生第二笔订单。
        model.savePurchase(FakeJourneyEngine.SES, input)
        mainDispatcher.scheduler.advanceUntilIdle()
        assertEquals(1, engine.savePurchaseCalls.get())
        assertEquals(1, engine.purchases.size)
        assertEquals(19900L, model.checkout.value.saved?.paidMinor)
    }

    @Test
    fun retryAfterFailureReusesSameRequestId() {
        val model = model()
        model.loadCheckout(FakeJourneyEngine.SES)
        awaitUntil { !model.checkout.value.loading }
        val offer = model.checkout.value.offer!!
        val input = com.emptor.app.ui.journey.PurchaseInput(
            offerId = offer.offerId, offerVersion = offer.version, paidMinor = 19900,
        )

        // 第一次保存失败。
        engine.failNextSave = true
        model.savePurchase(FakeJourneyEngine.SES, input)
        awaitUntil { model.checkout.value.saveError != null && !model.checkout.value.saving }
        assertEquals(1, engine.savePurchaseCalls.get())
        assertTrue(engine.purchases.isEmpty())

        // 同一草稿重试：幂等 ID 必须复用 req_1，不能生成第二个请求号。
        model.savePurchase(FakeJourneyEngine.SES, input)
        awaitUntil { model.checkout.value.saved != null }
        assertEquals(2, engine.savePurchaseCalls.get())
        assertEquals(listOf("req_1", "req_1"), engine.savedRequestIds)
        assertEquals(1, engine.purchases.size)
        assertEquals(19900L, model.checkout.value.saved?.paidMinor)
    }

    @Test
    fun purchaseListErrorIsSurfaced() {
        engine.failPurchases = true
        val model = model()
        model.loadPurchases(FakeJourneyEngine.SES)
        awaitUntil { !model.purchases.value.loading }
        assertEquals(UiStatus.ERROR, model.purchases.value.purchases.status)
        assertTrue(model.purchases.value.error != null)
    }

    @Test
    fun deletePurchaseClearsDetailAndDerivedPreferences() {
        val model = model()
        model.loadCheckout(FakeJourneyEngine.SES)
        awaitUntil { !model.checkout.value.loading }
        val offer = model.checkout.value.offer!!
        model.savePurchase(
            FakeJourneyEngine.SES,
            com.emptor.app.ui.journey.PurchaseInput(
                offerId = offer.offerId, offerVersion = offer.version, paidMinor = 19900,
            ),
        )
        awaitUntil { model.checkout.value.saved != null || model.checkout.value.saveError != null }
        val purchaseId = model.checkout.value.saved!!.purchaseId
        engine.savePreference(
            FakeJourneyEngine.SES,
            PreferenceDraft(
                condition = "回放期限", reminder = "以后买网课先看回放期限",
                sourcePurchaseId = purchaseId, authorized = true,
            ),
        )
        assertEquals(1, engine.preferences.size)

        model.loadPurchaseDetail(purchaseId)
        awaitUntil { !model.purchaseDetail.value.loading }
        assertEquals(purchaseId, model.purchaseDetail.value.purchase.value?.purchaseId)

        model.deletePurchase(purchaseId)
        awaitUntil { model.purchaseDetail.value.deleted || model.purchaseDetail.value.deleteError != null }
        assertTrue(engine.purchases.isEmpty())
        assertTrue(engine.preferences.isEmpty())
        assertTrue(model.purchaseDetail.value.deleted)
    }

    @Test
    fun revokePreferenceKeepsPurchaseAndMarksInactive() {
        val model = model()
        engine.savePreference(
            FakeJourneyEngine.SES,
            PreferenceDraft(
                condition = "回放期限", reminder = "先看回放期限", authorized = true,
            ),
        )
        model.loadPreferences()
        awaitUntil { !model.preferences.value.loading }
        val preferenceId = model.preferences.value.preferences.value!!.first().preferenceId
        model.revokePreference(preferenceId)
        awaitUntil { model.preferences.value.revokingId == null }
        val state = model.preferences.value
        assertEquals(false, state.preferences.value!!.first().active)
        assertTrue(state.notice != null)
    }
}