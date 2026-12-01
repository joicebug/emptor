package com.emptor.collect.service

import com.emptor.collect.capture.CaptureTree

data class CaptureFrame(val tree: CaptureTree, val capturedAt: Long, val summary: String)

/** Implement on the host Application to connect the service to its session and material flow. */
interface CaptureServiceHost {
    var captureService: CaptureService?
    val autoCapture: AutoCaptureOptions

    /** D's current session. Null keeps automatic reads disabled until the host binds a session. */
    val captureSessionId: String? get() = null

    fun captureLabel(target: String): String = target
    fun onCaptureStopped(reason: String?)
    fun onManualFrame(frame: CaptureFrame?)
    fun onAutomaticCapturePaused()

    /** Check [stillActive] before writing on a worker. The foreground window may have changed. */
    fun onAutomaticFrame(target: AutoTarget, frame: CaptureFrame, fingerprint: String, stillActive: () -> Boolean)
}
