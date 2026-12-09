package com.emptor.app.capture

import com.emptor.collect.service.CaptureFrame

/** Deduplicate equal adjacent trees, not a short human-readable preview. */
internal fun isDistinctSnapshot(previous: CaptureFrame?, next: CaptureFrame): Boolean =
    previous == null || previous.tree != next.tree

/** Page counts describe received snapshots, never the number of screens the user browsed. */
data class CapturePageProgress(val captured: Int, val written: Int, val failed: Int) {
    val pending: Int get() = (captured - written - failed).coerceAtLeast(0)
}

/** A late callback can resume only the original manual session and target, never automatic reads. */
internal fun matchesManualRead(
    requestedSession: String?, requestedTarget: String, automatic: Boolean,
    activeSession: String?, activeTarget: String?, hasWindow: Boolean,
): Boolean = !automatic && hasWindow && activeSession != null &&
    requestedSession == activeSession && requestedTarget == activeTarget
