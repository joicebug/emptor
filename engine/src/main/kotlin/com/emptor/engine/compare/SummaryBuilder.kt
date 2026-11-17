package com.emptor.engine.compare

import com.emptor.engine.api.SessionSummary
import com.emptor.engine.api.SummaryItem
import com.emptor.engine.api.SummaryState

/**
 * 把确认点折成首屏要的 `SessionSummary`（`contracts/schemas/session_summary.schema.json`）。
 *
 * 三条口径写在契约里，这里只是照做：
 * 1. `unconfirmed_count` **只数 `PENDING`**——已确认、已跳过、判错、已补充都不算「还没问」。
 * 2. 只有 `PENDING > 10` 才折叠（`items` 取前 3 条，`has_more=true`）；10 条以内全给，`has_more=false`。
 * 3. 一条都没有时 `state=EMPTY`，不是「加载中」——加载态由 A 自己的界面状态机表达。
 */
object SummaryBuilder {

    /** 超过这个数才折叠。 */
    const val COLLAPSE_OVER = 10

    /** 折叠时首屏只给前几条。 */
    const val COLLAPSED_ITEMS = 3

    fun build(sessionId: String, points: List<ConfirmedPoint>): SessionSummary {
        val pending = points
            .filter { it.status == ConfirmPointsStore.STATUS_PENDING }
            .sortedWith(
                compareByDescending<ConfirmedPoint> { it.severity }
                    .thenBy { ConfirmRules.DIMS.indexOf(it.dim).let { i -> if (i < 0) ConfirmRules.DIMS.size else i } },
            )

        if (pending.isEmpty()) {
            return SessionSummary(
                sessionId = sessionId,
                state = SummaryState.EMPTY,
                unconfirmedCount = 0,
                hasMore = false,
                items = emptyList(),
            )
        }

        val collapsed = pending.size > COLLAPSE_OVER
        val shown = if (collapsed) pending.take(COLLAPSED_ITEMS) else pending
        return SessionSummary(
            sessionId = sessionId,
            state = SummaryState.READY,
            unconfirmedCount = pending.size,
            hasMore = collapsed,
            items = shown.map {
                SummaryItem(
                    pointId = it.pointId,
                    title = it.title,
                    risk = it.risk,
                    severity = it.severity,
                    suggestion = it.suggestion,
                )
            },
        )
    }
}
