package com.emptor.engine.api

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