package com.emptor.engine.api

import com.emptor.engine.group.GroupEditJournal
import com.emptor.engine.group.GroupEditService
import com.emptor.engine.group.GroupRecord
import com.emptor.engine.group.GroupStore
import com.emptor.engine.group.MaterialGrouper
import com.emptor.engine.group.ProductGrouper
import com.emptor.engine.pipeline.Pipeline
import com.emptor.engine.store.EngineFailure
import com.emptor.engine.store.ErrorCode
import com.emptor.engine.store.MaterialStore
import com.emptor.engine.store.SOURCE_AUTO
import com.emptor.engine.store.SOURCE_MANUAL
import com.emptor.engine.view.Fixtures
import com.emptor.engine.view.ViewBuilder
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

/**
 * 2026-12-23 v3.0 复测 P0-03：人工拆组、撤销、重启/重算保留，以及旧空组与既有报价的边界。
 *
 * 自动归组现在已经能把 023/024 分开；这里故意把两者写回旧的 g_0001 误合并状态，
 * 再从旧状态人工拆开——这正是 C 复测时用户遇到的入口。
 */
class V3ManualGroupTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun page(id: String): String =
        File(Fixtures.repoRoot, "collect/evaluation/pages/$id.txt").readText(Charsets.UTF_8)

    private fun buildApi(root: File): EngineApiImpl {
        val store = MaterialStore(root) { true }
        val rule = ProductGrouper(store, GroupStore(root))
        val primary = object : MaterialGrouper {
            override suspend fun reassign(sessionId: String): com.emptor.engine.group.GroupAssignment =
                throw IllegalStateException("模型服务返回 HTTP 402")
        }
        val pipeline = Pipeline(
            viewBuilder = ViewBuilder(root),
            materialsOf = { store.bySession(it) },
            reportDir = root,
            grouper = primary,
            fallbackGrouper = rule,
            grouperIsModel = true,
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
        await(api, ok(api.submitMaterials(sessionId, listOf(SubmitItem(kind = "TEXT", text = text, trigger = "USER_PASTE")))))
    }

    private fun baseDraft(materialId: String) = OfferDraft(
        selectedSpec = "基础班",
        deliveryKind = "COURSE",
        title = "周末写作课",
        merchant = "清溪学堂",
        payableMinor = 19900,
        currency = "CNY",
        comparisonKey = "网课|8节|回放期限",
        sources = listOf(Anchor(materialId, null, "基础班 199 元")),
    )

    private fun advancedDraft(materialId: String) = OfferDraft(
        selectedSpec = "进阶班",
        deliveryKind = "COURSE",
        title = "周末写作课",
        merchant = "清溪学堂",
        validity = "回放 90 天",
        payableMinor = 25900,
        currency = "CNY",
        comparisonKey = "网课|8节|回放期限",
        sources = listOf(Anchor(materialId, null, "进阶班 259 元，回放 90 天")),
    )

    /** 明确构造旧版错误状态：把 023、024 两份材料都写成同一个 AUTO 组 g_0001。 */
    private fun legacyMerge(root: File, sessionId: String, ids: List<String>) {
        val store = MaterialStore(root) { true }
        store.setProductGroups(sessionId, ids.associateWith { "g_0001" }, SOURCE_AUTO)
        GroupStore(root).save(
            sessionId,
            listOf(GroupRecord("g_0001", "周末写作课", createdAt = 1L, source = GroupRecord.SOURCE_AUTO)),
        )
    }

    private fun storedMaterial(root: File, sessionId: String, id: String) =
        MaterialStore(root) { true }.bySession(sessionId).first { it.materialId == id }

    @Test
    fun `误合并后人工拆组_重启重算保留_撤销恢复原归属且不制造无来源对照`() = runBlocking {
        val root = tmp.newFolder("engine-manual")
        val api = buildApi(root)
        val sid = ok(api.createSession("P0-03 人工拆组"))
        submitText(api, sid, page("023"))
        submitText(api, sid, page("024"))
        val before = ok(api.getMaterials(sid)).sortedBy { it.seq }
        assertEquals(2, before.size)
        val baseId = before[0].materialId
        val advId = before[1].materialId
        legacyMerge(root, sid, listOf(baseId, advId))
        assertEquals(1, ok(api.listGroups(sid)).size)

        // 误合并期间已经有一份基础班 current 报价：拆组不能把它或订单快照改掉。
        val existingBase = ok(api.confirmOffer(sid, "g_0001", baseDraft(baseId)))
        assertTrue(existingBase.current)

        val created = ok(api.createGroup(sid, listOf(advId), "周末写作课 · 进阶班"))
        assertEquals("g_0002", created.groupKey)
        assertEquals(1, created.materialCount)
        assertEquals("周末写作课 · 进阶班", created.title)
        assertEquals("g_0002", storedMaterial(root, sid, advId).productKey)
        assertEquals(SOURCE_MANUAL, storedMaterial(root, sid, advId).productKeySource)
        assertEquals("g_0001", storedMaterial(root, sid, baseId).productKey)
        assertEquals(SOURCE_AUTO, storedMaterial(root, sid, baseId).productKeySource)

        // 顺序无关的重复提交：已经在同一 MANUAL 组且成员完全一致，不再建第二个组。
        val repeat = ok(api.createGroup(sid, listOf(advId), "换个名字重试"))
        assertEquals("g_0002", repeat.groupKey)
        val groupsAfterSplit = ok(api.listGroups(sid))
        assertEquals(2, groupsAfterSplit.size)
        assertEquals(1, groupsAfterSplit.first { it.groupKey == "g_0001" }.materialCount)
        assertEquals(1, groupsAfterSplit.first { it.groupKey == "g_0002" }.materialCount)

        val advanced = ok(api.confirmOffer(sid, "g_0002", advancedDraft(advId)))
        val bothOffers = ok(api.listOffers(sid))
        assertEquals(2, bothOffers.size)
        assertEquals(setOf("g_0001", "g_0002"), bothOffers.map { it.groupKey }.toSet())
        assertTrue(bothOffers.all { it.current })
        val diff = ok(api.getDecision(sid, advanced.offerId, advanced.version))
        assertTrue("拆开后必须能对照两档", diff.items.any { it.kind == "DIFFERENCE" })

        val purchase = ok(
            api.savePurchase(
                sid,
                PurchaseDraft(
                    requestId = "req_manual_group_purchase",
                    offerId = advanced.offerId,
                    offerVersion = advanced.version,
                    paidMinor = 25900,
                    currency = "CNY",
                    evidence = listOf(Anchor(advId, null, "已选：进阶班")),
                ),
            ),
        )
        val outcome = ok(
            api.appendOutcome(
                purchase.purchaseId,
                OutcomeDraft(commitment = "回放 90 天", actualResult = "待核对", status = "PENDING"),
            ),
        )

        // 重新分析（模型失败回退规则）两次，人工拆组必须保留。
        await(api, ok(api.retryAnalysis(sid)))
        await(api, ok(api.retryAnalysis(sid)))
        assertEquals("g_0001", storedMaterial(root, sid, baseId).productKey)
        assertEquals("g_0002", storedMaterial(root, sid, advId).productKey)
        assertEquals(SOURCE_MANUAL, storedMaterial(root, sid, advId).productKeySource)
        assertEquals("g_0001", ok(api.listOffers(sid)).first { it.groupKey == "g_0001" }.groupKey)
        assertEquals(existingBase.offerId, ok(api.listOffers(sid)).first { it.groupKey == "g_0001" }.offerId)
        assertEquals(advanced.offerId, ok(api.listOffers(sid)).first { it.groupKey == "g_0002" }.offerId)
        assertEquals(purchase.offerSnapshot, ok(api.getPurchase(purchase.purchaseId)).offerSnapshot)

        // 模拟重启：新引擎实例仍能看到人工组，且仍可撤销（撤销记录已落盘）。
        val restarted = buildApi(root)
        assertEquals(2, ok(restarted.listGroups(sid)).size)
        await(restarted, ok(restarted.retryAnalysis(sid)))
        assertEquals("g_0002", storedMaterial(root, sid, advId).productKey)
        assertEquals(2, ok(restarted.listOffers(sid)).size)

        val undoneGroups = ok(restarted.undoLastGroupChange(sid))
        assertEquals(1, undoneGroups.size)
        assertEquals("g_0001", undoneGroups.single().groupKey)
        assertEquals(2, undoneGroups.single().materialCount)
        assertEquals("g_0001", storedMaterial(root, sid, baseId).productKey)
        assertEquals("g_0001", storedMaterial(root, sid, advId).productKey)
        assertEquals(SOURCE_AUTO, storedMaterial(root, sid, advId).productKeySource)

        // g_0002 已无材料：它的 current 报价记录还在 state 里，但不再出现在 listOffers / 对照中。
        val liveOffers = ok(restarted.listOffers(sid))
        assertEquals(listOf(existingBase.offerId), liveOffers.map { it.offerId })
        val state = JSONObject(File(root, "journey/state.json").readText(Charsets.UTF_8))
        val offerRows = state.getJSONArray("offers")
        assertTrue((0 until offerRows.length()).any {
            val row = offerRows.getJSONObject(it)
            row.getString("offer_id") == advanced.offerId && row.getBoolean("current")
        })
        val baseDecision = ok(restarted.getDecision(sid, existingBase.offerId, existingBase.version))
        assertTrue("空组旧报价不能再参与差异对照", baseDecision.items.none { it.kind == "DIFFERENCE" })
        val oldAdvOffer = restarted.getDecision(sid, advanced.offerId, advanced.version)
        assertEquals("E_OFFER_CHANGED", (oldAdvOffer as EngineResult.Err).code)

        // 订单快照、履约记录和原报价记录保持不变，仍可按 purchaseId 回查。
        val kept = ok(restarted.getPurchase(purchase.purchaseId))
        assertEquals(purchase.offerSnapshot, kept.offerSnapshot)
        assertEquals(outcome, ok(restarted.listOutcomes(purchase.purchaseId)).single())
        assertTrue(kept.sourceAvailable)

        // 撤销本身不产生新撤销记录；连续调用应明确报没有可撤销操作。
        val again = restarted.undoLastGroupChange(sid)
        assertEquals("E_NOT_FOUND", (again as EngineResult.Err).code)
    }

    @Test
    fun `拆走原组全部材料后旧空组保留展示但不允许确认或参与对照`() = runBlocking {
        val root = tmp.newFolder("engine-empty-old")
        val api = buildApi(root)
        val sid = ok(api.createSession("旧空组"))
        submitText(api, sid, page("023"))
        submitText(api, sid, page("024"))
        val mats = ok(api.getMaterials(sid)).sortedBy { it.seq }
        legacyMerge(root, sid, mats.map { it.materialId })
        val oldOffer = ok(api.confirmOffer(sid, "g_0001", baseDraft(mats[0].materialId)))

        val created = ok(api.createGroup(sid, listOf(mats[1].materialId, mats[0].materialId), "新的合组"))
        assertEquals("g_0002", created.groupKey)
        assertEquals(2, created.materialCount)
        val groups = ok(api.listGroups(sid))
        assertEquals(2, groups.size)
        assertEquals(0, groups.first { it.groupKey == "g_0001" }.materialCount)
        assertEquals(2, groups.first { it.groupKey == "g_0002" }.materialCount)

        // 旧组无材料：listOffers 不把它当 current；不能给空组确认新报价；不能拿旧报价做无来源对照。
        assertTrue(ok(api.listOffers(sid)).isEmpty())
        assertEquals("E_OFFER_CHANGED", (api.getDecision(sid, oldOffer.offerId, oldOffer.version) as EngineResult.Err).code)
        assertEquals("E_NOT_FOUND", (api.confirmOffer(sid, "g_0001", baseDraft(mats[0].materialId)) as EngineResult.Err).code)

        val newOffer = ok(api.confirmOffer(sid, "g_0002", advancedDraft(mats[1].materialId)))
        assertEquals(listOf(newOffer.offerId), ok(api.listOffers(sid)).map { it.offerId })
        val newDecision = ok(api.getDecision(sid, newOffer.offerId, newOffer.version))
        assertTrue(newDecision.items.none { it.kind == "DIFFERENCE" })

        // 撤销后 g_0001 恢复 2 份材料，旧报价重新可用；g_0002 的新报价变为无来源历史。
        ok(api.undoLastGroupChange(sid))
        assertEquals(2, ok(api.listGroups(sid)).single().materialCount)
        assertEquals(listOf(oldOffer.offerId), ok(api.listOffers(sid)).map { it.offerId })
        assertEquals("E_OFFER_CHANGED", (api.getDecision(sid, newOffer.offerId, newOffer.version) as EngineResult.Err).code)
        val oldDecision = ok(api.getDecision(sid, oldOffer.offerId, oldOffer.version))
        assertTrue(oldDecision.items.none { it.kind == "DIFFERENCE" })
    }

    @Test
    fun `跨会话与无效目标在写入前拒绝_重复改归属不覆盖撤销记录`() = runBlocking {
        val root = tmp.newFolder("engine-validation")
        val api = buildApi(root)
        val aSid = ok(api.createSession("A"))
        val bSid = ok(api.createSession("B"))
        // 这里直接 staged，不经自动归组，专门测「未归类材料」建组与校验失败不落盘。
        val store = MaterialStore(root) { true }
        val aMats = listOf("023", "024").map {
            store.stageText(aSid, "com.emptor.app", page(it), "USER_PASTE").materialId
        }
        val bMat = store.stageText(bSid, "com.emptor.app", page("001"), "USER_PASTE").materialId

        assertEquals("E_NOT_FOUND", (api.createGroup(aSid, listOf(aMats[0], bMat)) as EngineResult.Err).code)
        assertEquals("E_NOT_FOUND", (api.setMaterialGroup(aSid, listOf(aMats[0]), "g_9999") as EngineResult.Err).code)
        assertTrue(ok(api.getMaterials(aSid)).all { it.groupKey == null })
        assertEquals("E_NOT_FOUND", (api.undoLastGroupChange(aSid) as EngineResult.Err).code)
        assertEquals("E_INVALID_ACTION", (api.createGroup(aSid, emptyList()) as EngineResult.Err).code)

        val created = ok(api.createGroup(aSid, listOf(aMats[1], aMats[0]), "两个一起"))
        val again = ok(api.createGroup(aSid, listOf(aMats[0], aMats[1]), "另一标题"))
        assertEquals(created.groupKey, again.groupKey)
        assertEquals(1, ok(api.listGroups(aSid)).size)

        // 先撤销刚才的建组，再验证重复的 setMaterialGroup 不覆盖撤销记录。
        ok(api.undoLastGroupChange(aSid))
        val g1 = ok(api.createGroup(aSid, listOf(aMats[0]), "A0"))
        val g2 = ok(api.createGroup(aSid, listOf(aMats[1]), "A1"))
        ok(api.setMaterialGroup(aSid, listOf(aMats[0]), g2.groupKey))
        ok(api.setMaterialGroup(aSid, listOf(aMats[0]), g2.groupKey))
        val restored = ok(api.undoLastGroupChange(aSid))
        assertEquals(g1.groupKey, storedMaterial(root, aSid, aMats[0]).productKey)
        assertEquals(SOURCE_MANUAL, storedMaterial(root, aSid, aMats[0]).productKeySource)
        assertEquals(g2.groupKey, storedMaterial(root, aSid, aMats[1]).productKey)
        assertTrue(restored.any { it.groupKey == g1.groupKey })
        assertEquals("E_NOT_FOUND", (api.undoLastGroupChange(aSid) as EngineResult.Err).code)
    }

    @Test
    fun `部分写入失败回滚_组表材料与撤销记录不留半状态`() {
        for (failAt in listOf("materials", "journal")) {
            val root = tmp.newFolder("engine-rollback-$failAt")
            val store = MaterialStore(root) { true }
            val groups = GroupStore(root)
            val journal = GroupEditJournal(root)
            val sid = "ses_rollback_$failAt"
            val m1 = store.stageText(sid, "com.test", "基础班 199 元", "USER_PASTE").materialId
            val m2 = store.stageText(sid, "com.test", "进阶班 259 元，回放 90 天", "USER_PASTE").materialId
            val failing = GroupEditService(store, groups, journal) { step ->
                if (step == failAt) throw IOException("模拟磁盘写入失败：$step")
            }

            var thrown = false
            try {
                failing.createGroup(sid, listOf(m1, m2), "失败的新组")
            } catch (e: IOException) {
                thrown = true
                assertTrue(e.message.orEmpty().contains(failAt))
            }
            assertTrue("应在 $failAt 步骤注入失败", thrown)
            assertTrue("组表不能留下新组", groups.load(sid).isEmpty())
            val rows = store.bySession(sid).associateBy { it.materialId }
            assertEquals(null, rows.getValue(m1).productKey)
            assertEquals(SOURCE_AUTO, rows.getValue(m1).productKeySource)
            assertEquals(null, rows.getValue(m2).productKey)
            assertNull("失败不能留下撤销记录", journal.load(sid))

            // 同一份存储随后正常建组仍应成功，证明只是原子回滚而不是把文件写坏。
            val service = GroupEditService(store, groups, journal)
            val created = service.createGroup(sid, listOf(m1, m2), "成功组")
            assertEquals("g_0001", created.groupKey)
            assertEquals(2, store.bySession(sid).count { it.productKey == "g_0001" && it.productKeySource == SOURCE_MANUAL })
        }
    }
}
