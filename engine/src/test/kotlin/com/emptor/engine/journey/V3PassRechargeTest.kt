package com.emptor.engine.journey

import com.emptor.engine.api.Anchor
import com.emptor.engine.api.EngineApiImpl
import com.emptor.engine.api.EngineResult
import com.emptor.engine.api.IntentDraft
import com.emptor.engine.api.OfferDraft
import com.emptor.engine.api.OutcomeDraft
import com.emptor.engine.api.PassPlan
import com.emptor.engine.api.Precaution
import com.emptor.engine.api.PrecautionCheck
import com.emptor.engine.api.PrecautionDimension
import com.emptor.engine.api.PrecautionGroup
import com.emptor.engine.api.PrecautionProduct
import com.emptor.engine.api.PrecautionSource
import com.emptor.engine.api.PreferenceDraft
import com.emptor.engine.api.PurchaseDraft
import com.emptor.engine.api.RechargeInfo
import com.emptor.engine.group.GroupStore
import com.emptor.engine.store.MaterialStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** T4 次卡周频次与 T3 充值专项条目的 D 侧规则回归。 */
class V3PassRechargeTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val root get() = tmp.root
    private val api: EngineApiImpl by lazy { EngineApiImpl(root, uriReader = { null }) }

    // ------------------------------------------------------------------ T4

    @Test
    fun `T4 次卡 8 次 4 周每周 1 次：每周需 2 次、按计划约余 4 次，重启仍可读`() {
        val sid = createSession("T4 次卡")
        val m = stageText(sid, "当前卡种：滨江店十次卡\n剩余 8 次\n有效期还剩 4 周", "g_0401")
        val offer = ok(api.confirmOffer(sid, "g_0401", OfferDraft(
            selectedSpec = "滨江店十次卡", deliveryKind = "SERVICE", title = "游泳次卡",
            merchant = "水岸运动", validity = "有效期还剩 4 周",
            currency = "CNY",
            sources = listOf(Anchor(m, null, "剩余 8 次"), Anchor(m, null, "有效期还剩 4 周")),
            passPlan = PassPlan(
                remainingUses = 8, remainingWeeks = "4", plannedPerWeek = "1",
                startedAt = 1798041600000L, validUntil = 1800460800000L,
            ),
        )))
        ok(api.saveIntent(sid, IntentDraft(purpose = "周末游泳")))

        val d = ok(api.getDecision(sid, offer.offerId, offer.version))
        val est = d.passEstimate!!
        assertTrue(est.computable)
        assertEquals(emptyList<String>(), est.reasons)
        assertEquals("2", est.weeklyRequired)
        assertEquals("4", est.plannedUses)
        assertEquals("4", est.plannedRemaining)
        assertNotNull(est.formula)
        assertTrue(est.formula!!.contains("8 次 ÷ 剩余 4 周"))
        assertTrue(est.formula!!.contains("按每周 1 次"))
        assertEquals(8, est.remainingUses)
        assertEquals("4", est.remainingWeeks)
        assertEquals("1", est.plannedPerWeek)

        // 重启后 pass_plan 仍随 Offer 快照保留，估算结果一致。
        val restarted = EngineApiImpl(root, uriReader = { null })
        assertEquals("2", ok(restarted.getDecision(sid, offer.offerId, offer.version)).passEstimate!!.weeklyRequired)
        assertEquals("4", ok(restarted.listOffers(sid)).single().passPlan!!.remainingWeeks)
    }

    @Test
    fun `T4 缺起算日或缺到期日一律拒算并给明确原因，不给数字`() {
        val sid = createSession("T4 缺日期")
        val m = stageText(sid, "剩余 8 次\n有效期还剩 4 周", "g_0402")
        val base = OfferDraft(
            selectedSpec = "滨江店十次卡", deliveryKind = "SERVICE", title = "游泳次卡",
            validity = "有效期还剩 4 周", currency = "CNY",
            sources = listOf(Anchor(m, null, "剩余 8 次")),
        )

        val noStart = ok(api.confirmOffer(sid, "g_0402", base.copy(
            passPlan = PassPlan(8, "4", "1", startedAt = null, validUntil = 1800460800000L),
        )))
        val e1 = ok(api.getDecision(sid, noStart.offerId, noStart.version)).passEstimate!!
        assertFalse(e1.computable)
        assertTrue("缺起算日应写原因：${e1.reasons}", e1.reasons.any { it.contains("起算日") })
        assertNull(e1.weeklyRequired)
        assertNull(e1.plannedRemaining)

        // 换一个 offer（同组升版），到期日缺失但 remainingWeeks 仍写着 → 仍必须拒算。
        val noDue = ok(api.confirmOffer(sid, "g_0402", base.copy(
            passPlan = PassPlan(8, "4", "1", startedAt = 1798041600000L, validUntil = null),
        )))
        val e2 = ok(api.getDecision(sid, noDue.offerId, noDue.version)).passEstimate!!
        assertFalse(e2.computable)
        assertTrue("缺到期日应写原因：${e2.reasons}", e2.reasons.any { it.contains("到期日") })
        assertNull(e2.weeklyRequired)

        // 013 式缺期限：剩余周数与到期日都空 → 两条原因都在。
        val noTerm = ok(api.confirmOffer(sid, "g_0402", base.copy(
            passPlan = PassPlan(8, null, "1", startedAt = 1798041600000L, validUntil = null),
        )))
        val e3 = ok(api.getDecision(sid, noTerm.offerId, noTerm.version)).passEstimate!!
        assertFalse(e3.computable)
        assertTrue(e3.reasons.any { it.contains("剩余周数") })
        assertTrue(e3.reasons.any { it.contains("到期日") })
        assertNull(e3.formula)
        assertNull(e3.plannedUses)

        // 到期日不晚于起算日也拒算。
        val reversed = ok(api.confirmOffer(sid, "g_0402", base.copy(
            passPlan = PassPlan(8, "4", "1", startedAt = 1800460800000L, validUntil = 1798041600000L),
        )))
        val e4 = ok(api.getDecision(sid, reversed.offerId, reversed.version)).passEstimate!!
        assertFalse(e4.computable)
        assertTrue(e4.reasons.any { it.contains("晚于起算日") })
    }

    @Test
    fun `T4 非整数结果按 BigDecimal 末步两位展示，不给 passPlan 时不出估算`() {
        val sid = createSession("T4 舍入")
        val m = stageText(sid, "剩余 8 次\n有效期还剩 3 周", "g_0403")
        val base = OfferDraft(
            selectedSpec = "十次卡", deliveryKind = "SERVICE", title = "游泳次卡",
            validity = "有效期还剩 3 周", currency = "CNY",
            sources = listOf(Anchor(m, null, "剩余 8 次")),
        )
        val offer = ok(api.confirmOffer(sid, "g_0403", base.copy(
            passPlan = PassPlan(8, "3", "1", 1798041600000L, 1800259200000L),
        )))
        val est = ok(api.getDecision(sid, offer.offerId, offer.version)).passEstimate!!
        assertTrue(est.computable)
        assertEquals("2.67", est.weeklyRequired)
        assertEquals("3", est.plannedUses)
        assertEquals("5", est.plannedRemaining)

        // 没有 passPlan 的普通报价：passEstimate 为 null，不编频次。
        val sid2 = createSession("普通报价")
        val m2 = stageText(sid2, "普通商品 99 元", "g_0404")
        val plain = ok(api.confirmOffer(sid2, "g_0404", OfferDraft(
            selectedSpec = "标准", deliveryKind = "PHYSICAL", title = "普通商品",
            payableMinor = 9900, currency = "CNY", sources = listOf(Anchor(m2, null, "普通商品 99 元")),
        )))
        assertNull(ok(api.getDecision(sid2, plain.offerId, plain.version)).passEstimate)
    }

    // ------------------------------------------------------------------ T3

    @Test
    fun `T3 充值：基础到账与首充赠送待核分列，不断言少发，不触发网课偏好`() {
        // 先在另一个会话里留下一条只适用网课（scope=COURSE）的已授权偏好。
        val prefSid = createSession("T1 网课旧偏好")
        val pm = stageText(prefSid, "进阶班 259 元，回放 90 天", "g_0390")
        val pOffer = ok(api.confirmOffer(prefSid, "g_0390", OfferDraft(
            selectedSpec = "进阶班", deliveryKind = "COURSE", title = "周末写作进阶班",
            validity = "回放 90 天", payableMinor = 25900, currency = "CNY",
            quantityValue = "1", quantityUnit = "门",
            sources = listOf(Anchor(pm, null, "进阶班 259 元，回放 90 天")),
        )))
        val p = ok(api.savePurchase(prefSid, PurchaseDraft(
            requestId = "req_t3_course_purchase", offerId = pOffer.offerId,
            offerVersion = pOffer.version, paidMinor = 25900, purchasedAt = 1797933600000L,
        )))
        val po = ok(api.appendOutcome(p.purchaseId, OutcomeDraft(
            commitment = "回放 90 天", actualResult = "实际开通回放 30 天", status = "DIFFERENT",
            requestId = "req_t3_course_outcome",
        )))
        ok(api.savePreference(prefSid, PreferenceDraft(
            condition = "回放期限", reminder = "以后买网课先看回放期限", scope = "COURSE",
            sourcePurchaseId = p.purchaseId, sourceOutcomeId = po.outcomeId,
            authorized = true, requestId = "req_t3_course_pref",
        )))

        val sid = createSession("T3 充值")
        val m = stageText(sid, "星河点券\n安卓星湾一区\n已选：600 点券\n首充另赠 60 点券\n支付 60 元", "g_0301")
        val recharge = RechargeInfo(
            baseCredit = "600 点券", firstTopUpBonus = "60 点券", bonusCondition = null,
        )
        val draft = OfferDraft(
            selectedSpec = "600 点券", deliveryKind = "RECHARGE", title = "星河点券",
            merchant = "星河直充", region = "安卓星湾一区", payableMinor = 6000, currency = "CNY",
            quantityValue = "600", quantityUnit = "点券", quantityCount = 1,
            comparisonKey = "星河点券|安卓星湾一区",
            sources = listOf(Anchor(m, null, "已选：600 点券"), Anchor(m, null, "首充另赠 60 点券")),
            recharge = recharge,
        )
        val offer = ok(api.confirmOffer(sid, "g_0301", draft))
        ok(api.saveIntent(sid, IntentDraft(purpose = "给游戏账号充值 600 点券", budgetMinor = 10000)))

        val d = ok(api.getDecision(sid, offer.offerId, offer.version))
        val credit = d.items.single { it.kind == "RECHARGE_CREDIT" }
        val bonus = d.items.single { it.kind == "RECHARGE_BONUS_PENDING" }
        assertEquals("基础到账", credit.title)
        assertTrue(credit.detail.contains("600 点券"))
        assertTrue(credit.detail.contains("60.00 元"))
        assertEquals("首充赠送待核", bonus.title)
        assertTrue(bonus.detail.contains("60 点券"))
        assertTrue(bonus.detail.contains("待核"))
        assertTrue(bonus.detail.contains("资格"))
        assertTrue(bonus.suggestion!!.contains("首充赠送需要什么资格"))
        assertTrue(bonus.anchors.any { it.quote == "首充另赠 60 点券" })
        assertTrue(credit.anchors.any { it.quote == "已选：600 点券" })
        assertEquals("3", credit.priority.toString())
        assertEquals("3", bonus.priority.toString())

        val allText = d.items.joinToString("\n") { it.title + it.detail + (it.suggestion ?: "") }
        assertFalse(allText.contains("少发"))
        for (word in listOf("运费", "物流", "发货", "快递", "保修", "成色")) {
            assertFalse("充值决策不应出现 $word：$allText", allText.contains(word))
        }
        assertTrue("只适用网课的偏好不得在充值上出现", d.items.none { it.kind == "PREFERENCE" })

        // 充值字段随 Offer 快照持久化；重启仍读到，不丢。
        val restarted = EngineApiImpl(root, uriReader = { null })
        assertEquals(recharge, ok(restarted.listOffers(sid)).single().recharge)
        assertEquals("首充赠送待核", ok(restarted.getDecision(sid, offer.offerId, offer.version))
            .items.single { it.kind == "RECHARGE_BONUS_PENDING" }.title)

        // 写了资格条件时：仍待核（是否符合资格由商家判断），不假设已满足。
        val conditioned = ok(api.confirmOffer(sid, "g_0301", draft.copy(
            recharge = recharge.copy(bonusCondition = "仅新用户"),
        )))
        val bonus2 = ok(api.getDecision(sid, conditioned.offerId, conditioned.version))
            .items.single { it.kind == "RECHARGE_BONUS_PENDING" }
        assertTrue(bonus2.detail.contains("仅新用户"))
        assertTrue(bonus2.detail.contains("待核"))
    }

    @Test
    fun `T3 充值：即使提示层给了运费维度也不问运费`() {
        val sid = createSession("T3 运费过滤")
        val m = stageText(sid, "星河点券 已选：600 点券 首充另赠 60 点券 支付 60 元", "g_0302")
        val offer = ok(api.confirmOffer(sid, "g_0302", OfferDraft(
            selectedSpec = "600 点券", deliveryKind = "RECHARGE", title = "星河点券",
            payableMinor = 6000, currency = "CNY",
            sources = listOf(Anchor(m, null, "已选：600 点券")),
            recharge = RechargeInfo("600 点券", "60 点券", null),
        )))
        val dims = listOf(
            PrecautionDimension("sd_shipping", "运费", "实物才有", "包邮吗？", PrecautionSource("COMMON")),
            PrecautionDimension("sd_credit", "到账", "充值要看", "到账多少？", PrecautionSource("COMMON")),
        )
        val pg = PrecautionGroup(
            groupKey = "g_0302", product = PrecautionProduct("星河点券"),
            checks = listOf(
                PrecautionCheck(dimId = "sd_shipping", status = "ABSENT"),
                PrecautionCheck(dimId = "sd_credit", status = "PRESENT", materialId = m,
                    quote = "已选：600 点券", actualValue = "600 点券"),
            ),
            extraChecks = emptyList(),
        )
        val fake = Precaution(sessionId = sid, sessionDimensions = dims, groups = listOf(pg))
        val svc = JourneyService(root, MaterialStore(root) { true }, GroupStore(root), { fake })
        val d = svc.getDecision(sid, offer.offerId, offer.version, null)
        assertTrue("充值不应出现运费条目：${d.items}", d.items.none { it.title.contains("运费") })
        assertTrue(d.items.none { it.detail.contains("运费") || (it.suggestion ?: "").contains("运费") })
        assertTrue(d.items.any { it.kind == "RECHARGE_CREDIT" })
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

    private fun <T> ok(result: EngineResult<T>): T = when (result) {
        is EngineResult.Ok -> result.data
        is EngineResult.Err -> throw AssertionError("期望成功，实际 ${result.code}：${result.message}")
    }
}
