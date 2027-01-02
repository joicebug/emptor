package com.emptor.collect.service

import com.emptor.collect.capture.CaptureTree

data class CaptureFrame(val tree: CaptureTree, val capturedAt: Long, val summary: String)

/** Active descriptor only. Reconnection requires a fresh start. */
data class DesiredRead(val sessionId: String?, val target: String, val automatic: Boolean)

/** Implement on the host Application to connect the service to its session and material flow. */
interface CaptureServiceHost {
    var captureService: CaptureService?
    val autoCapture: AutoCaptureOptions

    /** D's current session. Null keeps automatic reads disabled until the host binds a session. */
    val captureSessionId: String? get() = null

    /** Current host state only. */
    val desiredRead: DesiredRead? get() = null

    /** Called after start succeeds. */
    fun onReadStarted(desired: DesiredRead) {}

    /** Called when the read ends on purpose (user stop, timeout, session change), including a rebuild. */
    fun onReadCleared() {}

    fun captureLabel(target: String): String = target

    /** 跨应用「随身核对微胶囊」：返回当前会话待核摘要与一键可复制问法，无待问项返回 null。 */
    fun captureChecklistPrompt(sessionId: String): Pair<String, String>? = null

    /** Legacy signature. A disconnect always ends the round. */
    fun onCaptureStopped(reason: String?, recover: Boolean = false)
    fun onManualFrame(frame: CaptureFrame?)
    fun onAutomaticCapturePaused()

    /** Check [stillActive] before writing on a worker. The foreground window may have changed. */
    fun onAutomaticFrame(target: AutoTarget, frame: CaptureFrame, fingerprint: String, stillActive: () -> Boolean)
}
