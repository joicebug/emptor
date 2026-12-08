package com.emptor.collect.service

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.util.Log
import android.view.Display
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityWindowInfo
import androidx.annotation.RequiresApi
import com.emptor.collect.capture.CaptureException
import com.emptor.collect.capture.MAX_CAPTURE_FILE_BYTES
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executor

internal data class ScreenshotViewport(val bounds: Rect, val display: Rect? = null)

/** Keeps screenshot pixels in the same coordinate space as the tree passed to the writer. */
internal class ReadPageScreenshot(
    private val service: CaptureService,
    private val worker: Executor,
    private val handler: Handler,
) {
    @Suppress("DEPRECATION")
    fun viewport(windowId: Int, screen: Rect): ScreenshotViewport? {
        if (Build.VERSION.SDK_INT < 30 || screen.isEmpty) return null
        val windows = service.windows
        try {
            val window = windows.firstOrNull { it.id == windowId && it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
                ?: return null
            if (!window.isActive || !window.isFocused || window.isInPictureInPictureMode) return null
            val bounds = Rect().also(window::getBoundsInScreen)
            if (bounds.isEmpty || !screen.contains(bounds)) return null
            if (Build.VERSION.SDK_INT >= 34) return ScreenshotViewport(bounds)

            // API 30–33 supply display pixels. Keep only the unobstructed app area outside system bars.
            val insets = service.getSystemService(WindowManager::class.java).maximumWindowMetrics.windowInsets
                .getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            val safe = Rect(screen.left + insets.left, screen.top + insets.top,
                screen.right - insets.right, screen.bottom - insets.bottom)
            if (!bounds.intersect(safe)) return null
            val covered = windows.any { other ->
                other.id != windowId && other.layer > window.layer &&
                    Rect.intersects(bounds, Rect().also(other::getBoundsInScreen))
            }
            return if (covered) null else ScreenshotViewport(bounds, screen)
        } finally {
            windows.forEach(AccessibilityWindowInfo::recycle)
        }
    }

    /** On the main thread. Call complete once even if the system callback is delayed or rejected. */
    @RequiresApi(30)
    fun capture(windowId: Int, viewport: ScreenshotViewport, isCurrent: () -> Boolean, complete: (ByteArray?) -> Unit) {
        var finished = false
        lateinit var timeout: Runnable
        fun finish(png: ByteArray?) {
            if (finished) return
            finished = true
            handler.removeCallbacks(timeout)
            complete(png?.takeIf { isCurrent() })
        }
        timeout = Runnable { finish(null) }
        handler.postDelayed(timeout, 2_000L)
        if (!isCurrent()) {
            finish(null)
            return
        }
        val callback = object : AccessibilityService.TakeScreenshotCallback {
            override fun onSuccess(screenshot: AccessibilityService.ScreenshotResult) {
                if (finished || !isCurrent()) {
                    screenshot.hardwareBuffer.close()
                    finish(null)
                    return
                }
                try {
                    worker.execute {
                        val png = runCatching { encodeScreenshotPng(screenshot, viewport) }
                            .onFailure { Log.d("EmptorCap", "Read screenshot could not be encoded: ${it.message}") }
                            .getOrNull()
                        handler.post { finish(png) }
                    }
                } catch (_: RuntimeException) {
                    screenshot.hardwareBuffer.close()
                    finish(null)
                }
            }

            override fun onFailure(errorCode: Int) {
                Log.d("EmptorCap", "Read screenshot rejected by the system ($errorCode)")
                finish(null)
            }
        }
        try {
            if (Build.VERSION.SDK_INT >= 34) service.takeScreenshotOfWindow(windowId, service.mainExecutor, callback)
            else service.takeScreenshot(Display.DEFAULT_DISPLAY, service.mainExecutor, callback)
        } catch (_: RuntimeException) {
            finish(null)
        }
    }
}

@RequiresApi(30)
internal fun encodeScreenshotPng(
    screenshot: AccessibilityService.ScreenshotResult,
    viewport: ScreenshotViewport? = null,
    isActive: () -> Boolean = { true },
): ByteArray = screenshot.hardwareBuffer.use { buffer ->
    if (!isActive()) throw CaptureException("E_INVALID_ACTION", "页面或会话已变化，请重新抓屏")
    val expected = viewport?.let { it.display ?: it.bounds }
    if (expected != null && (buffer.width != expected.width() || buffer.height != expected.height())) {
        throw CaptureException("E_INVALID_ACTION", "截图尺寸与已读取窗口不一致")
    }
    val bitmap = Bitmap.wrapHardwareBuffer(buffer, screenshot.colorSpace)
        ?: throw CaptureException("E_INVALID_ACTION", "无法读取本次抓屏")
    try {
        val pixels = bitmap.copy(Bitmap.Config.ARGB_8888, false)
            ?: throw CaptureException("E_INVALID_ACTION", "无法读取本次抓屏")
        try {
            val crop = viewport?.display?.let { viewport.bounds }
            val image = if (crop == null) pixels else Bitmap.createBitmap(
                pixels, crop.left, crop.top, crop.width(), crop.height(),
            )
            try {
                if (crop != null && !image.hasVisiblePixels()) {
                    throw CaptureException("E_INVALID_ACTION", "系统未提供可读取的窗口像素")
                }
                val output = ByteArrayOutputStream()
                if (!image.compress(Bitmap.CompressFormat.PNG, 100, output)) {
                    throw CaptureException("E_INVALID_ACTION", "抓屏保存失败，请重试")
                }
                if (output.size() > MAX_CAPTURE_FILE_BYTES) {
                    throw CaptureException("E_TOO_LARGE", "单文件不得超过 20 MiB")
                }
                output.toByteArray()
            } finally {
                if (image !== pixels) image.recycle()
            }
        } finally {
            pixels.recycle()
        }
    } finally {
        bitmap.recycle()
    }
}

private fun Bitmap.hasVisiblePixels(): Boolean {
    val row = IntArray(width)
    for (y in 0 until height step 8) {
        getPixels(row, 0, width, 0, y, width, 1)
        if (row.any { color -> color ushr 24 != 0 && (color and 0x00ffffff) != 0 }) return true
    }
    return false
}
