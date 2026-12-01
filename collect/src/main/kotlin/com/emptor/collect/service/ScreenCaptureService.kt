package com.emptor.collect.service

import android.content.ContentResolver
import com.emptor.collect.capture.CaptureBundle
import com.emptor.collect.capture.CaptureBundleWriter
import com.emptor.collect.capture.CaptureException
import com.emptor.collect.capture.CaptureNode
import com.emptor.collect.capture.CaptureSource
import com.emptor.collect.capture.CaptureTree
import com.emptor.collect.capture.SystemScreenshot
import com.emptor.collect.capture.Trigger
import com.emptor.collect.capture.requireSessionId
import java.io.InputStream

/**
 * C-side capture gate. The host applies D's session changes and screen-read commands.
 * Call the file-writing method from the capture worker.
 */
class ScreenCaptureService(private val writer: CaptureBundleWriter) {
    class ReadWindow internal constructor(internal val sessionId: String, internal val trigger: Trigger)
    class SingleCapture internal constructor(internal val sessionId: String)

    private var sessionId: String? = null
    private var activeRead: ReadWindow? = null
    private var activeSingleCapture: SingleCapture? = null

    val screenReadEnabled: Boolean
        @Synchronized get() = activeRead != null

    @Synchronized
    fun onSessionChanged(sessionId: String?) {
        val next = sessionId?.let(::requireSessionId)
        if (this.sessionId != next) {
            this.sessionId = next
            activeRead = null
            activeSingleCapture = null
        }
    }

    @Synchronized
    fun start(sessionId: String, trigger: Trigger = Trigger.USER_CAPTURE): ReadWindow {
        require(trigger == Trigger.USER_CAPTURE || trigger == Trigger.AUTO_OBSERVE)
        if (sessionId != this.sessionId) {
            throw CaptureException("E_SESSION_MISSING", "读屏需要 D 的当前会话")
        }
        return ReadWindow(sessionId, trigger).also { activeRead = it }
    }

    @Synchronized
    fun stop() {
        activeRead = null
        activeSingleCapture = null
    }

    /** A single image request does not enable or replace continuous screen reading. */
    @Synchronized
    fun beginSingleCapture(sessionId: String): SingleCapture {
        if (sessionId != this.sessionId) {
            throw CaptureException("E_SESSION_MISSING", "抓屏需要 D 的当前会话")
        }
        return SingleCapture(sessionId).also { activeSingleCapture = it }
    }

    @Synchronized
    fun isSingleCaptureActive(request: SingleCapture): Boolean = request === activeSingleCapture

    @Synchronized
    fun cancelSingleCapture(request: SingleCapture) {
        if (request === activeSingleCapture) activeSingleCapture = null
    }

    /** Call on a worker. A completed, cancelled or superseded request cannot publish again. */
    @Synchronized
    fun saveSingleCapture(request: SingleCapture, screenshot: CapturedScreen): CaptureBundle? {
        if (request !== activeSingleCapture) return null
        activeSingleCapture = null
        val source = CaptureSource(request.sessionId, screenshot.sourceApp, screenshot.capturedAt)
        return writer.writeImage(source, "image/png", Trigger.USER_CAPTURE) { screenshot.pngBytes.inputStream() }
    }

    fun onTreeCaptured(
        window: ReadWindow,
        sourceApp: String,
        capturedAt: Long,
        root: CaptureNode,
        openScreenshot: (() -> InputStream)? = null,
    ): CaptureBundle? = onTreeCaptured(window, sourceApp, capturedAt, CaptureTree(root), openScreenshot)

    @Synchronized
    fun onTreeCaptured(
        window: ReadWindow,
        sourceApp: String,
        capturedAt: Long,
        tree: CaptureTree,
        openScreenshot: (() -> InputStream)? = null,
    ): CaptureBundle? {
        if (window !== activeRead) return null
        return writer.writeTree(CaptureSource(window.sessionId, sourceApp, capturedAt), tree, window.trigger, openScreenshot)
    }

    @Synchronized
    fun onScreenshotCaptured(window: ReadWindow, resolver: ContentResolver, screenshot: SystemScreenshot): CaptureBundle? {
        if (window !== activeRead) return null
        val source = CaptureSource(window.sessionId, screenshot.sourceApp, screenshot.addedAt)
        return writer.writeImage(source, resolver, screenshot.uri, Trigger.USER_CAPTURE)
    }
}
