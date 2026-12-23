package com.emptor.engine.api

import com.emptor.engine.group.GroupEditJournal
import com.emptor.engine.group.GroupEditOutcome
import com.emptor.engine.group.GroupEditService
import com.emptor.engine.group.GroupRecord
import com.emptor.engine.group.GroupStore
import com.emptor.engine.group.GroupingPlan
import com.emptor.engine.group.MaterialGrouper
import com.emptor.engine.group.PlannedGroup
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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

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

    @Test
    fun `撤销后旧报价组号不复用_重启再建组与自动分配都避开旧键`() = runBlocking {
        val root = tmp.newFolder("engine-reuse-undo")
        val api = buildApi(root)
        val sid = ok(api.createSession("P0-01 撤销后组号"))
        submitText(api, sid, page("023"))
        submitText(api, sid, page("024"))
        val ids = ok(api.getMaterials(sid)).sortedBy { it.seq }.map { it.materialId }
        legacyMerge(root, sid, ids)

        val advancedGroup = ok(api.createGroup(sid, listOf(ids[1]), "进阶班"))
        assertEquals("g_0002", advancedGroup.groupKey)
        val oldOffer = ok(api.confirmOffer(sid, advancedGroup.groupKey, advancedDraft(ids[1])))
        ok(api.undoLastGroupChange(sid))
        assertTrue(ok(api.listOffers(sid)).isEmpty())

        // 重启后建基础班组：仍被旧报价的 g_0002 不能发给新组。
        val restarted = buildApi(root)
        val baseGroup = ok(restarted.createGroup(sid, listOf(ids[0]), "基础班"))
        assertTrue("新组不能复用仍被旧报价引用的 g_0002：${baseGroup.groupKey}", baseGroup.groupKey != "g_0002")
        assertEquals("g_0003", baseGroup.groupKey)
        assertTrue(ok(restarted.listOffers(sid)).isEmpty())

        // 旧报价不是删掉而是原样保留；只是它引用的组已经不 active，不能再当 live。
        val state = JSONObject(File(root, "journey/state.json").readText(Charsets.UTF_8))
        val offerRows = state.getJSONArray("offers")
        val oldRow = (0 until offerRows.length()).map { offerRows.getJSONObject(it) }
            .single { it.getString("offer_id") == oldOffer.offerId }
        assertEquals("g_0002", oldRow.getString("group_key"))
        assertTrue("旧报价快照必须保留，不能靠删历史修", oldRow.getBoolean("current"))
        assertEquals("E_OFFER_CHANGED", (restarted.getDecision(sid, oldOffer.offerId, oldOffer.version) as EngineResult.Err).code)

        val baseOffer = ok(restarted.confirmOffer(sid, baseGroup.groupKey, baseDraft(ids[0])))
        assertEquals(listOf(baseOffer.offerId), ok(restarted.listOffers(sid)).map { it.offerId })

        await(restarted, ok(restarted.retryAnalysis(sid)))
        assertTrue("重算后不得出现 g_0002 的归属", ok(restarted.getMaterials(sid)).none { it.groupKey == "g_0002" })
        assertTrue(ok(restarted.listOffers(sid)).none { it.offerId == oldOffer.offerId })

        // 新加入一份不同商品，规则分配必须另起新键；历史里的 g_0002 仍要绕开。
        submitText(restarted, sid, page("007"))
        val afterNew = ok(restarted.getMaterials(sid))
        assertTrue("自动分配不能领取仍被旧报价引用的 g_0002", afterNew.none { it.groupKey == "g_0002" })
        assertTrue("新商品应分到避开历史键的新组 g_0004", afterNew.any { it.groupKey == "g_0004" })
        assertTrue(ok(restarted.listOffers(sid)).none { it.offerId == oldOffer.offerId })
    }

    @Test
    fun `人工拆组边界经重算重启与新增同档材料仍保留`() = runBlocking {
        val root = tmp.newFolder("engine-manual-boundary")
        val api = buildApi(root)
        val sid = ok(api.createSession("P0-02 人工拆组边界"))
        submitText(api, sid, page("002"))
        submitText(api, sid, page("003"))
        val ids = ok(api.getMaterials(sid)).sortedBy { it.seq }.map { it.materialId }
        val old = storedMaterial(root, sid, ids[1]).productKey
        assertEquals(old, storedMaterial(root, sid, ids[0]).productKey)

        val split = ok(api.createGroup(sid, listOf(ids[0]), "separate"))
        assertTrue(old != split.groupKey)
        await(api, ok(api.retryAnalysis(sid)))
        assertEquals("重算不得把 003 拉进人工组", old, storedMaterial(root, sid, ids[1]).productKey)
        assertEquals(split.groupKey, storedMaterial(root, sid, ids[0]).productKey)

        // 模拟重启（模型仍失败回退规则）再算一次：人工边界和 AUTO 归属都不变。
        val restarted = buildApi(root)
        await(restarted, ok(restarted.retryAnalysis(sid)))
        assertEquals(old, storedMaterial(root, sid, ids[1]).productKey)
        assertEquals(split.groupKey, storedMaterial(root, sid, ids[0]).productKey)
        assertEquals(SOURCE_MANUAL, storedMaterial(root, sid, ids[0]).productKeySource)
        assertEquals(SOURCE_AUTO, storedMaterial(root, sid, ids[1]).productKeySource)

        // 真正新加入的同档材料 004：接着 003 回到原 AUTO 组，不被人组吸走，也不丢。
        submitText(restarted, sid, page("004"))
        val after = ok(restarted.getMaterials(sid)).associateBy { it.materialId }
        val newId = after.keys.first { it != ids[0] && it != ids[1] }
        assertEquals(old, after.getValue(ids[1]).groupKey)
        assertEquals(old, after.getValue(newId).groupKey)
        assertEquals(split.groupKey, after.getValue(ids[0]).groupKey)
        assertEquals(setOf(old, split.groupKey), ok(restarted.listGroups(sid)).map { it.groupKey }.toSet())
    }

    @Test
    fun `材料索引损坏让建组失败_回滚组表与撤销记录且回滚失败可见`() {
        val root = tmp.newFolder("engine-index-broken")
        val store = MaterialStore(root) { true }
        val sid = "ses_review_regression"
        val first = store.stageText(sid, "com.test", "基础班 199 元", "USER_PASTE")
        val second = store.stageText(sid, "com.test", "进阶班 259 元，回放 90 天", "USER_PASTE")
        val groups = GroupStore(root)
        val journal = GroupEditJournal(root)
        val seeded = GroupEditService(store, groups, journal).createGroup(sid, listOf(first.materialId), "已有组")
        val beforeGroups = groups.load(sid)
        val beforeRecord = journal.load(sid)
        val beforeIndex = File(root, "index.json").readText(Charsets.UTF_8)

        // 不是 afterStep 直接抛错：模拟组表写完后材料索引真的变成坏 JSON，正常提交路径要撞上它。
        val service = GroupEditService(store, groups, journal) {
            if (it == "groups") File(root, "index.json").writeText("broken")
        }
        val result = runCatching { service.createGroup(sid, listOf(second.materialId), "失败组") }

        val failure = result.exceptionOrNull()
        assertTrue("材料索引损坏时不能返回 changed=true：$result", result.isFailure)
        assertTrue("回滚失败也必须可见：${failure?.message}", failure?.message.orEmpty().contains("回滚"))
        assertTrue("回滚失败的原始错误应留在 suppressed", failure?.suppressed?.isNotEmpty() == true)
        assertEquals("组表要回到操作前", beforeGroups, groups.load(sid))
        assertEquals("上一次撤销记录不能被覆盖或清空", beforeRecord, journal.load(sid))
        assertTrue(groups.load(sid).none { it.groupKey == "g_0002" })

        File(root, "index.json").writeText(beforeIndex, Charsets.UTF_8)
        val rows = store.bySession(sid).associateBy { it.materialId }
        assertEquals(seeded.groupKey, rows.getValue(first.materialId).productKey)
        assertNull("失败的材料不能只写一半归属", rows.getValue(second.materialId).productKey)
        assertEquals(SOURCE_AUTO, rows.getValue(second.materialId).productKeySource)
    }

    @Test
    fun `撤销写盘失败后撤销记录保留_重试可成功`() {
        val root = tmp.newFolder("engine-undo-failure")
        val store = MaterialStore(root) { true }
        val sid = "ses_undo_retry"
        val material = store.stageText(sid, "com.test", "待拆材料", "USER_PASTE")
        val groups = GroupStore(root)
        val journal = GroupEditJournal(root)
        val created = GroupEditService(store, groups, journal).createGroup(sid, listOf(material.materialId), "新建组")
        val groupsBefore = groups.load(sid)

        var tripped = false
        val failing = GroupEditService(store, groups, journal) { step ->
            if (step == "journal" && !tripped) {
                tripped = true
                throw IOException("模拟撤销写盘失败")
            }
        }
        val failed = runCatching { failing.undoLastGroupChange(sid) }
        assertTrue(failed.isFailure)
        assertEquals("撤销失败后组表保持原样", groupsBefore, groups.load(sid))
        assertEquals("撤销记录必须还在，供重试", created.groupKey, journal.load(sid)?.createdGroupKey)
        assertEquals(created.groupKey, store.bySession(sid).single().productKey)
        assertEquals(SOURCE_MANUAL, store.bySession(sid).single().productKeySource)

        GroupEditService(store, groups, journal).undoLastGroupChange(sid)
        assertTrue(groups.load(sid).isEmpty())
        assertNull(journal.load(sid))
        val restored = store.bySession(sid).single()
        assertNull(restored.productKey)
        assertEquals(SOURCE_AUTO, restored.productKeySource)
    }

    @Test
    fun `同会话并发建组串行落盘_组号唯一且成员不丢`() {
        val root = tmp.newFolder("engine-concurrent-edit")
        val store = MaterialStore(root) { true }
        val sid = "ses_concurrent"
        val ids = (1..6).map { i -> store.stageText(sid, "com.test", "并发材料 $i", "USER_PASTE").materialId }
        val groups = GroupStore(root)
        val journal = GroupEditJournal(root)
        val service = GroupEditService(store, groups, journal) { Thread.sleep(3) }
        val pool = Executors.newFixedThreadPool(ids.size)
        val start = CountDownLatch(1)
        val outcomes = ids.mapIndexed { i, id ->
            pool.submit<GroupEditOutcome> {
                start.await()
                service.createGroup(sid, listOf(id), "并发组 $i")
            }
        }
        start.countDown()
        try {
            val created = outcomes.map { it.get(30, TimeUnit.SECONDS) }
            val keys = created.map { it.groupKey.orEmpty() }
            assertTrue("每个并发建组都必须得到非空组号", keys.all { it.isNotBlank() })
            assertEquals("并发建组不得撞号", ids.size, keys.toSet().size)
            assertEquals("每个并发组都要落盘", ids.size, groups.load(sid).size)
            val rows = store.bySession(sid).associateBy { it.materialId }
            assertTrue(rows.values.all { it.productKeySource == SOURCE_MANUAL })
            assertEquals(keys.toSet(), rows.values.mapNotNull { it.productKey }.toSet())
            assertEquals("每个材料各自一组，不能丢成员", ids.size, rows.values.groupBy { it.productKey }.size)

            // 最后一条完整记录可撤销：只撤回最后一组，其余组和成员不受影响。
            service.undoLastGroupChange(sid)
            assertEquals(ids.size - 1, groups.load(sid).size)
            assertEquals(1, store.bySession(sid).count { it.productKey == null })
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun `中间页缺档位不看前页而看整组事实_商家区服变体也拆开`() = runBlocking {
        // 档位变体：023 基础班 → 无档位详情页 → 024 进阶班。首尾不能因为中间页没写档位就同组。
        val rootA = tmp.newFolder("engine-neutral-tier")
        val apiA = buildApi(rootA)
        val sidA = ok(apiA.createSession("中间页缺档位"))
        submitText(apiA, sidA, page("023"))
        submitText(apiA, sidA, "周末写作课\n清溪学堂\n周末开课\n课程详情\n共8节")
        submitText(apiA, sidA, page("024"))
        val keysA = ok(apiA.getMaterials(sidA)).sortedBy { it.seq }
            .map { storedMaterial(rootA, sidA, it.materialId).productKey }
        assertTrue("keys=$keysA", keysA.first() != null && keysA.last() != null && keysA.first() != keysA.last())

        // 同档续组能力仍在：紧接着的 003（进阶班 / 清溪学堂）跟 024 同组。
        submitText(apiA, sidA, page("003"))
        val afterA = ok(apiA.getMaterials(sidA)).sortedBy { it.seq }
            .map { storedMaterial(rootA, sidA, it.materialId).productKey }
        assertEquals(keysA.last(), afterA.last())
        assertTrue("同档 003 应接在 024 的组里", afterA.count { it == keysA.last() } >= 2)

        // 商家变体：002 清溪学堂 → 无商家页 → 017 松林夜校（同档同标题）。
        val rootB = tmp.newFolder("engine-neutral-merchant")
        val apiB = buildApi(rootB)
        val sidB = ok(apiB.createSession("中间页缺商家"))
        submitText(apiB, sidB, page("002"))
        submitText(apiB, sidB, "周末写作进阶班\n课程详情\n周六直播 · 共 8 节\n课程答疑每周一次")
        submitText(apiB, sidB, page("017"))
        val keysB = ok(apiB.getMaterials(sidB)).sortedBy { it.seq }
            .map { storedMaterial(rootB, sidB, it.materialId).productKey }
        assertTrue(
            "merchant neutral keys=$keysB",
            keysB.first() != null && keysB.last() != null && keysB.first() != keysB.last(),
        )

        // 区服变体：010 星湾一区 → 无区服页 → 020 山海二区（同档同商家）。
        val rootC = tmp.newFolder("engine-neutral-region")
        val apiC = buildApi(rootC)
        val sidC = ok(apiC.createSession("中间页缺区服"))
        submitText(apiC, sidC, page("010"))
        submitText(apiC, sidC, "星河点券\n星河直充\n充值说明\n到账时间\n常见问题")
        submitText(apiC, sidC, page("020"))
        val keysC = ok(apiC.getMaterials(sidC)).sortedBy { it.seq }
            .map { storedMaterial(rootC, sidC, it.materialId).productKey }
        assertTrue(
            "region neutral keys=$keysC",
            keysC.first() != null && keysC.last() != null && keysC.first() != keysC.last(),
        )
    }

    @Test
    fun `用户迁空的旧组经规则重算与重启仍保留_撤销恢复旧报价`() = runBlocking {
        val root = tmp.newFolder("engine-empty-group-rule")
        val api = buildApi(root)
        val sid = ok(api.createSession("迁空旧组"))
        submitText(api, sid, page("023"))
        val id = ok(api.getMaterials(sid)).single().materialId
        val oldKey = storedMaterial(root, sid, id).productKey!!
        val oldOffer = ok(api.confirmOffer(sid, oldKey, baseDraft(id)))
        val moved = ok(api.createGroup(sid, listOf(id), "new"))
        assertTrue(ok(api.listGroups(sid)).any { it.groupKey == oldKey && it.materialCount == 0 })

        await(api, ok(api.retryAnalysis(sid)))
        var groups = ok(api.listGroups(sid))
        assertTrue("规则重算后旧空组必须还在：$groups", groups.any { it.groupKey == oldKey && it.materialCount == 0 })
        assertTrue(groups.any { it.groupKey == moved.groupKey && it.materialCount == 1 })
        assertTrue("空组旧报价不得回到 live", ok(api.listOffers(sid)).isEmpty())
        assertEquals(
            "E_OFFER_CHANGED",
            (api.savePurchase(sid, PurchaseDraft("empty-group-old-offer", oldOffer.offerId, oldOffer.version, 19900)) as EngineResult.Err).code,
        )

        val restarted = buildApi(root)
        assertTrue(ok(restarted.listGroups(sid)).any { it.groupKey == oldKey && it.materialCount == 0 })
        await(restarted, ok(restarted.retryAnalysis(sid)))
        groups = ok(restarted.listGroups(sid))
        assertTrue("重启再算后旧空组仍在：$groups", groups.any { it.groupKey == oldKey && it.materialCount == 0 })
        assertTrue(ok(restarted.listOffers(sid)).isEmpty())

        ok(restarted.undoLastGroupChange(sid))
        groups = ok(restarted.listGroups(sid))
        assertEquals(1, groups.size)
        assertEquals(oldKey, groups.single().groupKey)
        assertEquals(1, groups.single().materialCount)
        assertTrue("撤销恢复材料后旧 current 报价重新生效", ok(restarted.listOffers(sid)).any { it.offerId == oldOffer.offerId })
    }

    @Test
    fun `用户迁空组在模型归组路径也保留_临时自动空组仍会清理`() = runBlocking {
        val root = tmp.newFolder("engine-empty-group-model")
        val api = buildApi(root)
        val sid = ok(api.createSession("迁空旧组-模型"))
        submitText(api, sid, page("023"))
        val id = ok(api.getMaterials(sid)).single().materialId
        val oldKey = storedMaterial(root, sid, id).productKey!!
        ok(api.confirmOffer(sid, oldKey, baseDraft(id)))
        val moved = ok(api.createGroup(sid, listOf(id), "new"))

        // 模型路径：plan 只提到那份 MANUAL 材料（会被滤掉），仍走 applyPlan 的收尾。
        val grouper = ProductGrouper(MaterialStore(root) { true }, GroupStore(root))
        grouper.applyPlan(sid, GroupingPlan(listOf(PlannedGroup("new", listOf(id))), emptySet(), 0))
        assertTrue(
            "模型归组后旧空组必须保留",
            ok(api.listGroups(sid)).any { it.groupKey == oldKey && it.materialCount == 0 },
        )
        assertTrue(ok(api.listGroups(sid)).any { it.groupKey == moved.groupKey && it.materialCount == 1 })

        val restarted = buildApi(root)
        assertTrue(ok(restarted.listGroups(sid)).any { it.groupKey == oldKey && it.materialCount == 0 })
        ok(restarted.undoLastGroupChange(sid))
        assertEquals(oldKey, ok(restarted.listGroups(sid)).single().groupKey)

        // 区分：没有人工保留标记的临时空 AUTO 组，重算仍要清掉。
        val groups = GroupStore(root)
        groups.save(sid, groups.load(sid) + GroupRecord("g_0099", "临时自动空组", source = GroupRecord.SOURCE_AUTO))
        await(api, ok(api.retryAnalysis(sid)))
        assertTrue(ok(api.listGroups(sid)).none { it.groupKey == "g_0099" })
    }
}
