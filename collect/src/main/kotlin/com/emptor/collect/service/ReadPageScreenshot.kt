package com.emptor.collect.service

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.view.Display
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityWindowInfo
import androidx.annotation.MainThread
import androidx.annotation.RequiresApi
import com.emptor.collect.capture.CaptureException
import com.emptor.collect.capture.MAX_CAPTURE_FILE_BYTES
import com.emptor.collect.capture.ReadScreenshot
import com.emptor.collect.capture.ReadScreenshotStatus
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executor

internal data class ScreenshotViewport(val bounds: Rect, val display: Rect? = null)

// During an activity slide Android can retain the translated screen origin even after
// focus changes. Only a window-specific capture has pixels independent of that translation.
internal fun allowsWindowOffset(
    sdk: Int, dx: Int, dy: Int, width: Int, height: Int, screenWidth: Int, screenHeight: Int,
): Boolean = sdk >= 34 && width == screenWidth && height == screenHeight &&
    ((dy == 0 && kotlin.math.abs(dx.toLong()) * 2 < width) ||
        (dx == 0 && kotlin.math.abs(dy.toLong()) * 2 < height))

/** Keeps screenshot pixels in the same coordinate space as the tree passed to the writer. */
internal class ReadPageScreenshot(
    private val service: CaptureService,
    private val worker: Executor,
    private val handler: Handler,
) {
    @MainThread
    @Suppress("DEPRECATION")
    fun viewport(windowId: Int, screen: Rect): ScreenshotViewport? {
        if (Build.VERSION.SDK_INT < 30 || screen.isEmpty) return null
        val windows = service.windows
        try {
            val window = windows.firstOrNull { it.id == windowId && it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
                ?: return null
            if (!window.isActive || !window.isFocused || window.isInPictureInPictureMode) return null
            val bounds = Rect().also(window::getBoundsInScreen)
            if (bounds.isEmpty) return null
            if (!screen.contains(bounds) && !allowsWindowOffset(
                    Build.VERSION.SDK_INT, bounds.left - screen.left, bounds.top - screen.top,
                    bounds.width(), bounds.height(), screen.width(), screen.height(),
                )
            ) return null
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
    @MainThread
    @RequiresApi(30)
    fun capture(
        windowId: Int,
        viewport: ScreenshotViewport,
        unavailable: () -> ReadScreenshotStatus?,
        complete: (ReadScreenshot) -> Unit,
    ) {
        var finished = false
        lateinit var timeout: Runnable
        fun finish(result: ReadScreenshot) {
            if (finished) return
            finished = true
            handler.removeCallbacks(timeout)
            val reason = if (result.png != null) unavailable() else null
            complete(if (reason == null) result else ReadScreenshot(reason))
        }
        timeout = Runnable { finish(ReadScreenshot(ReadScreenshotStatus.TIMEOUT)) }
        handler.postDelayed(timeout, 2_000L)
        val unavailableBeforeRequest = unavailable()
        if (unavailableBeforeRequest != null) {
            finish(ReadScreenshot(unavailableBeforeRequest))
            return
        }
        val callback = object : AccessibilityService.TakeScreenshotCallback {
            override fun onSuccess(screenshot: AccessibilityService.ScreenshotResult) {
                if (finished) {
                    screenshot.hardwareBuffer.close()
                    return
                }
                val reason = unavailable()
                if (reason != null) {
                    screenshot.hardwareBuffer.close()
                    finish(ReadScreenshot(reason))
                    return
                }
                try {
                    worker.execute {
                        val result = try {
                            ReadScreenshot(ReadScreenshotStatus.READY, encodeScreenshotPng(screenshot, viewport))
                        } catch (failure: Exception) {
                            val status = when ((failure as? CaptureException)?.code) {
                                "E_NO_IMAGE" -> ReadScreenshotStatus.BLANK_REGION
                                "E_TOO_LARGE" -> ReadScreenshotStatus.TOO_LARGE
                                else -> ReadScreenshotStatus.ENCODE_FAILED
                            }
                            ReadScreenshot(status)
                        }
                        handler.post { finish(result) }
                    }
                } catch (_: RuntimeException) {
                    screenshot.hardwareBuffer.close()
                    finish(ReadScreenshot(ReadScreenshotStatus.ENCODE_FAILED))
                }
            }

            override fun onFailure(errorCode: Int) {
                val status = when {
                    Build.VERSION.SDK_INT >= 34 && errorCode == AccessibilityService.ERROR_TAKE_SCREENSHOT_SECURE_WINDOW ->
                        ReadScreenshotStatus.PROTECTED_WINDOW
                    errorCode == AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT ->
                        ReadScreenshotStatus.RATE_LIMITED
                    Build.VERSION.SDK_INT >= 34 && errorCode == AccessibilityService.ERROR_TAKE_SCREENSHOT_INVALID_WINDOW ->
                        ReadScreenshotStatus.WINDOW_UNAVAILABLE
                    else -> ReadScreenshotStatus.SYSTEM_REJECTED
                }
                finish(ReadScreenshot(status))
            }
        }
        try {
            if (Build.VERSION.SDK_INT >= 34) service.takeScreenshotOfWindow(windowId, service.mainExecutor, callback)
            else service.takeScreenshot(Display.DEFAULT_DISPLAY, service.mainExecutor, callback)
        } catch (_: RuntimeException) {
            finish(ReadScreenshot(ReadScreenshotStatus.SYSTEM_REJECTED))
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
                if (crop != null && image.isBlackedOut()) {
                    throw CaptureException("E_NO_IMAGE", "系统未提供可读取的窗口像素")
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

private fun Bitmap.isBlackedOut(): Boolean {
    val row = IntArray(width)
    for (y in 0 until height) {
        getPixels(row, 0, width, 0, y, width, 1)
        if (row.any { color -> color ushr 24 != 0 && (color and 0x00ffffff) != 0 }) return false
    }
    return true
}
