package com.emptor.engine.compare

import com.emptor.engine.api.SummaryState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SummaryBuilderTest {

    private fun point(id: Int, severity: Int = 2, status: String = "PENDING") = ConfirmedPoint(
        pointId = "cp_%04d".format(id),
        sessionId = "ses_20261111_a1",
        title = "第 $id 条",
        dim = "COND",
        risk = "USAGE",
        severity = severity,
        suggestion = "问一下第 $id 件事？",
        status = status,
        anchors = listOf(DraftAnchor("mt_0001", null, "原文")),
    )

    @Test
    fun `一条都没有时是 EMPTY`() {
        val summary = SummaryBuilder.build("ses_20261111_a1", emptyList())
        assertEquals(SummaryState.EMPTY, summary.state)
        assertEquals(0, summary.unconfirmedCount)
        assertTrue(summary.items.isEmpty())
    }

    @Test
    fun `十条以内全给且不折叠`() {
        val summary = SummaryBuilder.build("ses_20261111_a1", (1..10).map { point(it) })
        assertEquals(SummaryState.READY, summary.state)
        assertEquals(10, summary.unconfirmedCount)
        assertEquals(10, summary.items.size)
        assertFalse(summary.hasMore)
    }

    @Test
    fun `超过十条只给前三条并标 has_more`() {
        val summary = SummaryBuilder.build("ses_20261111_a1", (1..12).map { point(it) })
        assertEquals(12, summary.unconfirmedCount)
        assertEquals(3, summary.items.size)
        assertTrue(summary.hasMore)
    }

    @Test
    fun `只数 PENDING，其余状态不进未确认数`() {
        val points = listOf(
            point(1),
            point(2, status = "CONFIRMED"),
            point(3, status = "SKIPPED"),
            point(4, status = "FALSE_POSITIVE"),
        )
        val summary = SummaryBuilder.build("ses_20261111_a1", points)
        assertEquals(1, summary.unconfirmedCount)
        assertEquals(listOf("cp_0001"), summary.items.map { it.pointId })
    }

    @Test
    fun `首屏按 severity 降序`() {
        val points = listOf(point(1, severity = 1), point(2, severity = 3), point(3, severity = 2))
        val summary = SummaryBuilder.build("ses_20261111_a1", points)
        assertEquals(listOf(3, 2, 1), summary.items.map { it.severity })
    }
}