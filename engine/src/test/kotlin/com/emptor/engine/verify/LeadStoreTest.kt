package com.emptor.engine.verify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * LeadStore 的落盘行为：损坏当空、每轮覆盖、和 confirm_points.json 同目录。
 *
 * 这三点都出过事（P82 评审）：损坏文件曾让整轮查证抛异常、旧实现是追加不是覆盖、
 * 路径曾是 `leads/<session>.leads.json` 导致按会话清理时漏文件。
 */
class LeadStoreTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun lead(seq: Int, statement: String) = UnverifiedLead(
        leadId = UnverifiedLead.id(seq),
        sessionId = SESSION,
        verifyRunId = "vr_1",
        kind = UnverifiedLead.KIND_SPEC,
        hard = UnverifiedLead.SOFT,
        reason = "QUOTE_MISS",
        claimedType = "ABSENCE",
        statement = statement,
        impact = "USAGE",
        refs = listOf(LeadRef(materialId = "mt_0001", quote = "不存在的句子")),
        detail = "「不存在的句子」不在 mt_0001 的原文里",
        createdAt = 1_700_000_000_000L,
    )

    private fun store() = LeadStore(tmp.root)

    @Test
    fun `损坏的 leads 文件当空处理，不让整轮查证失败`() {
        val dir = File(tmp.root, SESSION).apply { mkdirs() }
        File(dir, "leads.json").writeText("{ 这不是 JSON", Charsets.UTF_8)

        assertTrue(store().load(SESSION).isEmpty())
    }

    @Test
    fun `每轮覆盖，不是追加`() {
        store().save(SESSION, "vr_1", listOf(lead(1, "第一轮")))
        store().save(SESSION, "vr_2", listOf(lead(1, "第二轮")))

        val loaded = store().load(SESSION)
        assertEquals(1, loaded.size)
        assertEquals("第二轮", loaded.single().statement)
        assertEquals("vr_2", loaded.single().verifyRunId)
    }

    @Test
    fun `和 confirm_points 落在同一个会话目录，按会话清理不会漏`() {
        store().save(SESSION, "vr_1", listOf(lead(1, "一份")))

        assertTrue(File(tmp.root, "$SESSION/leads.json").isFile)
        assertFalse(File(tmp.root, "leads/$SESSION.leads.json").isFile)
    }

    private companion object {
        const val SESSION = "ses_20261207_lead"
    }
}