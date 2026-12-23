package com.emptor.engine.api

import com.emptor.engine.group.GroupStore
import com.emptor.engine.group.MaterialGrouper
import com.emptor.engine.group.ProductGrouper
import com.emptor.engine.pipeline.Pipeline
import com.emptor.engine.store.MaterialStore
import com.emptor.engine.view.Fixtures
import com.emptor.engine.view.ViewBuilder
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 2026-12-23 v3.0 复测 P0-02：材料集合与归属不变时，重算/重建引擎不能漂移组 ID，
 * 相同报价草稿不能冒出第二个 current 报价，已登记订单快照也不能被重写。
 *
 * 主用例故意让模型归组每次都抛错，走 C 复测时 HTTP 402 的真实回退路径（RULE_FALLBACK）。
 */
class V3GroupingStabilityTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun page(id: String): String =
        File(Fixtures.repoRoot, "collect/evaluation/pages/$id.txt").readText(Charsets.UTF_8)

    /** 模型服务 402 时：AiGrouper 抛错 → Pipeline 退到 ProductGrouper。 */
    private fun buildApi(root: File, failModelGrouper: Boolean): EngineApiImpl {
        val store = MaterialStore(root) { true }
        val rule = ProductGrouper(store, GroupStore(root))
        val primary = if (failModelGrouper) object : MaterialGrouper {
            override suspend fun reassign(sessionId: String): com.emptor.engine.group.GroupAssignment =
                throw IllegalStateException("模型服务返回 HTTP 402")
        } else {
            null
        }
        val pipeline = Pipeline(
            viewBuilder = ViewBuilder(root),
            materialsOf = { store.bySession(it) },
            reportDir = root,
            grouper = primary,
            fallbackGrouper = rule,
            grouperIsModel = primary != null,
        )
        return EngineApiImpl(root, { null }, pipeline = pipeline, materialStore = store)
    }

    private fun <T> ok(result: EngineResult<T>): T = when (result) {
        is EngineResult.Ok -> result.data
        is EngineResult.Err -> throw AssertionError("期望成功，实际 ${result.code}：${result.message}")
    }

    private suspend fun await(api: EngineApiImpl, jobId: String): JobStatus {
        var status = ok(api.getJobStatus(jobId))
        withTimeout(10_000) {
            while (status.state == JobState.QUEUED || status.state == JobState.RUNNING) {
                delay(10)
                status = ok(api.getJobStatus(jobId))
            }
        }
        assertEquals(status.error, JobState.DONE, status.state)
        return status
    }

    private suspend fun submitText(api: EngineApiImpl, sessionId: String, text: String) {
        val job = ok(api.submitMaterials(sessionId, listOf(SubmitItem(kind = "TEXT", text = text, trigger = "USER_PASTE"))))
        await(api, job)
    }

    private fun advancedDraft(materialId: String) = OfferDraft(
        selectedSpec = "进阶班",
        deliveryKind = "COURSE",
        title = "周末写作进阶班",
        merchant = "清溪学堂",
        validity = "回放 90 天",
        payableMinor = 25900,
        currency = "CNY",
        comparisonKey = "网课|8节|回放期限",
        sources = listOf(Anchor(materialId, null, "进阶班 259 元，回放 90 天")),
    )

    private fun baseDraft(materialId: String) = OfferDraft(
        selectedSpec = "基础班",
        deliveryKind = "COURSE",
        title = "周末写作基础班",
        merchant = "清溪学堂",
        payableMinor = 19900,
        currency = "CNY",
        comparisonKey = "网课|8节|回放期限",
        sources = listOf(Anchor(materialId, null, "基础班 199 元")),
    )

    private data class Snapshot(
        val materialId: String,
        val materialGroup: String?,
        val groupKey: String,
        val offerId: String,
        val version: Int,
        val current: Boolean,
        val offerCount: Int,
    )

    private fun snapshot(api: EngineApiImpl, sessionId: String): Snapshot {
        val material = ok(api.getMaterials(sessionId)).single()
        val group = ok(api.listGroups(sessionId)).first { it.groupKey != GroupStore.UNGROUPED }
        val offers = ok(api.listOffers(sessionId))
        val offer = offers.single()
        return Snapshot(
            materialId = material.materialId,
            materialGroup = material.groupKey,
            groupKey = group.groupKey,
            offerId = offer.offerId,
            version = offer.version,
            current = offer.current,
            offerCount = offers.size,
        )
    }

    @Test
    fun `连续重算两次并重建引擎后组键、报价和订单快照不变`() = runBlocking {
        val root = tmp.newFolder("engine")
        val api = buildApi(root, failModelGrouper = true)
        val sid = ok(api.createSession("P0-02 重算稳定"))
        submitText(api, sid, page("002"))

        val initialMaterial = ok(api.getMaterials(sid)).single()
        val initialGroup = ok(api.listGroups(sid)).single()
        assertEquals("g_0001", initialGroup.groupKey)
        assertEquals(initialGroup.groupKey, initialMaterial.groupKey)

        val offer = ok(api.confirmOffer(sid, initialGroup.groupKey, advancedDraft(initialMaterial.materialId)))
        assertEquals(1, offer.version)
        assertTrue(offer.current)
        val purchase = ok(
            api.savePurchase(
                sid,
                PurchaseDraft(
                    requestId = "req_p0_02_before_retry",
                    offerId = offer.offerId,
                    offerVersion = offer.version,
                    paidMinor = 25900,
                    currency = "CNY",
                    note = "重算前登记",
                ),
            ),
        )
        val before = snapshot(api, sid)
        assertEquals(offer.offerId, before.offerId)
        assertEquals(1, before.version)

        suspend fun assertStillStable(engine: EngineApiImpl, label: String) {
            val now = snapshot(engine, sid)
            assertEquals("$label：材料号", before.materialId, now.materialId)
            assertEquals("$label：材料归属", before.materialGroup, now.materialGroup)
            assertEquals("$label：组 ID", "g_0001", now.groupKey)
            assertEquals("$label：报价 ID", before.offerId, now.offerId)
            assertEquals("$label：报价版本", 1, now.version)
            assertTrue("$label：current 标记", now.current)
            assertEquals("$label：current 报价只能一份", 1, now.offerCount)
            val again = ok(engine.confirmOffer(sid, now.groupKey, advancedDraft(before.materialId)))
            assertEquals("$label：同草稿复用同一报价", before.offerId, again.offerId)
            assertEquals("$label：同草稿不升版本", 1, again.version)
            assertTrue("$label：同草稿仍 current", again.current)
            assertEquals("$label：仍只有一份 current", 1, ok(engine.listOffers(sid)).size)
            val kept = ok(engine.getPurchase(purchase.purchaseId))
            assertEquals("$label：订单原文快照", purchase.offerSnapshot, kept.offerSnapshot)
            assertEquals("$label：订单凭据", purchase.evidence, kept.evidence)
            assertEquals("$label：订单请求号", purchase.requestId, kept.requestId)
            assertTrue("$label：来源仍可追溯", kept.sourceAvailable)
        }

        await(api, ok(api.retryAnalysis(sid)))
        assertStillStable(api, "第 1 次重算")

        await(api, ok(api.retryAnalysis(sid)))
        assertStillStable(api, "第 2 次重算")

        val rebuilt = buildApi(root, failModelGrouper = true)
        await(rebuilt, ok(rebuilt.retryAnalysis(sid)))
        assertStillStable(rebuilt, "重建引擎后重算")

        // 加入真正不同的基础班，必须得到第二个组、第二份并列 current 报价，且旧组/旧订单不动。
        submitText(rebuilt, sid, page("001"))
        val groups = ok(rebuilt.listGroups(sid))
        assertEquals(2, groups.size)
        assertEquals("g_0001", groups.first { it.title == "周末写作进阶班" }.groupKey)
        val base = groups.first { it.title == "周末写作基础班" }
        assertEquals("g_0002", base.groupKey)
        val baseMaterial = ok(rebuilt.getMaterials(sid)).first { it.groupKey == base.groupKey }
        val baseOffer = ok(rebuilt.confirmOffer(sid, base.groupKey, baseDraft(baseMaterial.materialId)))
        assertEquals(1, baseOffer.version)
        val both = ok(rebuilt.listOffers(sid))
        assertEquals(2, both.size)
        assertEquals(setOf(initialGroup.groupKey, base.groupKey), both.map { it.groupKey }.toSet())
        assertTrue(both.all { it.current })
        assertEquals(before.offerId, both.first { it.groupKey == initialGroup.groupKey }.offerId)
        assertEquals(purchase.offerSnapshot, ok(rebuilt.getPurchase(purchase.purchaseId)).offerSnapshot)
    }

    @Test
    fun `纯规则离线路径重算也复用原组键`() = runBlocking {
        val root = tmp.newFolder("engine-rule")
        val api = buildApi(root, failModelGrouper = false)
        val sid = ok(api.createSession("P0-02 规则"))
        submitText(api, sid, page("002"))
        val first = ok(api.listGroups(sid)).single()
        assertEquals("g_0001", first.groupKey)
        await(api, ok(api.retryAnalysis(sid)))
        val second = ok(api.listGroups(sid)).single()
        assertEquals("g_0001", second.groupKey)
        assertEquals(first.materialCount, second.materialCount)
        assertEquals(first.title, second.title)
    }

    @Test
    fun `P0-01 001到004形成两档独立报价且基础班不继承九十天期限`() = runBlocking {
        val root = tmp.newFolder("engine-t1")
        val api = buildApi(root, failModelGrouper = true)
        val sid = ok(api.createSession("T1 双档"))

        // 按真实使用顺序逐页送：001 基础班 → 002 进阶班 → 003 结算 → 004 开通。
        for (id in listOf("001", "002", "003", "004")) submitText(api, sid, page(id))

        val order = listOf("001", "002", "003", "004")
        val mats = ok(api.getMaterials(sid)).sortedBy { it.seq }
        assertEquals(order.size, mats.size)
        val texts = mats.associate { it.materialId to ok(api.getMaterialText(it.materialId)) }
        assertEquals(
            listOf("周末写作基础班", "周末写作进阶班", "周末写作进阶班", "周末写作进阶班"),
            mats.map { it.title },
        )
        for ((i, id) in order.withIndex()) {
            assertTrue("$id 原文应留在材料里", texts.getValue(mats[i].materialId).contains("周末写作"))
        }
        val baseMat = mats[0]
        val advancedMats = mats.drop(1)
        val baseGroupKey = requireNotNull(baseMat.groupKey)
        val advancedGroupKey = requireNotNull(advancedMats.first().groupKey)
        assertNotEquals(baseGroupKey, advancedGroupKey)
        assertTrue(advancedMats.all { it.groupKey == advancedGroupKey })

        val groups = ok(api.listGroups(sid))
        assertEquals(2, groups.size)
        assertEquals("周末写作基础班", groups.first { it.groupKey == baseGroupKey }.title)
        assertEquals("周末写作进阶班", groups.first { it.groupKey == advancedGroupKey }.title)
        assertEquals(1, groups.first { it.groupKey == baseGroupKey }.materialCount)
        assertEquals(3, groups.first { it.groupKey == advancedGroupKey }.materialCount)

        // 引文必须来自实际材料：基础班只引 001；进阶班 90 天只引 002，003 引应付金额。
        val baseOfferDraft = baseDraft(baseMat.materialId)
        val advancedOfferDraft = OfferDraft(
            selectedSpec = "进阶班",
            deliveryKind = "COURSE",
            title = "周末写作进阶班",
            merchant = "清溪学堂",
            validity = "回放 90 天",
            payableMinor = 25900,
            currency = "CNY",
            comparisonKey = "网课|8节|回放期限",
            sources = listOf(
                Anchor(advancedMats[0].materialId, null, "进阶班 259 元，回放 90 天"),
                Anchor(advancedMats[1].materialId, null, "应付 259 元"),
            ),
        )
        for (anchor in baseOfferDraft.sources + advancedOfferDraft.sources) {
            assertTrue("引文 ${anchor.quote} 必须逐字存在于 ${anchor.materialId}",
                texts.getValue(anchor.materialId).contains(anchor.quote))
        }
        assertFalse("001 原文没有 90 天期限", texts.getValue(baseMat.materialId).contains("90 天"))

        val baseOffer = ok(api.confirmOffer(sid, baseGroupKey, baseOfferDraft))
        val advancedOffer = ok(api.confirmOffer(sid, advancedGroupKey, advancedOfferDraft))
        assertEquals("基础班", baseOffer.selectedSpec)
        assertNull("基础班未写回放期限，不能继承进阶班", baseOffer.validity)
        assertEquals("进阶班", advancedOffer.selectedSpec)
        assertEquals("回放 90 天", advancedOffer.validity)
        assertEquals(setOf(advancedMats[0].materialId, advancedMats[1].materialId),
            advancedOffer.sources.map { it.materialId }.toSet())
        assertTrue("基础班与进阶班都要是 current",
            ok(api.listOffers(sid)).let { offers -> offers.size == 2 && offers.all { it.current } })
        assertEquals(setOf(baseGroupKey, advancedGroupKey), ok(api.listOffers(sid)).map { it.groupKey }.toSet())

        // 实际开通 30 天：登记已购、追加履约，并保留可回查的材料定位。
        val purchase = ok(
            api.savePurchase(
                sid,
                PurchaseDraft(
                    requestId = "req_t1_advanced_purchase",
                    offerId = advancedOffer.offerId,
                    offerVersion = advancedOffer.version,
                    paidMinor = 25900,
                    currency = "CNY",
                    purchasedAt = 1_797_920_000_000L,
                    sourceOrderNo = "订单-259",
                    evidence = listOf(Anchor(advancedMats[1].materialId, null, "应付 259 元")),
                ),
            ),
        )
        val actualQuote = "实际开通回放 30 天"
        val outcome = ok(
            api.appendOutcome(
                purchase.purchaseId,
                OutcomeDraft(
                    commitment = "回放 90 天",
                    actualResult = actualQuote,
                    status = "DIFFERENT",
                    provenance = "OBSERVED",
                    evidence = listOf(
                        Anchor(advancedMats[0].materialId, null, "回放 90 天"),
                        Anchor(advancedMats[2].materialId, null, actualQuote),
                    ),
                ),
            ),
        )
        assertTrue(texts.getValue(advancedMats[2].materialId).contains(actualQuote))
        assertEquals("回放 90 天", outcome.commitment)
        assertEquals(actualQuote, outcome.actualResult)
        assertTrue(outcome.evidence.any { it.materialId == advancedMats[2].materialId && it.quote == actualQuote })
        assertEquals("回放 90 天", ok(api.getPurchase(purchase.purchaseId)).offerSnapshot.validity)
        assertFalse(texts.getValue(baseMat.materialId).contains(actualQuote))

        // 同组合法修改仍生成新版本；旧版本保留为 current=false，基础班报价不受影响。
        val revised = ok(
            api.confirmOffer(
                sid,
                advancedGroupKey,
                advancedOfferDraft.copy(payableMinor = 24900, sources = listOf(advancedOfferDraft.sources.first())),
            ),
        )
        assertEquals(advancedOffer.offerId, revised.offerId)
        assertEquals(2, revised.version)
        assertTrue(revised.current)
        val afterRevision = ok(api.listOffers(sid))
        assertEquals(2, afterRevision.size)
        assertEquals(1, afterRevision.first { it.groupKey == baseGroupKey }.version)
        assertEquals(2, afterRevision.first { it.groupKey == advancedGroupKey }.version)
        assertEquals(advancedOffer, ok(api.getPurchase(purchase.purchaseId)).offerSnapshot)

        val savedState = JSONObject(File(root, "journey/state.json").readText(Charsets.UTF_8))
        val offerRows = savedState.getJSONArray("offers")
        val advancedHistory = (0 until offerRows.length()).map { offerRows.getJSONObject(it) }
            .filter { it.getString("group_key") == advancedGroupKey }
            .sortedBy { it.getInt("version") }
        assertEquals(listOf(1 to false, 2 to true), advancedHistory.map { it.getInt("version") to it.getBoolean("current") })
    }
}
