package com.emptor.engine.journey

import com.emptor.engine.api.Anchor
import com.emptor.engine.api.EngineApiImpl
import com.emptor.engine.api.EngineResult
import com.emptor.engine.api.IntentDraft
import com.emptor.engine.api.ManualPurchaseDraft
import com.emptor.engine.api.OfferDraft
import com.emptor.engine.api.OutcomeDraft
import com.emptor.engine.api.PreferenceDraft
import com.emptor.engine.api.PurchaseDraft
import com.emptor.engine.store.MaterialStore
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

/** D4：无会话补录旧单、refundSettled 与购物前个人历史提示。 */
class V3ManualHistoryTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val root get() = tmp.root
    private val api: EngineApiImpl by lazy { EngineApiImpl(root, uriReader = { null }) }

    // ------------------------------------------------------------------ manual purchase

    @Test
    fun `recordManualPurchase 无会话补录：幂等落盘、可参与 T2 比价、删除级联`() {
        val sid = createSession("T2 当前补货")
        val m = stageText(sid, "原味蛋白粉 800 克，应付 34 元", "g_0101")
        val cur = ok(api.confirmOffer(sid, "g_0101", OfferDraft(
            selectedSpec = "原味 800 克", deliveryKind = "PHYSICAL", title = "原味蛋白粉 800 克",
            merchant = "清溪营养", payableMinor = 3400, currency = "CNY",
            quantityValue = "800", quantityUnit = "克", quantityCount = 1,
            comparisonKey = "原味配方|含运费",
            sources = listOf(Anchor(m, null, "原味蛋白粉 800 克，应付 34 元")),
        )))

        val draft = ManualPurchaseDraft(
            requestId = "req_manual_t2_0001",
            title = "原味蛋白粉 800 克",
            merchant = "清溪营养",
            selectedSpec = "原味 800 克",
            deliveryKind = "PHYSICAL",
            paidMinor = 3900,
            currency = "CNY",
            quantityValue = "800",
            quantityUnit = "克",
            quantityCount = 1,
            comparisonKey = "原味配方|含运费",
            feeScope = "实付含运费",
            validity = null,
            purchasedAt = 1797919200000L,
            note = "无会话补录，用户自述",
        )
        val mp = ok(api.recordManualPurchase(draft))
        assertTrue(mp.manual)
        assertEquals("", mp.sessionId)
        assertFalse(mp.sourceAvailable)
        assertTrue(mp.evidence.isEmpty())
        assertEquals("MANUAL", mp.offerSnapshot.groupKey)
        assertEquals("原味蛋白粉 800 克", mp.offerSnapshot.title)
        assertEquals("原味 800 克", mp.offerSnapshot.selectedSpec)
        assertEquals(3900L, mp.paidMinor)

        // 同 requestId 同内容幂等；同 ID 改内容拒绝。
        assertEquals(mp.purchaseId, ok(api.recordManualPurchase(draft)).purchaseId)
        assertEquals(1, ok(api.listPurchases(null)).count { it.requestId == draft.requestId })
        val conflict = api.recordManualPurchase(draft.copy(paidMinor = 3901))
        assertEquals("E_INVALID_ACTION", (conflict as EngineResult.Err).code)

        // 独立快照写进 journey/state.json；global 列表找得到，会话列表不混入。
        val state = JSONObject(File(root, "journey/state.json").readText(Charsets.UTF_8))
        val rows = state.getJSONArray("purchases")
        val row = (0 until rows.length()).map { rows.getJSONObject(it) }
            .single { it.getString("purchase_id") == mp.purchaseId }
        assertTrue(row.getBoolean("manual"))
        assertEquals("", row.getString("session_id"))
        assertTrue(row.getBoolean("source_available").not())
        assertTrue(ok(api.listPurchases(null)).any { it.purchaseId == mp.purchaseId })
        assertTrue(ok(api.listPurchases(sid)).none { it.purchaseId == mp.purchaseId })
        assertEquals(mp, ok(api.getPurchase(mp.purchaseId)))

        // 参与 T2 同口径比价：800g 的 39 元旧单 → 本次 800g 34 元，单位价 48.75 → 42.50。
        val cmp = ok(api.comparePaid(sid, cur.offerId, cur.version))
        assertTrue(cmp.comparable)
        assertEquals(mp.purchaseId, cmp.purchaseId)
        assertEquals("42.50", cmp.currentUnitPrice)
        assertEquals("48.75", cmp.previousUnitPrice)
        assertEquals("-6.25", cmp.deltaUnitPrice)
        assertEquals("12.82%", cmp.deltaPercent)
        assertTrue(cmp.formula!!.contains("上次 39.00 元"))
        assertTrue(cmp.formula!!.contains("48.75 元/千克"))
        // 显式 purchaseId 同样能选它。
        assertEquals(mp.purchaseId, ok(api.comparePaid(sid, cur.offerId, cur.version, mp.purchaseId)).purchaseId)

        // 重启仍在。
        val restarted = EngineApiImpl(root, uriReader = { null })
        assertEquals(mp.purchaseId, ok(restarted.getPurchase(mp.purchaseId)).purchaseId)
        assertTrue(ok(restarted.comparePaid(sid, cur.offerId, cur.version)).comparable)

        // 补录旧单可追加履约与派生偏好；deletePurchase 按同一规则级联。
        val outcome = ok(api.appendOutcome(mp.purchaseId, OutcomeDraft(
            commitment = "800 克原味", actualResult = "待核对", status = "PENDING",
            requestId = "req_manual_outcome_0001",
        )))
        val pref = ok(api.savePreference(sid, PreferenceDraft(
            condition = "配方", reminder = "以后先看配方", scope = "PHYSICAL",
            sourcePurchaseId = mp.purchaseId, sourceOutcomeId = outcome.outcomeId,
            authorized = true, requestId = "req_manual_pref_0001",
        )))
        assertTrue(ok(api.listPreferences()).any { it.preferenceId == pref.preferenceId })
        ok(api.deletePurchase(mp.purchaseId))
        assertTrue(api.getPurchase(mp.purchaseId) is EngineResult.Err)
        assertTrue(api.listOutcomes(mp.purchaseId) is EngineResult.Err)
        assertTrue(ok(api.listPreferences(includeRevoked = true)).none { it.preferenceId == pref.preferenceId })
        assertTrue(ok(api.listPurchases(null)).none { it.purchaseId == mp.purchaseId })
        // 当前会话与当前报价不受删单影响。
        assertEquals(cur.offerId, ok(api.listOffers(sid)).single().offerId)
    }

    @Test
    fun `recordManualPurchase 拒绝空标题、负实付、坏数量与未知交付方式`() {
        val base = ManualPurchaseDraft(requestId = "req_manual_bad", title = "旧单", paidMinor = 100)
        assertEquals("E_INVALID_ACTION", (api.recordManualPurchase(base.copy(title = " ")) as EngineResult.Err).code)
        assertEquals("E_INVALID_ACTION", (api.recordManualPurchase(base.copy(paidMinor = -1)) as EngineResult.Err).code)
        assertEquals("E_INVALID_ACTION", (api.recordManualPurchase(base.copy(quantityValue = "1 件")) as EngineResult.Err).code)
        assertEquals("E_INVALID_ACTION", (api.recordManualPurchase(base.copy(quantityCount = 0)) as EngineResult.Err).code)
        assertEquals("E_INVALID_ACTION", (api.recordManualPurchase(base.copy(deliveryKind = "FOO")) as EngineResult.Err).code)
        assertEquals("E_INVALID_ACTION", (api.recordManualPurchase(base.copy(currency = "人民币")) as EngineResult.Err).code)
        assertTrue(ok(api.listPurchases(null)).isEmpty())
        // 校验失败没有落盘半条。
        assertFalse(File(root, "journey/state.json").isFile)
    }

    @Test
    fun `无会话补录旧单与原会话已删旧单都能保存为下次提醒`() {
        // 1) 无会话补录旧单：A 会把 purchase.sessionId="" 原样传给 savePreference；
        //    只要 sourcePurchaseId 指向现存订单就应放行，而不是报 E_SESSION_MISSING。
        val manual = ok(api.recordManualPurchase(ManualPurchaseDraft(
            requestId = "pref-manual-purchase", title = "旧网课 进阶班", merchant = "清溪学堂",
            selectedSpec = "进阶班", deliveryKind = "COURSE", paidMinor = 25900,
            currency = "CNY", quantityValue = "1", quantityUnit = "门", validity = "回放 90 天",
            purchasedAt = 1798027200000L,
        )))
        val prefManual = ok(api.savePreference("", PreferenceDraft(
            condition = "回放期限", reminder = "以后买网课先看回放期限", scope = "COURSE",
            sourcePurchaseId = manual.purchaseId, authorized = true, requestId = "pref-manual-1",
        )))
        assertEquals("", prefManual.sessionId)
        assertTrue(ok(api.listPreferences()).any { it.preferenceId == prefManual.preferenceId })

        // 带来源履约事件（sourceOutcomeId）也放行。
        val manualOutcome = ok(api.appendOutcome(manual.purchaseId, OutcomeDraft(
            commitment = "回放 90 天", actualResult = "实际 30 天", status = "DIFFERENT",
            requestId = "pref-manual-outcome",
        )))
        val prefManualOutcome = ok(api.savePreference("", PreferenceDraft(
            condition = "回放期限", reminder = "回放多久要问清", scope = "COURSE",
            sourcePurchaseId = manual.purchaseId, sourceOutcomeId = manualOutcome.outcomeId,
            authorized = true, requestId = "pref-manual-2",
        )))
        assertTrue(ok(api.listPreferences()).any { it.preferenceId == prefManualOutcome.preferenceId })

        // 2) 原会话已被删除，订单自填快照还在；sessionId 非空但已不存在，带有效来源同样放行。
        val deletedSid = createSession("将被删除的旧会话")
        val dm = stageText(deletedSid, "周末写作进阶班 259 元，回放 90 天", "g_old")
        val deletedOffer = ok(api.confirmOffer(deletedSid, "g_old", OfferDraft(
            selectedSpec = "进阶班", deliveryKind = "COURSE", title = "周末写作进阶班",
            validity = "回放 90 天", payableMinor = 25900, currency = "CNY",
            sources = listOf(Anchor(dm, null, "周末写作进阶班 259 元，回放 90 天")),
        )))
        val oldPurchase = ok(api.savePurchase(deletedSid, PurchaseDraft(
            requestId = "pref-deleted-purchase", offerId = deletedOffer.offerId,
            offerVersion = deletedOffer.version, paidMinor = 25900, purchasedAt = 1798027200000L,
        )))
        ok(api.deleteSession(deletedSid))
        val prefDeleted = ok(api.savePreference(deletedSid, PreferenceDraft(
            condition = "回放期限", reminder = "此后先看期限", scope = "COURSE",
            sourcePurchaseId = oldPurchase.purchaseId, authorized = true, requestId = "pref-deleted-1",
        )))
        assertEquals(deletedSid, prefDeleted.sessionId)
        assertTrue(ok(api.listPreferences()).any { it.preferenceId == prefDeleted.preferenceId })

        // 3) 既无有效会话、又无来源：仍按原语义报 E_SESSION_MISSING；来源不存在报 E_NOT_FOUND。
        val noSessionNoSource = api.savePreference("", PreferenceDraft(
            condition = "回放期限", reminder = "没有来源", scope = "ANY",
            authorized = true, requestId = "pref-no-source",
        ))
        assertEquals("E_SESSION_MISSING", (noSessionNoSource as EngineResult.Err).code)
        val badSource = api.savePreference("", PreferenceDraft(
            condition = "回放期限", reminder = "来源不存在", scope = "ANY",
            sourcePurchaseId = "pu_9999", authorized = true, requestId = "pref-bad-source",
        ))
        assertEquals("E_NOT_FOUND", (badSource as EngineResult.Err).code)
    }

    // ------------------------------------------------------------------ refundSettled

    @Test
    fun `refundSettled：未结清退款拒算，追加已结清事件后恢复比价且重启仍生效`() {
        val curSid = createSession("退款结清-当前")
        val cm = stageText(curSid, "退款测试商品 800 克", "g_refund_cur")
        val cur = ok(api.confirmOffer(curSid, "g_refund_cur", OfferDraft(
            selectedSpec = "800 克", deliveryKind = "PHYSICAL", payableMinor = 3400,
            currency = "CNY", quantityValue = "800", quantityUnit = "克",
            comparisonKey = "退款结清样例", sources = listOf(Anchor(cm, null, "退款测试商品 800 克")),
        )))
        val prevSid = createSession("退款结清-上次")
        val pm = stageText(prevSid, "退款测试商品 500 克", "g_refund_prev")
        val prev = ok(api.confirmOffer(prevSid, "g_refund_prev", OfferDraft(
            selectedSpec = "500 克", deliveryKind = "PHYSICAL", payableMinor = 3900,
            currency = "CNY", quantityValue = "500", quantityUnit = "克", quantityCount = 2,
            comparisonKey = "退款结清样例", sources = listOf(Anchor(pm, null, "退款测试商品 500 克")),
        )))
        val p = ok(api.savePurchase(prevSid, PurchaseDraft(
            requestId = "refund-settled-purchase", offerId = prev.offerId, offerVersion = prev.version,
            paidMinor = 3900, purchasedAt = 1797370000000L,
        )))

        assertTrue(ok(api.comparePaid(curSid, cur.offerId, cur.version, p.purchaseId)).comparable)

        // 未结清 → 拒算。
        val unsettled = ok(api.appendOutcome(p.purchaseId, OutcomeDraft(
            commitment = "未写退换", actualResult = "商家同意退款 5 元，尚未到账", status = "DIFFERENT",
            refundMinor = 500, requestId = "refund-unsettled",
        )))
        assertFalse(unsettled.refundSettled)
        val refused = ok(api.comparePaid(curSid, cur.offerId, cur.version, p.purchaseId))
        assertFalse(refused.comparable)
        assertTrue(refused.reasons.any { it.contains("退款") && it.contains("未结清") })
        assertNull(refused.deltaPercent)

        // 追加一条结清事件（同一笔 5 元已退款到账）→ 恢复比价。
        val settled = ok(api.appendOutcome(p.purchaseId, OutcomeDraft(
            commitment = "未写退换", actualResult = "5 元退款已到账", status = "DIFFERENT",
            refundMinor = 500, refundSettled = true, requestId = "refund-settled",
        )))
        assertTrue(settled.refundSettled)
        val after = ok(api.comparePaid(curSid, cur.offerId, cur.version, p.purchaseId))
        assertTrue("已结清应按规则允许比价：${after.reasons}", after.comparable)
        // 上次原实付 39.00 元，已结清退款 5.00 元 → 净实付 34.00 元 ÷ 1000 克 = 34.00 元/千克。
        assertEquals(3400L, after.previousTotalMinor)
        assertEquals(0L, after.totalDeltaMinor)
        assertEquals("42.50", after.currentUnitPrice)
        assertEquals("34.00", after.previousUnitPrice)
        assertEquals("8.50", after.deltaUnitPrice)
        assertEquals("25.00%", after.deltaPercent)
        assertTrue(after.formula!!.contains("原实付 39.00 元"))
        assertTrue(after.formula!!.contains("已结清退款 5.00 元"))
        assertTrue(after.formula!!.contains("净实付 34.00 元"))

        // 重启后结清状态仍生效（refund_settled 已落盘）。
        val restarted = EngineApiImpl(root, uriReader = { null })
        assertTrue(ok(restarted.listOutcomes(p.purchaseId)).single { it.outcomeId == settled.outcomeId }.refundSettled)
        assertTrue(ok(restarted.comparePaid(curSid, cur.offerId, cur.version, p.purchaseId)).comparable)

        // 只需追加「结清」事件（refundMinor 可空）也能把前面的未结清记录置为已结清。
        ok(api.appendOutcome(p.purchaseId, OutcomeDraft(
            commitment = "未写退换", actualResult = "再次确认退款已到账", status = "DIFFERENT",
            refundSettled = true, requestId = "refund-settled-again",
        )))
        val afterMarker = ok(api.comparePaid(curSid, cur.offerId, cur.version, p.purchaseId))
        assertTrue(afterMarker.comparable)
        assertEquals("34.00", afterMarker.previousUnitPrice) // 纯结清事件沿用之前的 5 元退款额

        // 全额退款已结清：净实付 0 → 拒算并明确说「已全额退款」，不给单位价。
        ok(api.appendOutcome(p.purchaseId, OutcomeDraft(
            commitment = "未写退换", actualResult = "剩余货款已全部退回", status = "DIFFERENT",
            refundMinor = 3900, refundSettled = true, requestId = "refund-full-settled",
        )))
        val fullRefund = ok(api.comparePaid(curSid, cur.offerId, cur.version, p.purchaseId))
        assertFalse(fullRefund.comparable)
        assertTrue("全额退款应明确拒算：${fullRefund.reasons}", fullRefund.reasons.any { it.contains("全额退款") })
        assertNull(fullRefund.deltaPercent)
        assertNull(fullRefund.previousUnitPrice)
        assertEquals(0L, fullRefund.previousTotalMinor)
    }

    // ------------------------------------------------------------------ M1 history hints

    @Test
    fun `M1 购物前历史提示：同类有效权益与疑似重复已购，usePersonalHistory=false 严禁漏出`() {
        val now = System.currentTimeMillis()
        // 两条旧单：较新的基础班（同款另一档位）→ ACTIVE_BENEFIT；较旧的进阶班（同档位）→ REPEAT。
        val prevBasic = buyCourse(
            title = "周末写作基础班", spec = "基础班", validity = "回放 90 天",
            price = 19900, purchasedAt = now - 86_400_000L, requestId = "m1-prev-basic",
        )
        val prevAdv = buyCourse(
            title = "周末写作进阶班", spec = "进阶班", validity = "回放 90 天",
            price = 25900, purchasedAt = now - 2 * 86_400_000L, requestId = "m1-prev-adv",
        )

        val sid = createSession("M1 下一次选课")
        val m = stageText(sid, "进阶班 259 元，回放 90 天", "g_0601")
        val offer = ok(api.confirmOffer(sid, "g_0601", OfferDraft(
            selectedSpec = "进阶班", deliveryKind = "COURSE", title = "周末写作进阶班",
            validity = "回放 90 天", payableMinor = 25900, currency = "CNY",
            quantityValue = "1", quantityUnit = "门",
            sources = listOf(Anchor(m, null, "进阶班 259 元，回放 90 天")),
        )))
        ok(api.saveIntent(sid, IntentDraft(purpose = "再学一门", budgetMinor = 30000, usePersonalHistory = true)))

        val on = ok(api.getDecision(sid, offer.offerId, offer.version))
        val active = on.items.single { it.kind == "ACTIVE_BENEFIT" }
        val repeat = on.items.single { it.kind == "REPEAT_PURCHASE" }
        assertEquals("已有同类有效权益", active.title)
        assertEquals(2, active.priority)
        assertEquals(prevBasic.purchaseId, active.relatedPurchaseId)
        assertTrue(active.detail.contains("基础班"))
        assertTrue(active.detail.contains("回放 90 天"))
        assertTrue(active.anchors.isNotEmpty())
        assertEquals("疑似重复已购", repeat.title)
        assertEquals(2, repeat.priority)
        assertEquals(prevAdv.purchaseId, repeat.relatedPurchaseId)
        assertTrue(repeat.detail.contains("进阶班"))
        assertTrue(repeat.anchors.isNotEmpty())
        // 历史提示是授权后的个人历史，不能伪装成偏好或差异。
        assertTrue(on.items.none { it.kind == "PREFERENCE" })
        assertTrue(on.items.none { it.kind == "DIFFERENCE" })

        // 关闭个人历史：必须一条历史提示都不漏出。
        ok(api.saveIntent(sid, IntentDraft(purpose = "帮朋友买，不看历史", budgetMinor = 30000, usePersonalHistory = false)))
        val off = ok(api.getDecision(sid, offer.offerId, offer.version))
        assertTrue("关闭个人历史后不得漏出：${off.items}",
            off.items.none { it.kind == "ACTIVE_BENEFIT" || it.kind == "REPEAT_PURCHASE" })
        assertEquals(emptyList<Any>(), off.items)

        // 重新打开后提示回来（每次从当前 intent 重算，不删原始事实）。
        ok(api.saveIntent(sid, IntentDraft(purpose = "自己再学一门", budgetMinor = 30000, usePersonalHistory = true)))
        val again = ok(api.getDecision(sid, offer.offerId, offer.version))
        assertTrue(again.items.any { it.kind == "ACTIVE_BENEFIT" })
        assertTrue(again.items.any { it.kind == "REPEAT_PURCHASE" })
    }

    @Test
    fun `M1 历史提示：过期权益不算有效权益；无会话补录旧单也可被疑似重复提示`() {
        val now = System.currentTimeMillis()
        // 7 天回放、已购 10 天 → 过期，不显示「同类有效权益」。
        val prevOld = buyCourse(
            title = "周末写作基础班", spec = "基础班", validity = "回放 7 天",
            price = 19900, purchasedAt = now - 10 * 86_400_000L, requestId = "m1-expired-basic",
        )
        val sid = createSession("M1 过期不提示")
        val m = stageText(sid, "进阶班 259 元，回放 90 天", "g_0602")
        val offer = ok(api.confirmOffer(sid, "g_0602", OfferDraft(
            selectedSpec = "进阶班", deliveryKind = "COURSE", title = "周末写作进阶班",
            validity = "回放 90 天", payableMinor = 25900, currency = "CNY",
            quantityValue = "1", quantityUnit = "门",
            sources = listOf(Anchor(m, null, "进阶班 259 元，回放 90 天")),
        )))
        ok(api.saveIntent(sid, IntentDraft(purpose = "再学", usePersonalHistory = true)))
        val d = ok(api.getDecision(sid, offer.offerId, offer.version))
        assertTrue("过期权益不应作为有效权益：${d.items}",
            d.items.none { it.kind == "ACTIVE_BENEFIT" })
        assertNotNull(ok(api.getPurchase(prevOld.purchaseId))) // 过期不等于删除，原始订单仍在

        // 无会话补录的同一档位旧单进入 REPEAT_PURCHASE。
        val manual = ok(api.recordManualPurchase(ManualPurchaseDraft(
            requestId = "m1-manual-repeat", title = "周末写作进阶班", merchant = "清溪学堂",
            selectedSpec = "进阶班", deliveryKind = "COURSE", paidMinor = 25900,
            currency = "CNY", quantityValue = "1", quantityUnit = "门",
            validity = "回放 90 天", purchasedAt = now - 3 * 86_400_000L,
            comparisonKey = "周末写作|进阶班",
        )))
        val sid2 = createSession("M1 补录旧单提示")
        val m2 = stageText(sid2, "进阶班 259 元，回放 90 天", "g_0603")
        val offer2 = ok(api.confirmOffer(sid2, "g_0603", OfferDraft(
            selectedSpec = "进阶班", deliveryKind = "COURSE", title = "周末写作进阶班",
            validity = "回放 90 天", payableMinor = 25900, currency = "CNY",
            quantityValue = "1", quantityUnit = "门",
            comparisonKey = "周末写作|进阶班",
            sources = listOf(Anchor(m2, null, "进阶班 259 元，回放 90 天")),
        )))
        ok(api.saveIntent(sid2, IntentDraft(purpose = "再学", usePersonalHistory = true)))
        val d2 = ok(api.getDecision(sid2, offer2.offerId, offer2.version))
        val hint = d2.items.single { it.kind == "REPEAT_PURCHASE" }
        assertEquals(manual.purchaseId, hint.relatedPurchaseId)
        assertTrue(hint.detail.contains("259.00 元"))
    }

    // ------------------------------------------------------------------ helpers

    private fun buyCourse(
        title: String,
        spec: String,
        validity: String,
        price: Long,
        purchasedAt: Long,
        requestId: String,
    ): com.emptor.engine.api.Purchase {
        val sid = createSession("旧单-$title")
        val m = stageText(sid, "$title $price 元，$validity", "g_prev")
        val offer = ok(api.confirmOffer(sid, "g_prev", OfferDraft(
            selectedSpec = spec, deliveryKind = "COURSE", title = title, validity = validity,
            payableMinor = price, currency = "CNY", quantityValue = "1", quantityUnit = "门",
            sources = listOf(Anchor(m, null, "$title $price 元，$validity")),
        )))
        return ok(api.savePurchase(sid, PurchaseDraft(
            requestId = requestId, offerId = offer.offerId, offerVersion = offer.version,
            paidMinor = price, purchasedAt = purchasedAt,
        )))
    }

    private fun createSession(title: String): String = ok(api.createSession(title))

    private fun stageText(sessionId: String, text: String, groupKey: String): String {
        val store = MaterialStore(root) { true }
        return store.stageTextTracked(
            sessionId = sessionId, sourceApp = "com.test", text = text, trigger = "USER_PASTE",
            provenance = "OBSERVED", productKey = groupKey,
        ).first.materialId
    }

    private fun <T> ok(result: EngineResult<T>): T = when (result) {
        is EngineResult.Ok -> result.data
        is EngineResult.Err -> throw AssertionError("期望成功，实际 ${result.code}：${result.message}")
    }
}
