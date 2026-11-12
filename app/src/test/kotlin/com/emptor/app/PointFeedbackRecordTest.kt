package com.emptor.app

import com.emptor.app.data.PointFeedbackRecord
import org.junit.Assert.assertEquals
import org.junit.Test

/** S13 行为记录的 JSON 行必须能原样读回：维度 dim 是画像唯一依赖的字段，不能丢。 */
class PointFeedbackRecordTest {

    @Test
    fun `json line round trips every field`() {
        val record = PointFeedbackRecord(
            eventId = "ev_1",
            sessionId = "ses_20261111_a1",
            targetId = "cp_0002",
            targetKind = "CONFIRM_POINT",
            dim = "MONEY",
            action = "SKIPPED",
            at = 1_763_000_000_000L,
        )
        assertEquals(record, PointFeedbackRecord.fromJsonLine(record.toJsonLine()))
    }

    @Test
    fun `quotes and newlines inside values survive`() {
        val record = PointFeedbackRecord(
            eventId = "ev \"2\"",
            sessionId = "ses\n3",
            targetId = "cp_0003",
            targetKind = "CONFIRM_POINT",
            dim = "BASIS",
            action = "FALSE_POSITIVE",
            at = 1L,
        )
        val back = PointFeedbackRecord.fromJsonLine(record.toJsonLine())
        assertEquals("ev \"2\"", back.eventId)
        assertEquals("ses\n3", back.sessionId)
        assertEquals("FALSE_POSITIVE", back.action)
    }
}
