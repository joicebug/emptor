package com.emptor.collect.service

import com.emptor.collect.capture.CaptureTree

data class CaptureFrame(val tree: CaptureTree, val capturedAt: Long, val summary: String)

/**
 * The read the host wants to keep running across a service rebuild.
 *
 * Android can destroy and rebind an accessibility service at any time (a `uiautomator dump`,
 * a permission dialog or a foreground-app switch is enough). Without this the service comes back
 * idle and the user sees "读屏已停止" right after starting it. The host writes this only after a
 * successful start and clears it when the user stops on purpose.
 */
data class DesiredRead(val sessionId: String?, val target: String, val automatic: Boolean)

/** Implement on the host Application to connect the service to its session and material flow. */
interface CaptureServiceHost {
    var captureService: CaptureService?
    val autoCapture: AutoCaptureOptions

    /** D's current session. Null keeps automatic reads disabled until the host binds a session. */
    val captureSessionId: String? get() = null

    /** What should be resumed when the system rebuilds the service; null means stay idle. */
    val desiredRead: DesiredRead? get() = null

    /**
     * Called after [CaptureService.begin] succeeded, so the host remembers the read it should
     * resume if Android rebuilds the service (a `uiautomator dump` alone is enough to do that).
     */
    fun onReadStarted(desired: DesiredRead) {}

    /** Called when the read ends on purpose (user stop, timeout, session change), not on a rebuild. */
    fun onReadCleared() {}

    fun captureLabel(target: String): String = target

    /**
     * @param recover true only when the service was torn down by the system and is expected back;
     * the host should keep the user's intent and resume instead of showing "已停止".
     */
    fun onCaptureStopped(reason: String?, recover: Boolean = false)
    fun onManualFrame(frame: CaptureFrame?)
    fun onAutomaticCapturePaused()

    /** Check [stillActive] before writing on a worker. The foreground window may have changed. */
    fun onAutomaticFrame(target: AutoTarget, frame: CaptureFrame, fingerprint: String, stillActive: () -> Boolean)
}
