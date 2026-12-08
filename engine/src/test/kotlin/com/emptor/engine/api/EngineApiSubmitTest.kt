package com.emptor.engine.api

import com.emptor.engine.group.GroupStore
import com.emptor.engine.group.ProductGrouper
import com.emptor.engine.store.MaterialStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 送料去重的用户可见结果（审查 C02 / 风险 R06）。
 *
 * 两条都要成立，缺一条就是骗人：
 * 1. 重复提交要说清「已存在」，而不是静默吞掉或报成失败；
 * 2. 已经分析过的材料**不能**因为重复提交再跑一遍模型——那是重复计费，不是「更保险」。
 */
class EngineApiSubmitTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val root: File get() = tmp.root
    private val api: EngineApiImpl by lazy { EngineApiImpl(root, uriReader = { null }) }

    @Test
    fun `同一段文字提交两次：第二次报已存在，也不重跑`() = runBlocking {
        val sessionId = ok(api.createSession("重复"))
        val item = SubmitItem(kind = "TEXT", text = "同一段话，重复提交", trigger = "USER_PASTE")

        val first = await(ok(api.submitMaterials(sessionId, listOf(item))))
        assertEquals(JobState.DONE, first.state)
        assertEquals(emptyList<String>(), first.duplicates)

        val second = await(ok(api.submitMaterials(sessionId, listOf(item))))

        assertEquals(JobState.DONE, second.state)
        assertEquals(listOf("mt_0001"), second.duplicates)
        // 重复不是「没分析」：skipped 里不该出现这条，否则 A 会提示「1 条没处理」
        assertTrue(second.skipped.none { it.materialId == "mt_0001" })
        // 索引里仍然只有一份：没有因为重复提交多出材料
        assertEquals(1, MaterialStore(root).bySession(sessionId).size)
    }

    @Test
    fun `同一批里混合新旧：只报重复的那份`() = runBlocking {
        val sessionId = ok(api.createSession("混合"))
        val old = SubmitItem(kind = "TEXT", text = "第一份", trigger = "USER_PASTE")
        await(ok(api.submitMaterials(sessionId, listOf(old))))

        val mixed = await(
            ok(
                api.submitMaterials(
                    sessionId,
                    listOf(old, SubmitItem(kind = "TEXT", text = "第二份", trigger = "USER_PASTE")),
                ),
            ),
        )

        assertEquals(listOf("mt_0001"), mixed.duplicates)
        assertEquals(2, MaterialStore(root).bySession(sessionId).size)
    }

    @Test
    fun `带 groupKey 的补充材料直接落组，来源记 MANUAL`() = runBlocking {
        val sessionId = twoProducts()
        val groupKey = ok(api.listGroups(sessionId)).first { it.groupKey != "UNGROUPED" }.groupKey

        val job = await(
            ok(
                api.submitMaterials(
                    sessionId,
                    listOf(
                        SubmitItem(
                            kind = "TEXT",
                            text = "卖家回复：原价 100",
                            trigger = "USER_PASTE",
                            provenance = "SHARED",
                            groupKey = groupKey,
                        ),
                    ),
                ),
            ),
        )
        assertEquals(JobState.DONE, job.state)

        val material = MaterialStore(root).bySession(sessionId)
            .filter { it.productKey == groupKey && it.rawPath.endsWith(".txt") }
            .maxByOrNull { it.seq }!!
        assertEquals(groupKey, material.productKey)
        assertEquals("MANUAL", material.productKeySource)

        // 手动归属不被后续归组覆盖（ProductGrouper 只重算 AUTO 材料）。
        ProductGrouper(MaterialStore(root) { true }, GroupStore(root)).assign(sessionId)
        val after = MaterialStore(root).bySession(sessionId).first { it.materialId == material.materialId }
        assertEquals(groupKey, after.productKey)
        assertEquals("MANUAL", after.productKeySource)
    }

    @Test
    fun `groupKey 不存在时在建任务前报 NOT_FOUND`() = runBlocking {
        val sessionId = ok(api.createSession("未知组"))

        val error = api.submitMaterials(
            sessionId,
            listOf(SubmitItem(kind = "TEXT", text = "原价 100", groupKey = "g_missing")),
        )

        assertEquals("E_NOT_FOUND", (error as EngineResult.Err).code)
        assertEquals(0, MaterialStore(root).bySession(sessionId).size)
    }

    @Test
    fun `空字符串 groupKey 报 INVALID_ACTION`() = runBlocking {
        val sessionId = ok(api.createSession("空组"))

        val error = api.submitMaterials(
            sessionId,
            listOf(SubmitItem(kind = "TEXT", text = "原价 100", groupKey = " ")),
        )

        assertEquals("E_INVALID_ACTION", (error as EngineResult.Err).code)
    }

    private fun twoProducts(): String {
        val sessionId = ok(api.createSession("补料归属"))
        val store = MaterialStore(root) { true }
        store.stageText(sessionId, "com.test", "联想 R7000 2024", "USER_PASTE")
        store.stageText(sessionId, "com.test", "戴尔 灵越 2025", "USER_PASTE")
        ProductGrouper(store, GroupStore(root)).assign(sessionId)
        return sessionId
    }

    private suspend fun await(jobId: String): JobStatus {
        var status: JobStatus? = null
        withTimeout(5_000) {
            do {
                status = ok(api.getJobStatus(jobId))
                if (status!!.state in listOf(JobState.QUEUED, JobState.RUNNING)) delay(20)
            } while (status!!.state in listOf(JobState.QUEUED, JobState.RUNNING))
        }
        return status!!
    }

    private fun <T> ok(result: EngineResult<T>): T = when (result) {
        is EngineResult.Ok -> result.data
        is EngineResult.Err -> throw AssertionError("期望成功，实际 ${result.code}：${result.message}")
    }
}