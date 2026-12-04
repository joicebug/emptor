package com.emptor.collect.service

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.PowerManager
import android.view.Display
import androidx.annotation.RequiresApi
import com.emptor.collect.R
import com.emptor.collect.capture.CaptureException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.ByteArrayOutputStream
import java.util.UUID
import java.util.concurrent.Executor

data class CapturedScreen(val sourceApp: String, val capturedAt: Long, val pngBytes: ByteArray)

/** One explicitly requested screenshot; never starts continuous reading. */
internal class SingleScreenCapture(private val service: CaptureService, private val executor: Executor) {
    @Volatile private var token: String? = null
    private var cancelPending: (() -> Unit)? = null
    private val notifications get() = service.getSystemService(NotificationManager::class.java)

    suspend fun capture(sourceApp: String, stillActive: () -> Boolean): CapturedScreen =
        withContext(Dispatchers.Main.immediate) {
            if (Build.VERSION.SDK_INT < 30) throw failure("当前系统不支持单次抓屏，请使用系统截图后导入")
            if (!isExternalAppPackage(sourceApp, service.packageName) || sourceApp in setOf("android", "com.android.systemui")) {
                throw failure("请选择要抓取的外部应用")
            }
            val window = currentWindow(sourceApp) ?: throw failure("请先切换到要抓取的应用页面")
            if (!service.canNotify() || !stillActive()) throw failure("请检查当前会话和采集通知权限")
            cancel()
            withTimeout(15_000L) { awaitScreenshot(sourceApp, window, stillActive) }
        }

    @RequiresApi(30)
    private suspend fun awaitScreenshot(sourceApp: String, window: Int, stillActive: () -> Boolean): CapturedScreen =
        suspendCancellableCoroutine { continuation ->
            val request = UUID.randomUUID().toString()
            val capturedAt = System.currentTimeMillis()
            token = request
            fun clear() {
                if (token != request) return
                token = null
                cancelPending = null
                notifications.cancel(NOTIFICATION_ID)
            }
            fun complete(result: Result<CapturedScreen>) {
                if (token != request) return
                clear()
                if (continuation.isActive) continuation.resumeWith(result)
            }
            fun active(): Boolean = token == request && continuation.isActive && stillActive() &&
                service.canNotify() && currentWindow(sourceApp) == window

            cancelPending = { complete(Result.failure(failure("本次抓屏已取消，请重新发起"))) }
            continuation.invokeOnCancellation { service.mainExecutor.execute(::clear) }
            try {
                showNotification(request)
                val callback = object : AccessibilityService.TakeScreenshotCallback {
                    override fun onSuccess(screenshot: AccessibilityService.ScreenshotResult) {
                        try {
                            executor.execute {
                                val result = runCatching { CapturedScreen(sourceApp, capturedAt, encode(screenshot, ::active)) }
                                service.mainExecutor.execute {
                                    if (!active()) complete(Result.failure(failure("页面或会话已变化，请重新抓屏")))
                                    else complete(result)
                                }
                            }
                        } catch (failure: RuntimeException) {
                            screenshot.hardwareBuffer.close()
                            complete(Result.failure(failure))
                        }
                    }

                    override fun onFailure(errorCode: Int) {
                        service.mainExecutor.execute {
                            complete(Result.failure(failure("系统未能抓屏（$errorCode），请使用系统截图后导入")))
                        }
                    }
                }
                if (Build.VERSION.SDK_INT >= 34) {
                    service.takeScreenshotOfWindow(window, service.mainExecutor, callback)
                } else {
                    service.takeScreenshot(Display.DEFAULT_DISPLAY, service.mainExecutor, callback)
                }
            } catch (failure: Exception) {
                complete(Result.failure(failure))
            }
        }

    @RequiresApi(30)
    private fun encode(screenshot: AccessibilityService.ScreenshotResult, isActive: () -> Boolean): ByteArray {
        // Release native resources even if cancellation occurs before this worker starts.
        return screenshot.hardwareBuffer.use { buffer ->
            if (!isActive()) throw failure("页面或会话已变化，请重新抓屏")
            val bitmap = Bitmap.wrapHardwareBuffer(buffer, screenshot.colorSpace) ?: throw failure("无法读取本次抓屏")
            try {
                val pixels = bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: throw failure("无法读取本次抓屏")
                try {
                    val output = ByteArrayOutputStream()
                    if (!pixels.compress(Bitmap.CompressFormat.PNG, 100, output)) throw failure("抓屏保存失败，请重试")
                    output.toByteArray()
                } finally {
                    pixels.recycle()
                }
            } finally {
                bitmap.recycle()
            }
        }
    }

    /** Called on the main thread; a notification for an old request cannot cancel a new one. */
    fun cancel(request: String? = token): Boolean {
        if (request == null || request != token) return false
        cancelPending?.invoke()
        return true
    }

    @Suppress("DEPRECATION")
    private fun currentWindow(sourceApp: String): Int? {
        if (!service.getSystemService(PowerManager::class.java).isInteractive ||
            service.getSystemService(KeyguardManager::class.java).isKeyguardLocked
        ) return null
        val root = try {
            service.rootInActiveWindow
        } catch (_: IllegalStateException) {
            null
        } catch (_: SecurityException) {
            null
        } ?: return null
        return try {
            root.windowId.takeIf { root.packageName?.toString() == sourceApp }
        } finally {
            root.recycle()
        }
    }

    @Suppress("MissingPermission") // CaptureService.canNotify is checked before requesting the screenshot.
    private fun showNotification(request: String) {
        notifications.createNotificationChannel(NotificationChannel(CHANNEL, "单次抓屏", NotificationManager.IMPORTANCE_LOW))
        if (notifications.getNotificationChannel(CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE) {
            throw failure("请先允许单次抓屏通知")
        }
        val stop = PendingIntent.getBroadcast(
            service, NOTIFICATION_ID, Intent(service, StopReceiver::class.java).putExtra(CaptureService.EXTRA_TOKEN, request),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_CANCEL_CURRENT,
        )
        notifications.notify(NOTIFICATION_ID, Notification.Builder(service, CHANNEL)
            .setSmallIcon(R.drawable.ic_reading)
            .setContentTitle("正在抓取当前页面")
            .setContentText("只抓取一张，完成后停止")
            .setOngoing(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .addAction(Notification.Action.Builder(null, "取消抓屏", stop).build())
            .build())
    }

    private fun failure(message: String) = CaptureException("E_INVALID_ACTION", message)

    private companion object {
        const val CHANNEL = "capture-single"
        const val NOTIFICATION_ID = 2
    }
}
