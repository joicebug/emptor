package com.emptor.app.capture

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.emptor.app.EmptorApplication
import com.emptor.app.R
import com.emptor.app.entry.AutoReadPrefs
import com.emptor.collect.capture.CaptureBundleWriter
import com.emptor.collect.capture.CaptureException
import com.emptor.collect.service.CaptureService
import com.emptor.collect.service.ScreenCaptureService
import com.emptor.collect.service.isExternalAppPackage
import com.emptor.engine.api.EngineResult
import com.emptor.engine.api.PRODUCT_CAPTURE_HANDOFF
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A notification confirms the capture after the user has switched to the chosen app. */
internal class ProductCapture(private val app: EmptorApplication) {
    data class Destination(val sessionId: String, val groupKey: String, val title: String)
    data class Notice(val destination: Destination, val text: String, val saved: Boolean = false)

    private data class Request(
        val destination: Destination,
        val sourceApp: String,
        val token: ScreenCaptureService.SingleCapture,
        val id: String = UUID.randomUUID().toString(),
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val handoff = File(app.filesDir, "engine/$PRODUCT_CAPTURE_HANDOFF")
    private val gate = ScreenCaptureService(CaptureBundleWriter(handoff))
    private val cleanup = scope.launch(Dispatchers.IO) { handoff.deleteRecursively() }
    private val notifications get() = app.getSystemService(NotificationManager::class.java)
    private val service get() = app.captureService ?: CaptureService.live
    private var expiry: Job? = null
    private var request: Request? by mutableStateOf(null)
    private var running = false
    val pending get() = request?.destination
    var saving by mutableStateOf(false)
        private set
    var notice: Notice? by mutableStateOf(null)
        private set

    fun onSessionChanged(sessionId: String?) {
        request?.takeIf { it.destination.sessionId != sessionId }?.let {
            finish(it, "交易已切换，抓屏已取消")
        }
        gate.onSessionChanged(sessionId)
    }

    @SuppressLint("MissingPermission") // CaptureService.canNotify checks the runtime permission.
    fun prepare(destination: Destination) {
        if (request != null || running || app.currentSessionId != destination.sessionId) return
        val target = app.manualCapture.selectedTarget.trim()
        val failure = when {
            Build.VERSION.SDK_INT < 30 -> "当前系统请使用系统截图，在交易目录导入后调整到此商品。"
            service == null -> "请先到读取页面开启系统无障碍权限。"
            service?.canNotify() != true -> "请先允许采集通知。"
            !isExternalAppPackage(target, app.packageName) || target in setOf("android", "com.android.systemui") ->
                "请先到读取页面选择目标应用。"
            else -> null
        }
        if (failure != null) {
            notice = Notice(destination, failure)
            return
        }
        gate.onSessionChanged(destination.sessionId)
        val prepared = Request(destination, target, gate.beginSingleCapture(destination.sessionId))
        request = prepared
        try {
            notifications.createNotificationChannel(NotificationChannel(CHANNEL, "商品抓屏准备", NotificationManager.IMPORTANCE_LOW))
            if (notifications.getNotificationChannel(CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE) {
                finish(prepared, "请允许「商品抓屏准备」通知。")
                return
            }
            val label = AutoReadPrefs.targets[target] ?: runCatching {
                app.packageManager.getApplicationLabel(app.packageManager.getApplicationInfo(target, 0)).toString()
            }.getOrDefault(target)
            val message = "切到 $label 的目标页面，在通知中点「抓一张」，然后收起通知栏。"
            val capture = action(prepared, ACTION_CAPTURE)
            notifications.notify(NOTIFICATION_ID, Notification.Builder(app, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("抓图到 ${destination.title}")
                .setContentText(message)
                .setStyle(Notification.BigTextStyle().bigText(message))
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setContentIntent(capture)
                .setDeleteIntent(action(prepared, ACTION_CANCEL))
                .setTimeoutAfter(60_000L)
                .addAction(Notification.Action.Builder(null, "抓一张", capture).build())
                .addAction(Notification.Action.Builder(null, "取消", action(prepared, ACTION_CANCEL)).build())
                .build())
            notice = Notice(destination, message)
            expiry = scope.launch {
                delay(60_000L)
                finish(prepared, "抓屏请求已过期，请重新发起。")
            }
        } catch (_: SecurityException) {
            finish(prepared, "请先允许采集通知。")
        }
    }

    fun cancel(destination: Destination) {
        request?.takeIf {
            !saving && it.destination.sessionId == destination.sessionId && it.destination.groupKey == destination.groupKey
        }?.let { finish(it, "已取消抓屏。") }
    }

    private fun finish(current: Request, message: String, saved: Boolean = false) {
        if (request !== current) return
        gate.cancelSingleCapture(current.token)
        expiry?.cancel()
        expiry = null
        request = null
        notifications.cancel(NOTIFICATION_ID)
        notice = Notice(current.destination, message, saved)
    }

    private fun action(request: Request, action: String): PendingIntent = PendingIntent.getBroadcast(
        app, 0, Intent(app, ProductCaptureReceiver::class.java)
            .setAction(action).setIdentifier(request.id),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_ONE_SHOT,
    )

    fun handle(action: String?, id: String?, completed: () -> Unit) {
        val current = request?.takeIf { it.id == id }
        if (current == null || action != ACTION_CAPTURE || running) {
            if (current != null && action == ACTION_CANCEL && !saving) finish(current, "已取消抓屏。")
            completed()
            return
        }
        expiry?.cancel()
        expiry = null
        running = true
        notifications.cancel(NOTIFICATION_ID)
        notice = Notice(current.destination, "正在抓屏，请保持在目标页面。")
        scope.launch {
            try {
                val destination = current.destination
                val active = { app.currentSessionId == destination.sessionId && gate.isSingleCaptureActive(current.token) }
                cleanup.join()
                delay(1_800L) // Allow the notification shade to close before checking the target window.
                if (!active()) return@launch
                val live = service ?: throw CaptureException("E_INVALID_ACTION", "请先开启系统无障碍权限")
                val screenshot = live.captureOnce(current.sourceApp, active)
                saving = true
                val result = withContext(Dispatchers.IO) {
                    val bundle = gate.saveSingleCapture(current.token, screenshot) ?: return@withContext null
                    try {
                        if (app.currentSessionId != destination.sessionId) return@withContext null
                        app.engine.saveProductCapture(destination.sessionId, destination.groupKey, bundle.file.name)
                    } finally {
                        bundle.file.delete()
                        File(bundle.file.parentFile, bundle.file.name.removeSuffix(".bundle.json") + ".png").delete()
                    }
                }
                when (result) {
                    is EngineResult.Ok -> finish(current, "截图已保存到此商品，可在材料列表查看。", saved = true)
                    is EngineResult.Err -> finish(current, result.message)
                    null -> finish(current, "抓屏已取消，请重新发起。")
                }
            } catch (_: TimeoutCancellationException) {
                finish(current, "抓屏超时，请重新发起。")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: CaptureException) {
                finish(current, failure.message ?: "抓屏失败，请改用系统截图。")
            } catch (_: Exception) {
                finish(current, "抓屏保存失败，请重试。")
            } finally {
                saving = false
                running = false
                completed()
            }
        }
    }

    private companion object {
        const val CHANNEL = "product-capture-prepare"
        const val NOTIFICATION_ID = 3
        const val ACTION_CAPTURE = "com.emptor.app.PRODUCT_CAPTURE"
        const val ACTION_CANCEL = "com.emptor.app.CANCEL_PRODUCT_CAPTURE"
    }
}

class ProductCaptureReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? EmptorApplication ?: return
        val pending = goAsync()
        app.productCapture.handle(intent.action, intent.identifier, pending::finish)
    }
}
