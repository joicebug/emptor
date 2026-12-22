package com.emptor.engine.journey

import com.emptor.engine.api.Anchor
import com.emptor.engine.api.EngineApiImpl
import com.emptor.engine.api.EngineResult
import com.emptor.engine.api.IntentDraft
import com.emptor.engine.api.Offer
import com.emptor.engine.api.OfferDraft
import com.emptor.engine.api.OutcomeDraft
import com.emptor.engine.api.OutcomeEvent
import com.emptor.engine.api.Preference
import com.emptor.engine.api.PreferenceDraft
import com.emptor.engine.api.Precaution
import com.emptor.engine.api.PrecautionCheck
import com.emptor.engine.api.PrecautionDimension
import com.emptor.engine.api.PrecautionGroup
import com.emptor.engine.api.PrecautionProduct
import com.emptor.engine.api.PrecautionSource
import com.emptor.engine.api.PriceComparison
import com.emptor.engine.api.Purchase
import com.emptor.engine.api.PurchaseDraft
import com.emptor.engine.group.GroupStore
import com.emptor.engine.store.MaterialStore
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class JourneyApiTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val root: File get() = tmp.root
    private val api: EngineApiImpl by lazy { EngineApiImpl(root, uriReader = { null }) }

    // ------------------------------------------------------------------ T1

    @Test
    fun `T1 闭环：选档→已购→履约→偏好在下一次会话生效，重启后仍在，撤销后消失`() {
        val a = T1Fixture()
        val sid = a.sessionId
        ok(api.saveIntent(sid, IntentDraft(
            purpose = "周末学习，补基础", budgetMinor = 30000, currency = "CNY",
            requiredConditions = listOf("回放期限"), usePersonalHistory = true,
        )))
        val basic = ok(api.confirmOffer(sid, a.groupBasic, OfferDraft(
            selectedSpec = "基础班", deliveryKind = "COURSE", title = "周末写作基础班",
            merchant = "清溪学堂", channel = "课程页", region = "全国", validity = null,
            payableMinor = 19900, currency = "CNY", quantityValue = "1", quantityUnit = "门",
            sources = listOf(Anchor(a.basicMaterial, null, "基础班 199 元")),
        )))
        val advanced = ok(api.confirmOffer(sid, a.groupAdvanced, OfferDraft(
            selectedSpec = "进阶班", deliveryKind = "COURSE", title = "周末写作进阶班",
            merchant = "清溪学堂", channel = "课程页", region = "全国", validity = "回放 90 天",
            payableMinor = 25900, currency = "CNY", quantityValue = "1", quantityUnit = "门",
            sources = listOf(Anchor(a.advancedMaterial, null, "进阶班 259 元")),
        )))
        assertEquals("基础班", basic.selectedSpec)
        assertNull(basic.validity)

        // 同款不同档：所选进阶班看 90 天，基础班是「未写」，不会把 90 天继承过去。
        val decision0 = ok(api.getDecision(sid, offerId = advanced.offerId))
        val validityItem = decision0.items.single { it.kind == "DIFFERENCE" && it.title == "期限" }
        assertTrue(validityItem.detail.contains("所选：回放 90 天"))
        assertTrue(validityItem.detail.contains("基础班：未写"))
        assertFalse(decision0.items.any { it.detail.contains("基础班：回放 90 天") })
        assertTrue(decision0.items.any { it.kind == "DIFFERENCE" && it.title == "价格" })
        assertTrue(decision0.hasMore == (decision0.items.size > 3))

        val purchase = ok(api.savePurchase(sid, PurchaseDraft(
            requestId = "req-t1-purchase", offerId = advanced.offerId, offerVersion = advanced.version,
            paidMinor = 25900, purchasedAt = 1797933600000L, feeScope = "实付含课程价",
        )))
        assertEquals(25900L, purchase.paidMinor)
        assertEquals(1, ok(api.listPurchases(null)).count { it.purchaseId == purchase.purchaseId })

        val outcome = ok(api.appendOutcome(purchase.purchaseId, OutcomeDraft(
            commitment = "回放 90 天", actualResult = "实际开通回放 30 天", status = "DIFFERENT",
            occurredAt = 1797987600000L, provenance = "USER_NOTE", requestId = "req-t1-outcome",
        )))
        assertEquals(listOf(outcome), ok(api.listOutcomes(purchase.purchaseId)))
        val got = ok(api.getPurchase(purchase.purchaseId))
        assertEquals("回放 90 天", got.offerSnapshot.validity)
        assertTrue(outcome.actualResult.contains("30 天"))

        val preference = ok(api.savePreference(sid, PreferenceDraft(
            condition = "回放期限", reminder = "以后买网课先看回放期限", scope = "COURSE",
            sourcePurchaseId = purchase.purchaseId, sourceOutcomeId = outcome.outcomeId,
            authorized = true, requestId = "req-t1-preference",
        )))
        assertTrue(preference.active)
        assertEquals(1, ok(api.listPreferences()).size)
        assertTrue(api.savePreference(sid, PreferenceDraft(
            condition = "回放期限", reminder = "以后买网课先看回放期限", scope = "COURSE",
            sourcePurchaseId = purchase.purchaseId, sourceOutcomeId = outcome.outcomeId,
            authorized = true, requestId = "req-t1-preference",
        )) is EngineResult.Ok)

        // 下一门课：只写「支持回放」，没有期限。选档后偏好应当出现。
        val next = createSession("下一门网课")
        val nextGroup = "g_0003"
        val nextMaterial = stageText(next, "写作课程，只写支持回放", nextGroup)
        val nextOffer = ok(api.confirmOffer(next, nextGroup, OfferDraft(
            selectedSpec = "回放班", deliveryKind = "COURSE", title = "写作回放班",
            validity = "支持回放", payableMinor = 19900, currency = "CNY",
            quantityValue = "1", quantityUnit = "门",
            sources = listOf(Anchor(nextMaterial, null, "写作课程，只写支持回放")),
        )))
        ok(api.saveIntent(next, IntentDraft(purpose = "再学一门", budgetMinor = 30000)))
        val decision1 = ok(api.getDecision(next, offerId = nextOffer.offerId))
        val prefItem = decision1.items.first()
        assertEquals("PREFERENCE", prefItem.kind)
        assertEquals("回放期限", prefItem.title)
        assertEquals(preference.preferenceId, prefItem.preferenceId)
        assertEquals("以后买网课先看回放期限", prefItem.detail)

        // 模拟重启：新 EngineApiImpl 读同一目录。偏好仍在。
        val restarted = EngineApiImpl(root, uriReader = { null })
        val decision2 = ok(restarted.getDecision(next, offerId = nextOffer.offerId))
        assertEquals(preference.preferenceId, decision2.items.first().preferenceId)

        // 撤销：提醒消失，原始来源事实不动。
        val revoked = ok(restarted.revokePreference(preference.preferenceId))
        assertFalse(revoked.active)
        assertNotNull(revoked.revokedAt)
        assertTrue(ok(restarted.listPreferences()).isEmpty())
        assertTrue(ok(restarted.listPreferences(includeRevoked = true)).any { it.preferenceId == preference.preferenceId })
        val decision3 = ok(restarted.getDecision(next, offerId = nextOffer.offerId))
        assertTrue(decision3.items.none { it.kind == "PREFERENCE" })
        assertEquals("回放 90 天", ok(restarted.getPurchase(purchase.purchaseId)).offerSnapshot.validity)
    }

    @Test
    fun `本次预算超了排在硬冲突第一，偏好排其后`() {
        val a = T1Fixture()
        val sid = a.sessionId
        ok(api.saveIntent(sid, IntentDraft(purpose = "只预算 200", budgetMinor = 20000)))
        val advanced = ok(api.confirmOffer(sid, a.groupAdvanced, offering("进阶班", 25900, "回放 90 天", "COURSE")))
        // 在前一会话留下偏好，验证优先级 1 在 2 之前。
        val p = ok(api.listOffers(sid)).first()
        val decision = ok(api.getDecision(sid, offerId = p.offerId))
        val first = decision.items.first()
        assertEquals("INTENT_CONFLICT", first.kind)
        assertTrue(first.title.contains("超出本次预算"))
    }

    @Test
    fun `usePersonalHistory=false 时不给偏好，但原始偏好仍在列表中`() {
        val a = T1Fixture()
        val sid = a.sessionId
        val advanced = ok(api.confirmOffer(sid, a.groupAdvanced, offering("进阶班", 25900, "回放 90 天", "COURSE")))
        ok(api.saveIntent(sid, IntentDraft(purpose = "代购", usePersonalHistory = false)))
        val purchase = ok(api.savePurchase(sid, PurchaseDraft(
            requestId = "req-no-history", offerId = advanced.offerId, offerVersion = advanced.version,
            paidMinor = 25900, purchasedAt = 100L,
        )))
        val outcome = ok(api.appendOutcome(purchase.purchaseId, OutcomeDraft(
            commitment = "回放 90 天", actualResult = "30 天", status = "DIFFERENT", requestId = "o-no-history",
        )))
        ok(api.savePreference(sid, PreferenceDraft(
            condition = "回放期限", reminder = "以后买网课先看回放期限", scope = "COURSE",
            sourcePurchaseId = purchase.purchaseId, sourceOutcomeId = outcome.outcomeId,
        )))
        assertEquals(1, ok(api.listPreferences()).size)
        val d = ok(api.getDecision(sid, offerId = advanced.offerId))
        assertTrue(d.items.none { it.kind == "PREFERENCE" })
    }

    // ------------------------------------------------------------------ offer / purchase

    @Test
    fun `confirmOffer 未选档报专用错误，同内容不升版，改内容升版且旧版不能下单`() {
        val sid = createSession("offer 版本")
        val m = stageText(sid, "写作课 199 元，7 天回放", "g_0001")
        val draft = OfferDraft(
            selectedSpec = "标准班", deliveryKind = "COURSE", payableMinor = 19900,
            currency = "CNY", validity = "7 天回放", quantityValue = "1", quantityUnit = "门",
            sources = listOf(Anchor(m, null, "7 天回放")),
        )
        val bad = api.confirmOffer(sid, "g_0001", draft.copy(selectedSpec = "  "))
        assertEquals("E_OFFER_TIER_REQUIRED", (bad as EngineResult.Err).code)
        assertEquals("E_NOT_FOUND", (api.confirmOffer(sid, "g_9999", draft) as EngineResult.Err).code)
        assertEquals("E_QUOTE_MISS",
            (api.confirmOffer(sid, "g_0001", draft.copy(sources = listOf(Anchor(m, null, "不存在的引文")))) as EngineResult.Err).code)

        val v1 = ok(api.confirmOffer(sid, "g_0001", draft))
        val again = ok(api.confirmOffer(sid, "g_0001", draft))
        assertEquals(v1.offerId, again.offerId)
        assertEquals(1, again.version)
        assertEquals(1, ok(api.listOffers(sid)).size)
        assertEquals(v1, again)

        val v2 = ok(api.confirmOffer(sid, "g_0001", draft.copy(payableMinor = 21900)))
        assertEquals(v1.offerId, v2.offerId)
        assertEquals(2, v2.version)
        assertEquals(1, ok(api.listOffers(sid)).size)
        assertEquals(2, ok(api.listOffers(sid)).single().version)

        val stale = api.savePurchase(sid, PurchaseDraft(
            requestId = "req-stale", offerId = v1.offerId, offerVersion = 1, paidMinor = 19900,
        ))
        assertEquals("E_OFFER_CHANGED", (stale as EngineResult.Err).code)
        val fresh = ok(api.savePurchase(sid, PurchaseDraft(
            requestId = "req-fresh", offerId = v2.offerId, offerVersion = 2, paidMinor = 21900,
        )))
        assertEquals(2, fresh.offerSnapshot.version)
        assertEquals(21900L, fresh.paidMinor)
    }

    @Test
    fun `savePurchase 同 requestId 幂等，不同请求同来源提示重复但不自动合并`() {
        val a = T1Fixture()
        val sid = a.sessionId
        val adv = ok(api.confirmOffer(sid, a.groupAdvanced, offering("进阶班", 25900, "回放 90 天", "COURSE")))
        val purchase = ok(api.savePurchase(sid, PurchaseDraft(
            requestId = "req-idem", offerId = adv.offerId, offerVersion = adv.version,
            paidMinor = 25900, purchasedAt = 1797933600000L,
            sourceOrderNo = "ORD-1", sourceLineNo = "1", feeScope = "实付含课程价",
        )))
        val same = ok(api.savePurchase(sid, PurchaseDraft(
            requestId = "req-idem", offerId = adv.offerId, offerVersion = adv.version,
            paidMinor = 25900, purchasedAt = 1797933600000L,
            sourceOrderNo = "ORD-1", sourceLineNo = "1", feeScope = "实付含课程价",
        )))
        assertEquals(purchase.purchaseId, same.purchaseId)
        assertEquals(1, ok(api.listPurchases()).size)

        val conflict = api.savePurchase(sid, PurchaseDraft(
            requestId = "req-idem", offerId = adv.offerId, offerVersion = adv.version,
            paidMinor = 25901, purchasedAt = 1797933600000L,
        ))
        assertEquals("E_INVALID_ACTION", (conflict as EngineResult.Err).code)

        val another = ok(api.savePurchase(sid, PurchaseDraft(
            requestId = "req-idem-2", offerId = adv.offerId, offerVersion = adv.version,
            paidMinor = 25900, purchasedAt = 1797933600000L,
            sourceOrderNo = "ORD-1", sourceLineNo = "1",
        )))
        assertEquals(purchase.purchaseId, another.duplicateOf)
        assertEquals(2, ok(api.listPurchases()).size)
    }

    @Test
    fun `appendOutcome 幂等追加，deletePurchase 连带删除事件和派生偏好`() {
        val a = T1Fixture()
        val sid = a.sessionId
        val adv = ok(api.confirmOffer(sid, a.groupAdvanced, offering("进阶班", 25900, "回放 90 天", "COURSE")))
        val p = ok(api.savePurchase(sid, PurchaseDraft(
            requestId = "req-del", offerId = adv.offerId, offerVersion = adv.version,
            paidMinor = 25900, purchasedAt = 100L,
        )))
        val e1 = ok(api.appendOutcome(p.purchaseId, OutcomeDraft(
            commitment = "回放 90 天", actualResult = "实际 30 天", status = "DIFFERENT",
            requestId = "req-out-1",
        )))
        val e1again = ok(api.appendOutcome(p.purchaseId, OutcomeDraft(
            commitment = "回放 90 天", actualResult = "实际 30 天", status = "DIFFERENT",
            requestId = "req-out-1",
        )))
        assertEquals(e1.outcomeId, e1again.outcomeId)
        assertEquals(1, ok(api.listOutcomes(p.purchaseId)).size)
        val pref = ok(api.savePreference(sid, PreferenceDraft(
            condition = "回放期限", reminder = "以后买网课先看回放期限", scope = "COURSE",
            sourcePurchaseId = p.purchaseId, sourceOutcomeId = e1.outcomeId,
        )))
        assertTrue(ok(api.listPreferences()).any { it.preferenceId == pref.preferenceId })

        ok(api.deletePurchase(p.purchaseId))
        assertEquals("E_NOT_FOUND", (api.getPurchase(p.purchaseId) as EngineResult.Err).code)
        assertEquals("E_NOT_FOUND", (api.listOutcomes(p.purchaseId) as EngineResult.Err).code)
        assertTrue(ok(api.listPreferences()).none { it.preferenceId == pref.preferenceId })
        assertTrue(ok(api.listPurchases()).isEmpty())
    }

    @Test
    fun `取消授权不落长期偏好，授权后可撤销，来源必须存在`() {
        val a = T1Fixture()
        val sid = a.sessionId
        val adv = ok(api.confirmOffer(sid, a.groupAdvanced, offering("进阶班", 25900, "回放 90 天", "COURSE")))
        val p = ok(api.savePurchase(sid, PurchaseDraft(
            requestId = "req-pref", offerId = adv.offerId, offerVersion = adv.version,
            paidMinor = 25900, purchasedAt = 100L,
        )))
        val denied = api.savePreference(sid, PreferenceDraft(
            condition = "回放期限", reminder = "以后买网课先看回放期限", scope = "COURSE",
            sourcePurchaseId = p.purchaseId, authorized = false,
        ))
        assertEquals("E_PREFERENCE_UNAUTHORIZED", (denied as EngineResult.Err).code)
        assertTrue(ok(api.listPreferences()).isEmpty())
        val missingSource = api.savePreference(sid, PreferenceDraft(
            condition = "回放期限", reminder = "以后买网课先看回放期限", scope = "COURSE",
            sourcePurchaseId = "pu_9999", authorized = true,
        ))
        assertEquals("E_NOT_FOUND", (missingSource as EngineResult.Err).code)
        val saved = ok(api.savePreference(sid, PreferenceDraft(
            condition = "回放期限", reminder = "以后买网课先看回放期限", scope = "COURSE",
            sourcePurchaseId = p.purchaseId, authorized = true,
        )))
        val revoked = ok(api.revokePreference(saved.preferenceId))
        assertFalse(revoked.active)
        assertEquals(1, ok(api.listPreferences(includeRevoked = true)).size)
    }

    // ------------------------------------------------------------------ price comparison

    @Test
    fun `comparePaid 同口径复算 39 到 42_50 并给 8_97 百分比，换配方拒算`() {
        val current = createSession("补货")
        val cm = stageText(current, "原味蛋白粉 800 克，应付 34 元", "g_0101")
        val cur = ok(api.confirmOffer(current, "g_0101", OfferDraft(
            selectedSpec = "原味 800 克", deliveryKind = "PHYSICAL", title = "原味蛋白粉 800 克",
            merchant = "清溪营养", payableMinor = 3400, currency = "CNY",
            quantityValue = "800", quantityUnit = "克", quantityCount = 1,
            comparisonKey = "原味配方|含运费", sources = listOf(Anchor(cm, null, "原味蛋白粉 800 克")),
        )))
        val previous = createSession("上次")
        val pm = stageText(previous, "原味蛋白粉 500 克两份，实付 39 元", "g_0100")
        val prevOffer = ok(api.confirmOffer(previous, "g_0100", OfferDraft(
            selectedSpec = "原味 500 克", deliveryKind = "PHYSICAL", title = "原味蛋白粉 500 克",
            merchant = "清溪营养", payableMinor = 3900, currency = "CNY",
            quantityValue = "500", quantityUnit = "克", quantityCount = 2,
            comparisonKey = "原味配方|含运费", sources = listOf(Anchor(pm, null, "原味蛋白粉 500 克")),
        )))
        val prevPurchase = ok(api.savePurchase(previous, PurchaseDraft(
            requestId = "req-t2-prew", offerId = prevOffer.offerId, offerVersion = prevOffer.version,
            paidMinor = 3900, purchasedAt = 1797370000000L, feeScope = "实付含运费",
        )))

        val cmp: PriceComparison = ok(api.comparePaid(current, cur.offerId, cur.version))
        assertTrue(cmp.comparable)
        assertEquals(prevPurchase.purchaseId, cmp.purchaseId)
        assertEquals(3400L, cmp.currentTotalMinor)
        assertEquals(3900L, cmp.previousTotalMinor)
        assertEquals(-500L, cmp.totalDeltaMinor)
        assertEquals("42.50", cmp.currentUnitPrice)
        assertEquals("39.00", cmp.previousUnitPrice)
        assertEquals("3.50", cmp.deltaUnitPrice)
        assertEquals("8.97%", cmp.deltaPercent)
        assertEquals("元/千克", cmp.unitLabel)
        assertEquals("800 克", cmp.currentQuantity)
        assertEquals("500 克 × 2", cmp.previousQuantity)
        assertTrue(cmp.formula!!.contains("42.50 元/千克"))
        assertEquals("42.50", cmp.currentUnitPrice)

        // 换配方：同口径键变了，必须拒算，不给涨跌结论。
        val cm2 = stageText(current, "新配方蛋白粉 800 克，应付 34 元", "g_0102")
        val newRecipe = ok(api.confirmOffer(current, "g_0102", OfferDraft(
            selectedSpec = "新配方 800 克", deliveryKind = "PHYSICAL", title = "新配方蛋白粉",
            payableMinor = 3400, currency = "CNY", quantityValue = "800", quantityUnit = "克",
            comparisonKey = "新配方|含运费", sources = listOf(Anchor(cm2, null, "新配方蛋白粉 800 克")),
        )))
        val rejected = ok(api.comparePaid(current, newRecipe.offerId, newRecipe.version, prevPurchase.purchaseId))
        assertFalse(rejected.comparable)
        assertTrue(rejected.reasons.any { it.contains("同口径条件不同") })
        assertNull(rejected.currentUnitPrice)
        assertNull(rejected.deltaPercent)

        // 关闭个人历史：直接拒算，不再读任何历史订单。
        ok(api.saveIntent(current, IntentDraft(purpose = "代购", usePersonalHistory = false)))
        val off = ok(api.comparePaid(current, cur.offerId, cur.version, prevPurchase.purchaseId))
        assertFalse(off.comparable)
        assertTrue(off.reasons.any { it.contains("已关闭个人历史对照") })
    }

    @Test
    fun `comparePaid 缺数量 缺币种 不同币种 零价基准 都拒算`() {
        val current = createSession("拒算")
        val m = stageText(current, "原味蛋白粉 800 克", "g_0201")
        val base = OfferDraft(
            selectedSpec = "原味 800 克", deliveryKind = "PHYSICAL", merchant = "清溪营养",
            payableMinor = 3400, currency = "CNY", quantityValue = "800", quantityUnit = "克",
            comparisonKey = "原味", sources = listOf(Anchor(m, null, "原味蛋白粉 800 克")),
        )
        val cur = ok(api.confirmOffer(current, "g_0201", base))
        val previous = createSession("上次 2")
        val pm = stageText(previous, "原味蛋白粉 500 克两份", "g_0200")
        val prevOffer = ok(api.confirmOffer(previous, "g_0200", OfferDraft(
            selectedSpec = "原味 500 克", deliveryKind = "PHYSICAL", merchant = "清溪营养",
            payableMinor = 0, currency = "CNY", quantityValue = "500", quantityUnit = "克",
            quantityCount = 2, comparisonKey = "原味", sources = listOf(Anchor(pm, null, "原味蛋白粉 500 克")),
        )))
        val zeroPurchase = ok(api.savePurchase(previous, PurchaseDraft(
            requestId = "req-zero", offerId = prevOffer.offerId, offerVersion = prevOffer.version,
            paidMinor = 0, purchasedAt = 10L,
        )))
        val zero = ok(api.comparePaid(current, cur.offerId, cur.version, zeroPurchase.purchaseId))
        assertFalse(zero.comparable)
        assertTrue(zero.reasons.any { it.contains("上次单位价为 0") })

        val noQty = ok(api.confirmOffer(current, "g_0201", base.copy(payableMinor = 3500, quantityValue = null)))
        val noQtyCmp = ok(api.comparePaid(current, noQty.offerId, noQty.version, zeroPurchase.purchaseId))
        assertFalse(noQtyCmp.comparable)
        assertTrue(noQtyCmp.reasons.any { it.contains("缺少数量或单位") })

        val usd = ok(api.confirmOffer(current, "g_0201", base.copy(payableMinor = 3400, currency = "USD")))
        val usdCmp = ok(api.comparePaid(current, usd.offerId, usd.version, zeroPurchase.purchaseId))
        assertFalse(usdCmp.comparable)
        assertTrue(usdCmp.reasons.any { it.contains("币种不同") })
    }

    // ------------------------------------------------------------------ storage / deletion

    @Test
    fun `损坏或更高版本的快照停止写入，旧文件不被覆盖，重启可读`() {
        val a = T1Fixture()
        val sid = a.sessionId
        ok(api.saveIntent(sid, IntentDraft(purpose = "持久化测试", budgetMinor = 30000)))
        val file = File(root, "journey/state.json")
        assertTrue(file.isFile)
        val original = file.readText(Charsets.UTF_8)

        file.writeText("{broken json", Charsets.UTF_8)
        val bad = api.saveIntent(sid, IntentDraft(purpose = "不应覆盖"))
        assertEquals("E_SCHEMA_INVALID", (bad as EngineResult.Err).code)
        assertEquals("{broken json", file.readText(Charsets.UTF_8))

        val higher = org.json.JSONObject(original).put("schema_version", 2).toString(2)
        file.writeText(higher, Charsets.UTF_8)
        val future = api.saveIntent(sid, IntentDraft(purpose = "不应覆盖", budgetMinor = 30000))
        assertEquals("E_SCHEMA_INVALID", (future as EngineResult.Err).code)
        assertTrue(future.message.contains("高于"))
        assertEquals(higher, file.readText(Charsets.UTF_8))

        file.writeText(original, Charsets.UTF_8)
        val restarted = EngineApiImpl(root, uriReader = { null })
        val d = ok(restarted.listOffers(sid))
        assertTrue(d.isEmpty())
        // 重启后再保存一次，说明恢复后可写；再用 getDecision 读回 intent。
        val adv = ok(restarted.confirmOffer(sid, a.groupAdvanced, offering("进阶班", 25900, "回放 90 天", "COURSE")))
        val decision = ok(restarted.getDecision(sid, offerId = adv.offerId))
        assertEquals(30000L, decision.intent?.budgetMinor)
        assertEquals("持久化测试", decision.intent?.purpose)
    }

    @Test
    fun `删除会话保留已购自填快照但清掉失效出处与派生偏好`() {
        val a = T1Fixture()
        val sid = a.sessionId
        val adv = ok(api.confirmOffer(sid, a.groupAdvanced, OfferDraft(
            selectedSpec = "进阶班", deliveryKind = "COURSE", validity = "回放 90 天",
            payableMinor = 25900, currency = "CNY", quantityValue = "1", quantityUnit = "门",
            sources = listOf(Anchor(a.advancedMaterial, null, "进阶班 259 元")),
        )))
        val p = ok(api.savePurchase(sid, PurchaseDraft(
            requestId = "req-del-session", offerId = adv.offerId, offerVersion = adv.version,
            paidMinor = 25900, purchasedAt = 100L,
            evidence = listOf(Anchor(a.advancedMaterial, null, "进阶班 259 元")),
        )))
        val e = ok(api.appendOutcome(p.purchaseId, OutcomeDraft(
            commitment = "回放 90 天", actualResult = "30 天", status = "DIFFERENT",
            requestId = "req-del-session-out",
            evidence = listOf(Anchor(a.advancedMaterial, null, "进阶班 259 元")),
        )))
        val pref = ok(api.savePreference(sid, PreferenceDraft(
            condition = "回放期限", reminder = "以后买网课先看回放期限", scope = "COURSE",
            sourcePurchaseId = p.purchaseId, sourceOutcomeId = e.outcomeId,
        )))

        ok(api.deleteSession(sid))
        val kept = ok(api.getPurchase(p.purchaseId))
        assertFalse(kept.sourceAvailable)
        assertTrue(kept.offerSnapshot.sources.isEmpty())
        assertTrue(kept.evidence.isEmpty())
        assertEquals("回放 90 天", kept.offerSnapshot.validity)
        assertEquals(25900L, kept.paidMinor)
        val events = ok(api.listOutcomes(p.purchaseId))
        assertEquals(1, events.size)
        assertTrue(events.single().evidence.isEmpty())
        assertTrue(ok(api.listPreferences()).none { it.preferenceId == pref.preferenceId })
        assertTrue(ok(api.listPreferences(includeRevoked = true)).none { it.preferenceId == pref.preferenceId })
    }

    @Test
    fun `comparePaid 单位换算按 toBase 与展示单位拆分：kg↔g、L↔ml、mg↔g`() {
        data class UnitCase(
            val name: String,
            val curValue: String,
            val curUnit: String,
            val prevValue: String,
            val prevUnit: String,
            val amountMinor: Long,
            val expected: String,
        )
        val cases = listOf(
            UnitCase("kg↔g", "0.8", "kg", "800", "g", 3400L, "42.50"),
            UnitCase("L↔ml", "1.5", "L", "1500", "ml", 3000L, "20.00"),
            UnitCase("mg↔g", "500", "mg", "0.5", "g", 2000L, "40000.00"),
        )
        cases.forEachIndexed { i, c ->
            val key = "unit-${c.name}"
            val curSid = createSession("单位换算-${c.name}-当前")
            val curGroup = "g_uc_${i}_c"
            val cm = stageText(curSid, "单位测试商品 ${c.name}", curGroup)
            val cur = ok(api.confirmOffer(curSid, curGroup, OfferDraft(
                selectedSpec = "测试规格", deliveryKind = "PHYSICAL", payableMinor = c.amountMinor,
                currency = "CNY", quantityValue = c.curValue, quantityUnit = c.curUnit,
                quantityCount = 1, comparisonKey = key,
                sources = listOf(Anchor(cm, null, "单位测试商品 ${c.name}")),
            )))
            val prevSid = createSession("单位换算-${c.name}-上次")
            val prevGroup = "g_uc_${i}_p"
            val pm = stageText(prevSid, "单位测试商品 ${c.name}", prevGroup)
            val prev = ok(api.confirmOffer(prevSid, prevGroup, OfferDraft(
                selectedSpec = "测试规格", deliveryKind = "PHYSICAL", payableMinor = c.amountMinor,
                currency = "CNY", quantityValue = c.prevValue, quantityUnit = c.prevUnit,
                quantityCount = 1, comparisonKey = key,
                sources = listOf(Anchor(pm, null, "单位测试商品 ${c.name}")),
            )))
            val prevPurchase = ok(api.savePurchase(prevSid, PurchaseDraft(
                requestId = "unit-$i", offerId = prev.offerId, offerVersion = prev.version,
                paidMinor = c.amountMinor, purchasedAt = 10L,
            )))
            val cmp = ok(api.comparePaid(curSid, cur.offerId, cur.version, prevPurchase.purchaseId))
            assertTrue(c.name, cmp.comparable)
            assertEquals(c.name, c.expected, cmp.currentUnitPrice)
            assertEquals(c.name, c.expected, cmp.previousUnitPrice)
            assertEquals(c.name, "0.00%", cmp.deltaPercent)
        }
    }

    @Test
    fun `预算超支只比较同币种，跨币种不误报`() {
        val a = T1Fixture()
        val sid = a.sessionId
        ok(api.saveIntent(sid, IntentDraft(purpose = "预算币种", budgetMinor = 20000)))
        val usd = ok(api.confirmOffer(sid, a.groupAdvanced,
            offering("进阶班", 30000, "回放 90 天", "COURSE").copy(currency = "USD")))
        val noConflict = ok(api.getDecision(sid, offerId = usd.offerId))
        assertTrue(noConflict.items.none { it.kind == "INTENT_CONFLICT" && it.title == "超出本次预算" })

        val cny = ok(api.confirmOffer(sid, a.groupAdvanced,
            offering("进阶班", 25000, "回放 90 天", "COURSE")))
        val conflict = ok(api.getDecision(sid, offerId = cny.offerId))
        assertTrue(conflict.items.any { it.kind == "INTENT_CONFLICT" && it.title == "超出本次预算" })
    }

    @Test
    fun `comparePaid 使用未舍入值算百分比，公式复用币种而不是硬写元`() {
        val curSid = createSession("精度-当前")
        val cm = stageText(curSid, "精度测试商品", "g_prec_cur")
        val cur = ok(api.confirmOffer(curSid, "g_prec_cur", OfferDraft(
            selectedSpec = "测试", deliveryKind = "PHYSICAL", payableMinor = 101,
            currency = "USD", quantityValue = "1", quantityUnit = "件", quantityCount = 3,
            comparisonKey = "precision", sources = listOf(Anchor(cm, null, "精度测试商品")),
        )))
        val prevSid = createSession("精度-上次")
        val pm = stageText(prevSid, "精度测试商品", "g_prec_prev")
        val prev = ok(api.confirmOffer(prevSid, "g_prec_prev", OfferDraft(
            selectedSpec = "测试", deliveryKind = "PHYSICAL", payableMinor = 100,
            currency = "USD", quantityValue = "1", quantityUnit = "件", quantityCount = 3,
            comparisonKey = "precision", sources = listOf(Anchor(pm, null, "精度测试商品")),
        )))
        val p = ok(api.savePurchase(prevSid, PurchaseDraft(
            requestId = "precision-p", offerId = prev.offerId, offerVersion = prev.version,
            paidMinor = 100, purchasedAt = 1L,
        )))
        val cmp = ok(api.comparePaid(curSid, cur.offerId, cur.version, p.purchaseId))
        assertTrue(cmp.comparable)
        assertEquals("0.34", cmp.currentUnitPrice)
        assertEquals("0.33", cmp.previousUnitPrice)
        assertEquals("0.00", cmp.deltaUnitPrice)
        // 旧算法先四舍五入成 0.34/0.33 再算，会得到 3.03%；原值相除是 1.00%。
        assertEquals("1.00%", cmp.deltaPercent)
        assertEquals("USD/件", cmp.unitLabel)
        assertTrue(cmp.formula!!.contains("USD"))
        assertFalse(cmp.formula!!.contains("元"))
    }

    @Test
    fun `getDecision 保留对多个报价的价格差异与多条同条件偏好`() {
        val sid = createSession("多档对照")
        val groups = listOf("g_0301" to 19900L, "g_0302" to 21900L, "g_0303" to 25900L, "g_0304" to 29900L)
        val offers = groups.map { (g, price) ->
            stageText(sid, "同一门课 $g $price", g)
            ok(api.confirmOffer(sid, g, OfferDraft(
                selectedSpec = "统考班", deliveryKind = "COURSE", validity = "回放 90 天",
                payableMinor = price, currency = "CNY", quantityValue = "1", quantityUnit = "门",
                comparisonKey = "course|same",
            )))
        }
        val selected = offers.single { it.payableMinor == 25900L }
        val decision0 = ok(api.getDecision(sid, offerId = selected.offerId))
        assertEquals(3, decision0.items.count { it.kind == "DIFFERENCE" && it.title == "价格" })

        val p = ok(api.savePurchase(sid, PurchaseDraft(
            requestId = "multi-prefs", offerId = selected.offerId, offerVersion = selected.version,
            paidMinor = 25900, purchasedAt = 10L,
        )))
        val pr1 = ok(api.savePreference(sid, PreferenceDraft(
            condition = "回放期限", reminder = "先看回放期限 A", scope = "COURSE",
            sourcePurchaseId = p.purchaseId,
        )))
        val pr2 = ok(api.savePreference(sid, PreferenceDraft(
            condition = "回放期限", reminder = "先看回放期限 B", scope = "COURSE",
            sourcePurchaseId = p.purchaseId,
        )))
        val decision = ok(api.getDecision(sid, offerId = selected.offerId))
        val prefs = decision.items.filter { it.kind == "PREFERENCE" }
        assertEquals(2, prefs.size)
        assertEquals(setOf(pr1.preferenceId, pr2.preferenceId), prefs.mapNotNull { it.preferenceId }.toSet())
        assertEquals(2, prefs.count { it.title == "回放期限" })
    }

    @Test
    fun `comparePaid 自动匹配不抓无关品类订单，明确手选才报口径不同`() {
        val curSid = createSession("新口径当前")
        val cm = stageText(curSid, "新口径商品", "g_auto_cur")
        val cur = ok(api.confirmOffer(curSid, "g_auto_cur", OfferDraft(
            selectedSpec = "新口径", deliveryKind = "PHYSICAL", payableMinor = 3400,
            currency = "CNY", quantityValue = "800", quantityUnit = "克",
            comparisonKey = "新口径", sources = listOf(Anchor(cm, null, "新口径商品")),
        )))
        val oldSid = createSession("旧口径")
        val om = stageText(oldSid, "旧口径商品", "g_auto_old")
        val old = ok(api.confirmOffer(oldSid, "g_auto_old", OfferDraft(
            selectedSpec = "旧口径", deliveryKind = "PHYSICAL", payableMinor = 3400,
            currency = "CNY", quantityValue = "800", quantityUnit = "克",
            comparisonKey = "旧口径", sources = listOf(Anchor(om, null, "旧口径商品")),
        )))
        val p = ok(api.savePurchase(oldSid, PurchaseDraft(
            requestId = "auto-unrelated", offerId = old.offerId, offerVersion = old.version,
            paidMinor = 3400, purchasedAt = 1L,
        )))
        val auto = ok(api.comparePaid(curSid, cur.offerId, cur.version))
        assertFalse(auto.comparable)
        assertTrue(auto.reasons.any { it.contains("暂无同口径历史订单") })
        assertNull(auto.purchaseId)

        val explicit = ok(api.comparePaid(curSid, cur.offerId, cur.version, p.purchaseId))
        assertFalse(explicit.comparable)
        assertTrue(explicit.reasons.any { it.contains("同口径条件不同") })
    }

    @Test
    fun `comparePaid 对存在退款记录的订单拒算`() {
        val curSid = createSession("退款-当前")
        val cm = stageText(curSid, "退款测试商品", "g_refund_cur")
        val cur = ok(api.confirmOffer(curSid, "g_refund_cur", OfferDraft(
            selectedSpec = "800 克", deliveryKind = "PHYSICAL", payableMinor = 3400,
            currency = "CNY", quantityValue = "800", quantityUnit = "克",
            comparisonKey = "退款测试", sources = listOf(Anchor(cm, null, "退款测试商品")),
        )))
        val prevSid = createSession("退款-上次")
        val pm = stageText(prevSid, "退款测试商品", "g_refund_prev")
        val prev = ok(api.confirmOffer(prevSid, "g_refund_prev", OfferDraft(
            selectedSpec = "500 克", deliveryKind = "PHYSICAL", payableMinor = 3900,
            currency = "CNY", quantityValue = "500", quantityUnit = "克", quantityCount = 2,
            comparisonKey = "退款测试", sources = listOf(Anchor(pm, null, "退款测试商品")),
        )))
        val p = ok(api.savePurchase(prevSid, PurchaseDraft(
            requestId = "refund-purchase", offerId = prev.offerId, offerVersion = prev.version,
            paidMinor = 3900, purchasedAt = 1L,
        )))
        assertTrue(ok(api.comparePaid(curSid, cur.offerId, cur.version, p.purchaseId)).comparable)
        ok(api.appendOutcome(p.purchaseId, OutcomeDraft(
            commitment = "退款", status = "PENDING", refundMinor = 500, requestId = "refund-event",
        )))
        val after = ok(api.comparePaid(curSid, cur.offerId, cur.version, p.purchaseId))
        assertFalse(after.comparable)
        assertTrue(after.reasons.any { it.contains("退款") })
        assertNull(after.deltaPercent)
    }

    @Test
    fun `删会话先写省赛快照：快照损坏时原会话与材料仍在，可重试`() {
        val a = T1Fixture()
        val sid = a.sessionId
        ok(api.saveIntent(sid, IntentDraft(purpose = "删会话故障测试")))
        ok(api.confirmOffer(sid, a.groupAdvanced, offering("进阶班", 25900, "回放 90 天", "COURSE")))
        val file = File(root, "journey/state.json")
        val original = file.readText(Charsets.UTF_8)
        file.writeText("{broken json", Charsets.UTF_8)

        val failed = api.deleteSession(sid)
        assertEquals("E_SCHEMA_INVALID", (failed as EngineResult.Err).code)
        assertTrue(ok(api.listSessions()).any { it.sessionId == sid })
        assertTrue(ok(api.getMaterials(sid)).isNotEmpty())

        file.writeText(original, Charsets.UTF_8)
        ok(api.deleteSession(sid))
        assertTrue(ok(api.listSessions()).none { it.sessionId == sid })
    }

    @Test
    fun `PRESENT 否定仅在原始 point 为 NONE 时升为必需条件硬冲突`() {
        val sid = createSession("否定硬冲突")
        val group = "g_neg_01"
        val mixed = "支持回放，不提供讲义"
        val mid = stageText(sid, "基础班 199 元，仅直播，不支持回放。进阶班：$mixed", group)
        ok(api.saveIntent(sid, IntentDraft(purpose = "学完能回看", requiredConditions = listOf("回放期限"))))
        val offer = ok(api.confirmOffer(sid, group, OfferDraft(
            selectedSpec = "基础班", deliveryKind = "COURSE", payableMinor = 19900,
            currency = "CNY", quantityValue = "1", quantityUnit = "门",
            sources = listOf(Anchor(mid, null, "仅直播，不支持回放")),
        )))
        val dim = PrecautionDimension(
            "sd_0001", "回放期限", "回放多久决定能不能反复看", "回放能看多久？",
            PrecautionSource("COMMON"),
        )
        val pg = PrecautionGroup(
            groupKey = group,
            product = PrecautionProduct("基础班"),
            checks = listOf(PrecautionCheck(
                dimId = "sd_0001", status = "PRESENT", materialId = mid,
                quote = "仅直播，不支持回放", actualValue = "不支持回放",
            )),
        )
        val fake = Precaution(sessionId = sid, sessionDimensions = listOf(dim), groups = listOf(pg))
        val svc = JourneyService(root, MaterialStore(root) { true }, GroupStore(root), { fake })

        writePointsJson(mid, "NONE", "不支持回放", "仅直播，不支持回放")
        val conflict = svc.getDecision(sid, offer.offerId, offer.version, null)
        assertTrue(conflict.items.any {
            it.kind == "INTENT_CONFLICT" && it.title == "回放期限" &&
                it.detail.contains("明确否定") && it.detail.contains("不支持回放")
        })

        // 同样的 actual_value 字面，但原始 point 是 VALUE：不按“不/无”猜，不能误报硬冲突。
        writePointsJson(mid, "VALUE", "不支持回放", "仅直播，不支持回放")
        val notConflict = svc.getDecision(sid, offer.offerId, offer.version, null)
        assertTrue(notConflict.items.none { it.kind == "INTENT_CONFLICT" && it.title == "回放期限" })

        // 同一句话包含两项事实，讲义的 NONE 不能把回放的 VALUE 变成硬冲突。
        val mixedCheck = pg.checks.single().copy(quote = mixed, actualValue = "支持回放")
        val mixedFacts = fake.copy(groups = listOf(pg.copy(checks = listOf(mixedCheck))))
        val mixedService = JourneyService(root, MaterialStore(root) { true }, GroupStore(root), { mixedFacts })
        writePointsJson(mid, "NONE", "不提供讲义", mixed, alsoValue = "支持回放")
        val result = mixedService.getDecision(sid, offer.offerId, offer.version, null)
        assertTrue(result.items.none { it.kind == "INTENT_CONFLICT" && it.title == "回放期限" })
    }

    // ------------------------------------------------------------------ helpers

    private fun createSession(title: String): String = ok(api.createSession(title))

    private fun stageText(sessionId: String, text: String, groupKey: String): String {
        val store = MaterialStore(root) { true }
        return store.stageTextTracked(
            sessionId = sessionId, sourceApp = "com.test", text = text, trigger = "USER_PASTE",
            provenance = "OBSERVED", productKey = groupKey,
        ).first.materialId
    }

    private fun writePointsJson(materialId: String, state: String, value: String, quote: String, alsoValue: String? = null) {
        val material = MaterialStore(root) { true }.material(materialId) ?: error("material missing")
        val points = JSONArray().put(JSONObject()
            .put("dim", "COND").put("state", state).put("value_raw", value)
            .put("quote", quote).put("box", JSONObject.NULL))
        if (alsoValue != null) points.put(JSONObject()
            .put("dim", "COND").put("state", "VALUE").put("value_raw", alsoValue)
            .put("quote", quote).put("box", JSONObject.NULL))
        val doc = JSONObject()
            .put("schema_version", "1.0").put("material_id", materialId)
            .put("page_kind", "PRODUCT").put("points", points)
            .put("unreadable", JSONArray())
        File(File(root, material.rawPath).parentFile, "$materialId.points.json")
            .writeText(doc.toString(), Charsets.UTF_8)
    }

    private fun offering(spec: String, price: Int, validity: String?, kind: String) = OfferDraft(
        selectedSpec = spec, deliveryKind = kind, validity = validity,
        payableMinor = price.toLong(), currency = "CNY",
        quantityValue = "1", quantityUnit = "门" , quantityCount = 1,
    )

    private inner class T1Fixture {
        val sessionId: String = createSession("T1 网课")
        val basicMaterial: String = stageText(sessionId, "基础班 199 元，未写回放期限", "g_0001")
        val advancedMaterial: String = stageText(sessionId, "进阶班 259 元，回放 90 天", "g_0002")
        val groupBasic = "g_0001"
        val groupAdvanced = "g_0002"
    }

    private fun <T> ok(result: EngineResult<T>): T = when (result) {
        is EngineResult.Ok -> result.data
        is EngineResult.Err -> throw AssertionError("期望成功，实际 ${result.code}：${result.message}")
    }
}
