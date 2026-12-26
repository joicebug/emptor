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
import org.junit.Assert.assertFalse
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
        val savedPurchaseDrafts = mutableListOf<PurchaseDraft>()
        val appendedOutcomeRequestIds = mutableListOf<String?>()
        val materialReadSessionIds = mutableListOf<String>()
        var failNextSave = false
        var failNextManualPurchase = false
        val manualPurchaseDrafts = mutableListOf<com.emptor.engine.api.ManualPurchaseDraft>()
        var purchaseDelayMs = 0L
        var failPurchases = false
        var failPreferences = false
        var failGroups = false
        val historyReads = AtomicInteger()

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
        val groups = mutableListOf(
            ProductGroup("g_0001", "周末写作基础班", 1, 0),
            ProductGroup("g_0002", "周末写作进阶班", 1, 0),
        )
        val purchases = mutableListOf<Purchase>()
        val manualPurchases = mutableListOf<Purchase>()
        val outcomes = mutableListOf<OutcomeEvent>()
        val preferences = mutableListOf<Preference>()
        var intent: Intent? = null

        override fun createSession(title: String) = EngineResult.Ok("ses_new")
        override fun setScreenRead(sessionId: String, enabled: Boolean) = EngineResult.Ok(Unit)
        override fun getMaterials(sessionId: String): EngineResult<List<MaterialInfo>> {
            materialReadSessionIds += sessionId
            if (sessionId.isBlank()) return EngineResult.Err("E_SESSION_MISSING", "会话不存在")
            return EngineResult.Ok(emptyList())
        }
        override fun listSessions(): EngineResult<List<SessionInfo>> =
            EngineResult.Ok(listOf(SessionInfo(SES, "网课补基础", 0L, null)))
        override fun getAnalysisStatus(sessionId: String) =
            EngineResult.Err("E_NOT_CONNECTED", "")
        override fun listGroups(sessionId: String): EngineResult<List<ProductGroup>> =
            if (failGroups) EngineResult.Err("E_NOT_CONNECTED", "商品组读取失败")
            else EngineResult.Ok(groups.toList())
        var summaryFails = false
        override fun getSessionSummary(sessionId: String) =
            if (summaryFails) EngineResult.Err("E_NOT_CONNECTED", "读取失败")
            else EngineResult.Ok(com.emptor.engine.api.SessionSummary(
                sessionId, com.emptor.engine.api.SummaryState.EMPTY, 0, false, emptyList(),
                intent?.takeIf { it.sessionId == sessionId },
            ))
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
            val reminders = preferences.filter {
                intent?.usePersonalHistory != false && it.active && it.authorized &&
                    (it.scope == "ANY" || it.scope == selected.deliveryKind)
            }.map { DecisionItem(it.preferenceId, "PREFERENCE", 2, it.condition, it.reminder, preferenceId = it.preferenceId) }
            val comparison = purchaseId?.let { id ->
                when (val cmp = comparePaid(sessionId, selected.offerId, selected.version, id)) {
                    is EngineResult.Ok -> cmp.data
                    is EngineResult.Err -> null
                }
            }
            return EngineResult.Ok(
                Decision(
                    sessionId = sessionId, offerId = selected.offerId, offerVersion = selected.version,
                    groupKey = selected.groupKey, intent = intent, items = items + reminders,
                    hasMore = false, comparison = comparison,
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
            savedPurchaseDrafts += draft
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
                sourceOrderNo = draft.sourceOrderNo,
                evidence = draft.evidence,
                note = draft.note,
                purchasedAt = 1_797_919_500_000,
            )
            purchases += purchase
            return EngineResult.Ok(purchase)
        }

        override fun listPurchases(sessionId: String?): EngineResult<List<Purchase>> {
            historyReads.incrementAndGet()
            if (failPurchases) return EngineResult.Err("E_NOT_CONNECTED", "读取失败")
            return EngineResult.Ok(purchases.filter { sessionId == null || it.sessionId == sessionId })
        }

        override fun getPurchase(purchaseId: String): EngineResult<Purchase> =
            (purchases + manualPurchases).firstOrNull { it.purchaseId == purchaseId }
                ?.let { EngineResult.Ok(it) }
                ?: EngineResult.Err("E_NOT_FOUND", "")

        override fun appendOutcome(purchaseId: String, draft: OutcomeDraft): EngineResult<OutcomeEvent> {
            if (purchases.none { it.purchaseId == purchaseId }) {
                return EngineResult.Err("E_NOT_FOUND", "")
            }
            appendedOutcomeRequestIds += draft.requestId
            draft.requestId?.let { rid -> outcomes.firstOrNull { it.requestId == rid } }?.let {
                return EngineResult.Ok(it)
            }
            val event = OutcomeEvent(
                outcomeId = "oc_${outcomes.size + 1}", purchaseId = purchaseId,
                requestId = draft.requestId, commitment = draft.commitment,
                actualResult = draft.actualResult, status = draft.status,
                occurredAt = 1_797_919_600_000, provenance = draft.provenance,
                refundMinor = draft.refundMinor, refundSettled = draft.refundSettled,
                correctsOutcomeId = draft.correctsOutcomeId, evidence = draft.evidence,
                note = draft.note,
            )
            outcomes += event
            return EngineResult.Ok(event)
        }

        override fun recordManualPurchase(
            draft: com.emptor.engine.api.ManualPurchaseDraft,
        ): EngineResult<Purchase> {
            manualPurchaseDrafts += draft
            if (failNextManualPurchase) {
                failNextManualPurchase = false
                return EngineResult.Err("E_NOT_CONNECTED", "网络中断")
            }
            manualPurchases.firstOrNull { it.requestId == draft.requestId }?.let { return EngineResult.Ok(it) }
            val purchase = Purchase(
                purchaseId = "pu_manual_${manualPurchases.size + 1}",
                sessionId = "", requestId = draft.requestId,
                offerSnapshot = Offer(
                    offerId = "", sessionId = "", groupKey = "MANUAL", version = 1,
                    selectedSpec = draft.selectedSpec.ifBlank { draft.title },
                    deliveryKind = draft.deliveryKind, title = draft.title,
                    merchant = draft.merchant, validity = draft.validity,
                ),
                paidMinor = draft.paidMinor, currency = draft.currency,
                quantityValue = draft.quantityValue, quantityUnit = draft.quantityUnit,
                quantityCount = draft.quantityCount, comparisonKey = draft.comparisonKey,
                feeScope = draft.feeScope, sourceOrderNo = draft.sourceOrderNo, note = draft.note,
                purchasedAt = 1_797_919_800_000,
                manual = true, sourceAvailable = false,
            )
            manualPurchases += purchase
            return EngineResult.Ok(purchase)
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
            if (failPreferences) EngineResult.Err("E_NOT_CONNECTED", "提醒读取失败")
            else EngineResult.Ok(preferences.filter { includeRevoked || it.active })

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

    @Test
    fun intentRestoresWithoutOffersAndFailureDoesNotReusePreviousAuthorization() {
        val vm = model()
        engine.offers.clear()
        engine.saveIntent("a", IntentDraft(budgetMinor = 150000L, usePersonalHistory = false))
        vm.prepareIntent("a")
        awaitUntil { !vm.intentAction.value.loading }
        assertEquals(false, vm.intentAction.value.loadedIntent?.usePersonalHistory)
        assertEquals(150000L, vm.intentAction.value.loadedIntent?.budgetMinor)
        engine.summaryFails = true
        vm.prepareIntent("a", force = true)
        awaitUntil { vm.intentAction.value.readError != null }
        assertNull(vm.intentAction.value.loadedIntent)
        engine.summaryFails = false
        vm.prepareIntent("a")
        vm.prepareIntent("b")
        awaitUntil { !vm.intentAction.value.loading }
        assertEquals("b", vm.intentAction.value.sessionId)
        assertNull(vm.intentAction.value.loadedIntent)
        assertNull(vm.intentAction.value.readError)
    }

    private fun seedPurchase(purchaseId: String = "pu_hist"): Purchase {
        val purchase = Purchase(
            purchaseId = purchaseId,
            sessionId = FakeJourneyEngine.SES,
            requestId = "req_hist",
            offerSnapshot = engine.offers[1],
            paidMinor = 25900,
            currency = "CNY",
            purchasedAt = 1_797_919_550_000,
        )
        engine.purchases += purchase
        return purchase
    }

    private fun seedPreference(
        preferenceId: String,
        purchaseId: String,
        active: Boolean = true,
        reminder: String = "以后先看回放期限",
    ): Preference = Preference(
        preferenceId = preferenceId,
        sessionId = FakeJourneyEngine.SES,
        condition = "回放期限",
        reminder = reminder,
        scope = "COURSE",
        sourcePurchaseId = purchaseId,
        authorized = true,
        active = active,
        createdAt = 1L,
        updatedAt = 1L,
        revokedAt = if (active) null else 2L,
    ).also { engine.preferences += it }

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
    fun decisionWithoutOfferKeepsGroupsForFirstTierEntry() {
        engine.offers.clear()
        val model = model()
        model.loadDecision(FakeJourneyEngine.SES)
        awaitUntil { model.decision.value.offersLoaded }
        val state = model.decision.value
        assertNull(state.selectedOfferId)
        assertNull(state.error)
        assertTrue(state.offers.isEmpty())
        // 首次没有报价时，仍要把商品组留在页面上，用户才有入口去确认第一档。
        assertEquals(listOf("周末写作基础班", "周末写作进阶班"), state.groups.map { it.title })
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
    fun checkoutDoesNotUseOfferSourcesAsPurchaseEvidence() {
        engine.offers[1] = engine.offers[1].copy(
            sources = listOf(Anchor("mt_9002", null, "进阶班 259 元")),
        )
        val model = model()
        model.loadCheckout(FakeJourneyEngine.SES)
        awaitUntil { !model.checkout.value.loading }
        val offer = model.checkout.value.offer!!
        assertTrue(offer.sources.isNotEmpty())
        model.savePurchase(
            FakeJourneyEngine.SES,
            com.emptor.app.ui.journey.PurchaseInput(
                offerId = offer.offerId, offerVersion = offer.version, paidMinor = 19900,
            ),
        )
        awaitUntil { model.checkout.value.saved != null || model.checkout.value.saveError != null }
        val saved = model.checkout.value.saved!!
        assertTrue(engine.savedPurchaseDrafts.single().evidence.isEmpty())
        assertTrue(saved.evidence.isEmpty())
        assertEquals(offer.sources, saved.offerSnapshot.sources)
    }

    @Test
    fun checkoutKeepsSelectedPurchaseEvidenceSeparateFromQuoteSources() {
        val purchase = seedPurchase()
        engine.offers[1] = engine.offers[1].copy(
            sources = listOf(Anchor("mt_9002", null, "进阶班 259 元")),
        )
        val payment = Anchor("mt_9002", null, "支付成功 259 元")
        val model = model()
        model.loadCheckout(FakeJourneyEngine.SES)
        awaitUntil { !model.checkout.value.loading }
        val offer = model.checkout.value.offer!!
        model.savePurchase(
            FakeJourneyEngine.SES,
            com.emptor.app.ui.journey.PurchaseInput(
                offerId = offer.offerId, offerVersion = offer.version, paidMinor = 19900,
                sourceOrderNo = "ORD-9", evidence = listOf(payment),
            ),
        )
        awaitUntil { model.checkout.value.saved != null || model.checkout.value.saveError != null }
        val saved = model.checkout.value.saved!!
        assertEquals(listOf(payment), saved.evidence)
        assertEquals(listOf(payment), engine.savedPurchaseDrafts.single().evidence)
        assertEquals(offer.sources, saved.offerSnapshot.sources)
        assertTrue(saved.sourceOrderNo == "ORD-9")
        assertTrue(purchase.evidence.isEmpty())
    }

    @Test
    fun repeatedOutcomeAfterSuccessReusesRequestIdAndDoesNotDuplicate() {
        val purchase = seedPurchase()
        val model = model()
        model.loadPurchaseDetail(purchase.purchaseId)
        awaitUntil { !model.purchaseDetail.value.loading }
        val input = com.emptor.app.ui.journey.OutcomeInput(
            commitment = "回放 90 天", actualResult = "仅 30 天", status = "DIFFERENT",
        )
        model.appendOutcome(purchase.purchaseId, input)
        awaitUntil { model.purchaseDetail.value.savedOutcome != null || model.purchaseDetail.value.outcomeError != null }
        assertEquals(1, engine.outcomes.size)

        // 成功后原草稿被再次提交：应复用请求号，幂等返回原事件，不新增第二条。
        model.appendOutcome(purchase.purchaseId, input)
        awaitUntil { model.purchaseDetail.value.savedOutcome != null && !model.purchaseDetail.value.savingOutcome }
        assertEquals(listOf("req_1", "req_1"), engine.appendedOutcomeRequestIds)
        assertEquals(1, engine.outcomes.size)
        assertEquals(1, model.purchaseDetail.value.outcomes.value?.size)
    }

    @Test
    fun explicitAnotherOutcomeGetsNewRequestId() {
        val purchase = seedPurchase()
        val model = model()
        model.loadPurchaseDetail(purchase.purchaseId)
        awaitUntil { !model.purchaseDetail.value.loading }
        val input = com.emptor.app.ui.journey.OutcomeInput(
            commitment = "回放 90 天", actualResult = "仅 30 天", status = "DIFFERENT",
        )
        model.appendOutcome(purchase.purchaseId, input)
        awaitUntil { model.purchaseDetail.value.savedOutcome != null || model.purchaseDetail.value.outcomeError != null }
        model.startAnotherOutcome()
        model.appendOutcome(purchase.purchaseId, input)
        awaitUntil { model.purchaseDetail.value.savedOutcome != null && !model.purchaseDetail.value.savingOutcome }
        assertEquals(listOf("req_1", "req_2"), engine.appendedOutcomeRequestIds)
        assertEquals(2, engine.outcomes.size)
        assertEquals(2, model.purchaseDetail.value.outcomes.value?.size)
    }

    @Test
    fun decisionPlacesUngroupedAfterNamedGroups() {
        engine.groups.clear()
        engine.groups += listOf(
            ProductGroup("UNGROUPED", "未归类", 1, 0),
            ProductGroup("g_0002", "B 组", 1, 0),
            ProductGroup("g_0001", "A 组", 0, 0),
        )
        val model = model()
        model.loadDecision(FakeJourneyEngine.SES)
        awaitUntil { !model.decision.value.loading }
        assertEquals(
            listOf("g_0001", "g_0002", "UNGROUPED"),
            model.decision.value.groups.map { it.groupKey },
        )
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

    @Test
    fun historyOffHidesPurchasesPreferencesAndComparison() {
        engine.intent = Intent(
            sessionId = FakeJourneyEngine.SES, purpose = "只这次", requiredConditions = listOf("回放期限"),
            usePersonalHistory = false,
        )
        val purchase = seedPurchase()
        seedPreference("pf_active", purchase.purchaseId)
        val model = model()
        model.loadDecision(FakeJourneyEngine.SES)
        awaitUntil { model.decision.value.decision != null && !model.decision.value.loading }
        val state = model.decision.value

        assertEquals(0, engine.historyReads.get())
        assertEquals(false, state.decision?.intent?.usePersonalHistory)
        assertTrue(state.purchases.isEmpty())
        assertTrue(state.preferences.isEmpty())
        assertNull(state.selectedPurchaseId)
        assertEquals(UiStatus.EMPTY, state.comparison.status)
        assertNull(state.decision?.comparison)

        // 关闭只影响本次展示与对照，长期偏好本身仍可管理。
        model.loadPreferences()
        awaitUntil { !model.preferences.value.loading }
        assertTrue(model.preferences.value.preferences.value.orEmpty().any { it.preferenceId == "pf_active" })
    }

    @Test
    fun decisionShowsOnlyRemindersMatchedByEngineAfterOfferSwitch() {
        val purchase = seedPurchase()
        val course = seedPreference("course", purchase.purchaseId)
        engine.preferences += course.copy(preferenceId = "all", scope = "ANY")
        engine.offers[0] = engine.offers[0].copy(deliveryKind = "RECHARGE")
        val model = model()
        model.loadDecision(FakeJourneyEngine.SES)
        awaitUntil { !model.decision.value.loading }
        assertEquals(listOf("course", "all"), model.decision.value.preferences.map { it.preferenceId })
        model.selectDecisionOffer(engine.offers[0].offerId)
        awaitUntil { !model.decision.value.loading }
        assertEquals(listOf("all"), model.decision.value.preferences.map { it.preferenceId })
    }

    @Test
    fun decisionAndDetailHideRevokedPreferences() {
        engine.intent = Intent(sessionId = FakeJourneyEngine.SES)
        val purchase = seedPurchase()
        seedPreference("pf_active", purchase.purchaseId, active = true, reminder = "仍生效的提醒")
        seedPreference("pf_revoked", purchase.purchaseId, active = false, reminder = "已撤销的旧提醒")
        val model = model()

        model.loadDecision(FakeJourneyEngine.SES)
        awaitUntil { model.decision.value.decision != null && !model.decision.value.loading }
        assertEquals(listOf("pf_active"), model.decision.value.preferences.map { it.preferenceId })

        model.loadPurchaseDetail(purchase.purchaseId)
        awaitUntil { !model.purchaseDetail.value.loading }
        assertEquals(listOf("pf_active"), model.purchaseDetail.value.preferences.map { it.preferenceId })

        model.loadPreferences()
        awaitUntil { !model.preferences.value.loading }
        assertEquals(
            setOf("pf_active", "pf_revoked"),
            model.preferences.value.preferences.value.orEmpty().map { it.preferenceId }.toSet(),
        )
    }

    @Test
    fun decisionHistoryReadErrorsBecomeWarningsNotEmpty() {
        engine.intent = Intent(sessionId = FakeJourneyEngine.SES, usePersonalHistory = true)
        seedPurchase()
        engine.failPurchases = true
        engine.failPreferences = true
        val model = model()
        model.loadDecision(FakeJourneyEngine.SES)
        awaitUntil { model.decision.value.decision != null && !model.decision.value.loading }
        val state = model.decision.value

        assertTrue(state.loadWarning?.contains("历史订单读取失败") == true)
        assertTrue(state.loadWarning?.contains("下次提醒读取失败") == true)
        assertTrue(state.purchases.isEmpty())
        assertTrue(state.preferences.isEmpty())
        assertNull(state.error)
    }

    @Test
    fun decisionGroupReadErrorIsSurfaced() {
        engine.failGroups = true
        val model = model()
        model.loadDecision(FakeJourneyEngine.SES)
        awaitUntil { model.decision.value.decision != null && !model.decision.value.loading }
        val state = model.decision.value
        assertTrue(state.loadWarning?.contains("商品组读取失败") == true)
        assertTrue(state.groups.isEmpty())
    }

    @Test
    fun purchaseDetailPreferencesReadErrorIsSurfaced() {
        val purchase = seedPurchase()
        engine.failPreferences = true
        val model = model()
        model.loadPurchaseDetail(purchase.purchaseId)
        awaitUntil { !model.purchaseDetail.value.loading }
        val state = model.purchaseDetail.value
        assertEquals(purchase.purchaseId, state.purchase.value?.purchaseId)
        assertTrue(state.preferencesLoadError?.contains("提醒读取失败") == true)
        assertTrue(state.preferences.isEmpty())
    }

    @Test
    fun detailSavePreferenceAddsActivePreferenceAndNotice() {
        val purchase = seedPurchase()
        val model = model()
        model.loadPurchaseDetail(purchase.purchaseId)
        awaitUntil { !model.purchaseDetail.value.loading }
        model.savePreference(
            FakeJourneyEngine.SES,
            PreferenceDraft(
                condition = "回放期限", reminder = "以后买网课先看回放期限", scope = "COURSE",
                sourcePurchaseId = purchase.purchaseId, authorized = true,
            ),
        )
        awaitUntil {
            model.purchaseDetail.value.savedPreference != null ||
                model.purchaseDetail.value.preferenceError != null
        }
        val state = model.purchaseDetail.value
        assertNull(state.preferenceError)
        assertTrue(state.preferences.any {
            it.reminder == "以后买网课先看回放期限" && it.active && it.authorized
        })
        assertTrue(state.preferenceNotice != null)
        assertEquals(1, engine.preferences.size)
    }

    @Test
    fun preferencesSourceErrorIsSurfacedWhilePreferencesStillLoad() {
        seedPreference("pf_active", "pu_missing")
        engine.failPurchases = true
        val model = model()
        model.loadPreferences()
        awaitUntil { !model.preferences.value.loading }
        val state = model.preferences.value
        assertTrue(state.purchasesError != null)
        assertEquals("pf_active", state.preferences.value?.single()?.preferenceId)
    }

    /** A1：「仅本次忽略」只进当前会话视图，引擎存储与提醒列表不变。 */
    @Test
    fun ignorePreferenceIsViewOnlyAndDoesNotTouchEngine() {
        val purchase = seedPurchase()
        val pref = seedPreference("pf_view", purchase.purchaseId)
        val model = model()
        model.loadDecision(FakeJourneyEngine.SES)
        awaitUntil { model.decision.value.decision != null && !model.decision.value.loading }
        assertTrue(model.decision.value.preferences.any { it.preferenceId == "pf_view" })

        model.ignorePreferenceForSession("pf_view")
        assertTrue("pf_view" in model.decision.value.ignoredPreferenceIds)
        // 引擎侧仍是生效提醒；重新加载后视图层也不持久化忽略。
        assertEquals(1, engine.preferences.count { it.active && it.authorized })
        model.loadDecision(FakeJourneyEngine.SES)
        awaitUntil { model.decision.value.decision != null && !model.decision.value.loading }
        assertTrue(model.decision.value.ignoredPreferenceIds.isEmpty())
        assertTrue(purchase.purchaseId.isNotBlank())
        assertTrue(pref.preferenceId == "pf_view")
    }

    /** A1：展开/收起只是视图开关，不碰引擎。 */
    @Test
    fun decisionExpandedToggleIsViewOnly() {
        val model = model()
        model.loadDecision(FakeJourneyEngine.SES)
        awaitUntil { model.decision.value.decision != null }
        assertFalse(model.decision.value.expanded)
        model.toggleDecisionExpanded()
        assertTrue(model.decision.value.expanded)
        model.toggleDecisionExpanded()
        assertFalse(model.decision.value.expanded)
    }

    /** A2/A4：履约表单的退款、结清、更正与依据都原样交给引擎。 */
    @Test
    fun appendOutcomeForwardsRefundCorrectionAndEvidence() {
        val purchase = seedPurchase()
        val model = model()
        model.loadPurchaseDetail(purchase.purchaseId)
        awaitUntil { !model.purchaseDetail.value.loading }
        engine.outcomes += OutcomeEvent("oc_base", purchase.purchaseId, commitment = "回放 90 天")
        val evidence = listOf(Anchor("mt_9101", null, "退款 30 元已原路退回"))
        model.appendOutcome(
            purchase.purchaseId,
            com.emptor.app.ui.journey.OutcomeInput(
                commitment = "退款进度", actualResult = "已退回 30 元", status = "SUPPLEMENTED",
                refundMinor = 3000, refundSettled = true, evidence = evidence,
                correctsOutcomeId = "oc_base",
            ),
        )
        awaitUntil { model.purchaseDetail.value.savedOutcome != null }
        val saved = model.purchaseDetail.value.savedOutcome!!
        assertEquals(3000L, saved.refundMinor)
        assertTrue(saved.refundSettled)
        assertEquals("oc_base", saved.correctsOutcomeId)
        assertEquals(evidence, saved.evidence)
    }

    /** A4：无会话补录旧单幂等：失败重试复用请求号，成功后只有一笔。 */
    @Test
    fun manualPurchaseReusesRequestIdOnRetryAndSavesOnce() {
        val model = model()
        model.loadPurchases(null)
        awaitUntil { !model.purchases.value.loading }
        val input = com.emptor.app.ui.journey.ManualPurchaseInput(
            title = "旧耳机", merchant = "某店", paidMinor = 19900,
            comparisonKey = "耳机+两年保修", quantityValue = "1", quantityUnit = "副",
        )
        engine.failNextManualPurchase = true
        model.recordManualPurchase(input)
        awaitUntil { model.purchases.value.manualError != null }
        assertEquals(1, engine.manualPurchaseDrafts.size)
        assertTrue(engine.manualPurchases.isEmpty())

        model.recordManualPurchase(input)
        awaitUntil { model.purchases.value.savedManual != null }
        assertEquals(2, engine.manualPurchaseDrafts.size)
        assertEquals(
            engine.manualPurchaseDrafts[0].requestId,
            engine.manualPurchaseDrafts[1].requestId,
        )
        assertEquals(1, engine.manualPurchases.size)
        assertTrue(engine.manualPurchases.single().manual)
        // 同草稿再点：被 saving/幂等拦住，不产生第二笔。
        model.recordManualPurchase(input)
        awaitUntil { !model.purchases.value.savingManual }
        assertEquals(1, engine.manualPurchases.size)
    }

    /** A4/P102：补录旧单（sessionId=""）与原会话已删旧单（sourceAvailable=false）打开详情时不调 getMaterials。 */
    @Test
    fun manualAndDeletedSessionPurchasesSkipGetMaterials() {
        val model = model()
        model.loadPurchases(null)
        awaitUntil { !model.purchases.value.loading }
        model.recordManualPurchase(
            com.emptor.app.ui.journey.ManualPurchaseInput(
                title = "补录旧网课", merchant = "清溪学堂", paidMinor = 19900,
            ),
        )
        awaitUntil { model.purchases.value.savedManual != null }
        val manual = model.purchases.value.savedManual!!
        assertEquals("", manual.sessionId)
        assertFalse(manual.sourceAvailable)

        model.loadPurchaseDetail(manual.purchaseId)
        awaitUntil { !model.purchaseDetail.value.loading }
        val manualState = model.purchaseDetail.value
        assertEquals(UiStatus.READY, manualState.purchase.status)
        assertEquals(UiStatus.EMPTY, manualState.materials.status)
        assertTrue("补录旧单不应调用 getMaterials：${engine.materialReadSessionIds}", engine.materialReadSessionIds.isEmpty())

        // 原会话已删旧单（sessionId 非空但 sourceAvailable=false）同样跳过。
        val deletedSessionPurchase = seedPurchase().copy(
            purchaseId = "pu_deleted_src",
            sourceAvailable = false,
        )
        engine.purchases += deletedSessionPurchase
        model.loadPurchaseDetail(deletedSessionPurchase.purchaseId)
        awaitUntil { !model.purchaseDetail.value.loading }
        assertEquals(UiStatus.READY, model.purchaseDetail.value.purchase.status)
        assertEquals(UiStatus.EMPTY, model.purchaseDetail.value.materials.status)
        assertTrue(engine.materialReadSessionIds.isEmpty())
    }

    /** A4：纯结清事件（refundMinor=null, refundSettled=true）完整透传给引擎。 */
    @Test
    fun pureSettlementOutcomeForwardsNullRefundMinorWithSettledTrue() {
        val purchase = seedPurchase()
        val model = model()
        model.loadPurchaseDetail(purchase.purchaseId)
        awaitUntil { !model.purchaseDetail.value.loading }
        model.appendOutcome(
            purchase.purchaseId,
            com.emptor.app.ui.journey.OutcomeInput(
                commitment = "退款已到账", actualResult = "原 5 元退款已结清",
                status = "DIFFERENT", refundMinor = null, refundSettled = true,
            ),
        )
        awaitUntil { model.purchaseDetail.value.savedOutcome != null }
        val saved = model.purchaseDetail.value.savedOutcome!!
        assertNull(saved.refundMinor)
        assertTrue(saved.refundSettled)
    }
}
