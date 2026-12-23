package com.emptor.engine.api

import com.emptor.engine.store.MaterialStore
import com.emptor.engine.view.Fixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 2026-12-23 v3.0 复测 P0-04：报价原文依据和购买凭据是两类来源，D 不把 offer.sources
 * 自动抄进 Purchase.evidence，也不按引文相同去重用户明确选择的凭据。
 */
class V3EvidenceSeparateTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun page(id: String): String =
        File(Fixtures.repoRoot, "collect/evaluation/pages/$id.txt").readText(Charsets.UTF_8)

    private fun <T> ok(result: EngineResult<T>): T = when (result) {
        is EngineResult.Ok -> result.data
        is EngineResult.Err -> throw AssertionError("期望成功，实际 ${result.code}：${result.message}")
    }

    @Test
    fun `报价来源与支付凭据独立保存_空凭据与重启后回查`() {
        val root = tmp.newFolder("engine-evidence")
        val api = EngineApiImpl(root, { null })
        val sid = ok(api.createSession("P0-04 凭据分开"))
        val store = MaterialStore(root) { true }
        val offerMaterial = store.stageText(
            sid, "com.emptor.app",
            page("002"), "USER_PASTE",
        ).materialId
        val group = ok(api.createGroup(sid, listOf(offerMaterial), "周末写作进阶班"))
        val offer = ok(
            api.confirmOffer(
                sid,
                group.groupKey,
                OfferDraft(
                    selectedSpec = "进阶班",
                    deliveryKind = "COURSE",
                    title = "周末写作进阶班",
                    merchant = "清溪学堂",
                    validity = "回放 90 天",
                    payableMinor = 25900,
                    currency = "CNY",
                    sources = listOf(Anchor(offerMaterial, null, "进阶班 259 元，回放 90 天")),
                ),
            ),
        )

        // ① 用户只在登记里填了报价依据、没有选支付材料：购买凭据必须为空，报价来源仍可查。
        val noPayment = ok(
            api.savePurchase(
                sid,
                PurchaseDraft(
                    requestId = "req_evidence_empty",
                    offerId = offer.offerId,
                    offerVersion = offer.version,
                    paidMinor = 25900,
                    currency = "CNY",
                    evidence = emptyList(),
                ),
            ),
        )
        assertTrue("没有支付材料时购买凭据为空", noPayment.evidence.isEmpty())
        assertEquals(
            listOf(Anchor(offerMaterial, null, "进阶班 259 元，回放 90 天")),
            noPayment.offerSnapshot.sources,
        )
        assertTrue(ok(api.getMaterialText(offerMaterial)).contains(noPayment.offerSnapshot.sources.single().quote))

        // ② 另选一份真实支付材料：凭据与报价来源分别指向两份材料，重启后仍各自可查。
        val paymentText = "支付成功\n实付 259 元\n订单号 20261223001"
        val paymentMaterial = store.stageText(sid, "com.emptor.app", paymentText, "USER_PASTE").materialId
        assertNotEquals(offerMaterial, paymentMaterial)
        val withPayment = ok(
            api.savePurchase(
                sid,
                PurchaseDraft(
                    requestId = "req_evidence_payment",
                    offerId = offer.offerId,
                    offerVersion = offer.version,
                    paidMinor = 25900,
                    currency = "CNY",
                    purchasedAt = 1_797_920_100_000L,
                    evidence = listOf(Anchor(paymentMaterial, null, "实付 259 元")),
                ),
            ),
        )
        assertEquals(listOf(Anchor(paymentMaterial, null, "实付 259 元")), withPayment.evidence)
        assertEquals(noPayment.offerSnapshot.sources, withPayment.offerSnapshot.sources)

        // ③ 即使用户明确选了与报价来源同一条引文，D 也不能按“相同”把凭据删掉。
        val sameQuote = ok(
            api.savePurchase(
                sid,
                PurchaseDraft(
                    requestId = "req_evidence_same_quote",
                    offerId = offer.offerId,
                    offerVersion = offer.version,
                    paidMinor = 25900,
                    currency = "CNY",
                    purchasedAt = 1_797_920_200_000L,
                    evidence = listOf(Anchor(offerMaterial, null, "回放 90 天")),
                ),
            ),
        )
        assertEquals(listOf(Anchor(offerMaterial, null, "回放 90 天")), sameQuote.evidence)

        // 重建引擎（模拟进程重启）：凭据、报价原文和原文 API 都还可分别追溯。
        val restarted = EngineApiImpl(root, { null })
        val first = ok(restarted.getPurchase(noPayment.purchaseId))
        assertTrue(first.evidence.isEmpty())
        assertEquals(noPayment.offerSnapshot.sources, first.offerSnapshot.sources)
        val second = ok(restarted.getPurchase(withPayment.purchaseId))
        assertEquals(listOf(Anchor(paymentMaterial, null, "实付 259 元")), second.evidence)
        assertEquals(listOf(Anchor(offerMaterial, null, "进阶班 259 元，回放 90 天")), second.offerSnapshot.sources)
        assertTrue(ok(restarted.getMaterialText(paymentMaterial)).contains("实付 259 元"))
        assertTrue(ok(restarted.getMaterialText(offerMaterial)).contains("进阶班 259 元，回放 90 天"))
        assertTrue(second.sourceAvailable)
        val third = ok(restarted.getPurchase(sameQuote.purchaseId))
        assertEquals(listOf(Anchor(offerMaterial, null, "回放 90 天")), third.evidence)
        assertTrue(third.sourceAvailable)
    }
}
