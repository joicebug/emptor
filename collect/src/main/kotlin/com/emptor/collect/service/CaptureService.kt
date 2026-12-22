package com.emptor.collect.service

import android.Manifest
import android.annotation.SuppressLint
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Point
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import androidx.core.content.ContextCompat
import com.emptor.collect.capture.CaptureNode
import com.emptor.collect.capture.ReadScreenshot
import com.emptor.collect.capture.ReadScreenshotStatus
import com.emptor.collect.R
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

class CaptureService : AccessibilityService() {
    private val host get() = application as? CaptureServiceHost
    private val notifications get() = getSystemService(NotificationManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val singleCapture by lazy { SingleScreenCapture(this, worker) }
    private val pageScreenshot = ReadPageScreenshot(this, worker, handler)
    private val timeout = Runnable {
        val inactive = if (automatic) target else null
        if (automatic) host?.onAutomaticCapturePaused()
        stop("10 分钟未操作，读屏已关闭。会话仍可继续使用。")
        idleTarget = inactive
    }
    private val sample = Runnable(::sampleWindow)
    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            singleCapture.cancel()
            if (readToken != null) stop("屏幕已关闭，读屏已停止")
        }
    }

    @Volatile private var readToken: String? = null
    @Volatile private var eventWindow = 0
    @Volatile private var pageRevision = 0L
    private var contentRevision = 0L
    @Volatile private var shadeOpen = false
    private var target: String? = null
    private var automatic = false
    private var automaticSessionId: String? = null
    private var idleTarget: String? = null
    private var startedAt = 0L
    private var lastInteraction = 0L
    private val samples = SampleSchedule()
    private var sampleInProgress = false
    private var pendingScreenshotRetry: Long? = null
    private var receiverRegistered = false

    /** A connected service can be idle. This is true only while a read is active. */
    val isReading: Boolean get() = readToken != null

    /** API 30+. Call only after a user request; use the C gate's request guard as [stillActive]. */
    suspend fun captureOnce(sourceApp: String, stillActive: () -> Boolean): CapturedScreen =
        singleCapture.capture(sourceApp, stillActive)

    override fun onCreate() {
        super.onCreate()
        live = this
        android.util.Log.w("EmptorCap", "service onCreate live=$live")
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        // MIUI can bind the service before the Application is created; keep a
        // process-wide handle so the UI still finds it after onCreate.
        live = this
        host?.captureService = this
        logReadState("connected")
        if (!receiverRegistered) {
            ContextCompat.registerReceiver(
                this, screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            receiverRegistered = true
        }
        // 系统重建服务（切前台、权限弹窗、uiautomator 抓界面都会）后，把用户还在用的读屏续上；
        // 没有可续的就保持空闲。不能无条件 stop：那样每次重建都会把正在进行的监听停掉。
        val wanted = host?.desiredRead
        if (wanted != null && wanted.sessionId != null && wanted.sessionId == host?.captureSessionId &&
            isExternalAppPackage(wanted.target, packageName) && canNotify()
        ) {
            try {
                begin(wanted.target, wanted.automatic)
                android.util.Log.w("EmptorCap", "resume read target=${wanted.target} auto=${wanted.automatic}")
            } catch (_: RuntimeException) {
                android.util.Log.w("EmptorCap", "resume failed target=${wanted.target}")
                stop(null)
            }
        } else {
            android.util.Log.w(
                "EmptorCap",
                "no resume wanted=$wanted session=${host?.captureSessionId} " +
                    "external=${wanted?.let { isExternalAppPackage(it.target, packageName) }} notify=${canNotify()}",
            )
            stop(null)
        }
    }

    fun canNotify(): Boolean = (Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
        notifications.areNotificationsEnabled() &&
        notifications.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE

    fun begin(target: String) = begin(target, auto = false)

    @SuppressLint("MissingPermission") // canNotify checks the runtime permission before enabling any reads.
    private fun begin(target: String, auto: Boolean) {
        checkNotNull(host)
        require(isExternalAppPackage(target, packageName))
        check(canNotify())
        val token = UUID.randomUUID().toString()
        val open = packageManager.getLaunchIntentForPackage(packageName)?.let { intent ->
            PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
        val stop = PendingIntent.getBroadcast(
            this, 1, Intent(this, StopReceiver::class.java).putExtra(EXTRA_TOKEN, token),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_CANCEL_CURRENT,
        )
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL, "采集状态", NotificationManager.IMPORTANCE_LOW),
        )
        val title = when {
            !auto -> "正在读取 " + (host?.captureLabel(target) ?: target)
            target == WECHAT -> "正在识别已选微信小程序"
            else -> "正在自动采集 " + (host?.captureLabel(target) ?: target)
        }
        val details = if (auto) "原文保存到本机，允许时一并截图" else "返回交易有据预览原文，系统允许时一并截图"
        val stopLabel = if (auto) "暂停自动采集" else "停止读屏"
        notifications.notify(NOTIFICATION_ID, Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_reading)
            .setContentTitle(title)
            .setContentText(details)
            .setContentIntent(open)
            .setDeleteIntent(stop)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .addAction(Notification.Action.Builder(null, stopLabel, stop).build())
            .build())
        resetSamples()
        this.target = target
        automatic = auto
        automaticSessionId = if (auto) host?.captureSessionId else null
        readToken = token
        startedAt = SystemClock.uptimeMillis()
        refreshOptions()
        restartTimeout()
        host?.onReadStarted(DesiredRead(host?.captureSessionId, target, auto))
        logReadState("started")
    }

    /**
     * @param recover true only for a system rebuild (`onUnbind`/`onDestroy`); the host keeps the
     * intent and resumes when the service comes back instead of telling the user the read stopped.
     */
    fun stop(reason: String? = null, recover: Boolean = false) {
        singleCapture.cancel()
        val wasReading = readToken != null
        readToken = null
        target = null
        automatic = false
        automaticSessionId = null
        idleTarget = null
        shadeOpen = false
        resetSamples()
        handler.removeCallbacks(timeout)
        if (wasReading) host?.onCaptureStopped(reason, recover)
        if (!recover) host?.onReadCleared()
        if (wasReading) logReadState(if (recover) "awaiting_reconnect" else "stopped")
        notifications.cancel(NOTIFICATION_ID)
        refreshOptions()
    }

    internal fun stopFromNotification(token: String?) {
        if (singleCapture.cancel(token)) return
        if (token == null || token != readToken) return
        if (automatic) {
            host?.onAutomaticCapturePaused()
            if (readToken == token) stop("自动采集已暂停")
        }
        else stop("读屏已关闭")
    }

    fun checkNotificationSetting() {
        if (!canNotify()) singleCapture.cancel()
        if (readToken != null && !canNotify()) stop("采集通知已关闭，读屏已停止")
    }

    fun refreshOptions() {
        if (automatic && (host?.autoCapture?.canStartAutomatically(host?.captureSessionId, false) != true ||
                automaticSessionId != host?.captureSessionId)
        ) {
            stop("当前会话的自动采集已停止")
            return
        }
        serviceInfo?.let { info ->
            val pkg = target
            val autoEnabled = host?.autoCapture?.canStartAutomatically(host?.captureSessionId, false) == true
            info.packageNames = if (autoEnabled || pkg == null) emptyArray() else arrayOf(pkg)
            // The production host supplies its own service XML, so enable window geometry here.
            val windowFlag = AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            info.flags = if (pkg == null) info.flags and windowFlag.inv() else info.flags or windowFlag
            info.eventTypes = when {
                target != null -> ACTIVE_EVENTS
                autoEnabled -> AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                else -> 0
            }
            serviceInfo = info
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        checkNotificationSetting()
        val owner = event.packageName?.toString() ?: return
        val options = host?.autoCapture ?: return
        if (automatic && (automaticSessionId != host?.captureSessionId ||
                !options.canStartAutomatically(host?.captureSessionId, false))
        ) {
            stop("当前会话的自动采集已停止")
            return
        }
        // Idle automatic mode may start, but it must not take over an active manual read.
        if (options.canStartAutomatically(host?.captureSessionId, readToken != null && !automatic)) {
            onAutomaticEvent(owner, event, options)
            return
        }
        val pkg = target ?: return
        if (owner != pkg || event.eventTime < startedAt || !isUnlocked()) return
        if (event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED ||
            event.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED
        ) restartTimeout()
        onTargetPageEvent(event)
    }

    private fun onAutomaticEvent(owner: String, event: AccessibilityEvent, options: AutoCaptureOptions) {
        if (!isUnlocked() || !canNotify()) return
        val type = event.eventType
        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            if (owner == "com.android.systemui") {
                // Leave the stop action available while the user is interacting with the notification shade.
                if (automatic) shadeOpen = true
                return
            }
            if (!options.acceptsWindow(owner, event.className?.toString().orEmpty(), packageName)) {
                if (automatic) stop(null)
                else if (owner != idleTarget) idleTarget = null
                return
            }
            if (owner == idleTarget) return
            if (!automatic || target != owner) {
                stop(null)
                try {
                    begin(owner, auto = true)
                } catch (_: RuntimeException) {
                    stop("自动采集未能启动，请检查通知权限")
                    return
                }
            }
            shadeOpen = false
            lastInteraction = SystemClock.uptimeMillis()
            restartTimeout()
        } else {
            if (!automatic || owner != target || event.windowId != eventWindow) return
            shadeOpen = false
            val now = SystemClock.uptimeMillis()
            if (type == AccessibilityEvent.TYPE_VIEW_CLICKED || type == AccessibilityEvent.TYPE_VIEW_SCROLLED) {
                lastInteraction = now
                restartTimeout()
            } else if (now - lastInteraction > 6_000L) {
                return
            }
        }
        onTargetPageEvent(event)
    }

    private fun onTargetPageEvent(event: AccessibilityEvent) {
        val changed = eventWindow != event.windowId || event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        if (changed) {
            pageRevision++
        }
        eventWindow = event.windowId
        contentRevision++
        scheduleSample(when {
            changed -> SampleTrigger.PAGE
            event.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED -> SampleTrigger.SCROLL
            event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED -> SampleTrigger.CLICK
            else -> SampleTrigger.CONTENT
        })
    }

    private fun restartTimeout() {
        handler.removeCallbacks(timeout)
        handler.postDelayed(timeout, 10 * 60_000L)
    }

    private fun resetSamples() {
        handler.removeCallbacks(sample)
        samples.reset()
        sampleInProgress = false
        pendingScreenshotRetry = null
    }

    private fun scheduleSample(trigger: SampleTrigger) {
        if (readToken == null || shadeOpen) return
        val previous = samples.due
        samples.request(SystemClock.uptimeMillis(), automatic, trigger)
        if (!sampleInProgress && previous != samples.due) postSample()
    }

    private fun postSample() {
        val due = samples.due ?: return
        handler.removeCallbacks(sample)
        handler.postAtTime(sample, due)
    }

    @Suppress("DEPRECATION")
    private fun sampleWindow() {
        if (shadeOpen) {
            resetSamples()
            return
        }
        if (!canNotify()) {
            stop("采集通知已关闭，读屏已停止")
            return
        }
        val token = readToken ?: return
        val pkg = target ?: return
        val window = eventWindow
        val revision = pageRevision
        val content = contentRevision
        val auto = automatic
        val session = if (auto) automaticSessionId else null
        val wechatNames = if (auto && pkg == WECHAT) host?.autoCapture?.wechatMiniPrograms.orEmpty() else emptySet()
        val stillActive: () -> Boolean = {
            readToken == token && eventWindow == window && !shadeOpen &&
                (!auto || (session != null && host?.captureSessionId == session && host?.autoCapture?.enabled == true))
        }
        val samePage: () -> Boolean = { stillActive() && revision == pageRevision }
        val screen = screenBounds()
        val area = runCatching { pageScreenshot.viewport(window, screen) }.getOrNull()
        val now = SystemClock.uptimeMillis()
        if (Build.VERSION.SDK_INT >= 30 && area == null && samples.waitForWindow(now)) {
            postSample()
            return
        }
        samples.start(now)
        val isRetry = pendingScreenshotRetry == revision
        pendingScreenshotRetry = null
        val bounds = area?.bounds ?: screen
        val task = Runnable {
            var relevant = false
            var frame: CaptureFrame? = null
            var observed: AutoTarget? = null
            var fingerprint: String? = null
            var passwordWindow = false
            try {
                if (samePage() && isUnlocked()) {
                    val root = rootInActiveWindow
                    if (root != null) {
                        try {
                            relevant = root.packageName?.toString() == pkg && root.windowId == window
                            if (relevant) {
                                observed = when {
                                    !auto -> null
                                    pkg != WECHAT -> AutoTarget(pkg)
                                    else -> MiniProgramHeader(bounds, wechatNames, samePage)
                                        .match(root)?.let { AutoTarget(pkg, it) }
                                }
                                if (!auto || observed != null) {
                                    val capturedAt = System.currentTimeMillis()
                                    val reader = AccessibilityTreeReader(
                                        pkg, bounds, skipPasswordWindows = auto,
                                        windowCoordinates = area != null && Build.VERSION.SDK_INT >= 34,
                                    )
                                    val tree = reader.read(root, stillActive)
                                    passwordWindow = reader.containsPassword
                                    val summary = tree?.root?.let(::previewSummary)
                                    if (tree != null && summary != null &&
                                        (observed == null || confirmWindow(observed, window, bounds, samePage))
                                    ) {
                                        frame = CaptureFrame(tree, capturedAt, summary)
                                        if (auto) fingerprint = frameFingerprint(tree.root)
                                    }
                                }
                            }
                        } finally {
                            root.recycle()
                        }
                    }
                }
            } catch (_: IllegalStateException) {
                relevant = false
            } catch (_: SecurityException) {
                relevant = false
            } finally {
                handler.post deliver@{
                    if (token != readToken) return@deliver
                    val resolved = observed
                    val captured = frame
                    val stamp = fingerprint
                    fun isForegroundPage(): Boolean = samePage() && isUnlocked() && canNotify() && runCatching {
                        confirmWindow(resolved ?: AutoTarget(pkg), window, bounds, samePage)
                    }.getOrDefault(false)
                    fun publish(screenshot: ReadScreenshot) {
                        if (token != readToken) return
                        val retryScreenshot = captured != null && area != null && screenshot.status.retryable &&
                            !isRetry && isForegroundPage()
                        android.util.Log.d(
                            "EmptorSample",
                            "page=$revision current=${samePage()} tree=${captured != null} " +
                                "viewport=${area != null} shot=${screenshot.status} retry=$retryScreenshot",
                        )
                        sampleInProgress = false
                        if (retryScreenshot) {
                            pendingScreenshotRetry = revision
                            samples.request(SystemClock.uptimeMillis(), auto, SampleTrigger.CONTENT)
                            postSample()
                            return
                        }
                        if (relevant && samePage() && isUnlocked() && canNotify()) {
                            captured?.tree?.readScreenshot = screenshot
                            if (!auto) host?.onManualFrame(captured)
                            else if (resolved != null && captured != null && stamp != null) {
                                host?.onAutomaticFrame(resolved, captured, stamp, stillActive)
                            }
                        }
                        if (token == readToken) postSample()
                    }
                    when {
                        Build.VERSION.SDK_INT < 30 -> publish(ReadScreenshot(ReadScreenshotStatus.API_UNAVAILABLE))
                        passwordWindow -> publish(ReadScreenshot(ReadScreenshotStatus.PROTECTED_WINDOW))
                        content != contentRevision -> publish(ReadScreenshot(ReadScreenshotStatus.CONTENT_CHANGED))
                        captured == null || area == null || !samePage() ->
                            publish(ReadScreenshot(ReadScreenshotStatus.WINDOW_UNAVAILABLE))
                        else -> pageScreenshot.capture(window, area, unavailable = {
                            when {
                                content != contentRevision -> ReadScreenshotStatus.CONTENT_CHANGED
                                !isForegroundPage() || runCatching {
                                    pageScreenshot.viewport(window, screenBounds()) != area
                                }.getOrDefault(true) -> ReadScreenshotStatus.WINDOW_UNAVAILABLE
                                else -> null
                            }
                        }, complete = ::publish)
                    }
                }
            }
        }
        try {
            worker.execute(task)
            sampleInProgress = true
        } catch (_: RejectedExecutionException) {
            sampleInProgress = false
        }
    }

    @Suppress("DEPRECATION")
    private fun confirmWindow(
        observed: AutoTarget,
        window: Int,
        bounds: Rect,
        stillActive: () -> Boolean,
    ): Boolean {
        if (!stillActive()) return false
        val current = rootInActiveWindow ?: return false
        return try {
            if (current.windowId != window || current.packageName?.toString() != observed.pkg) return false
            val name = observed.miniProgram ?: return true
            MiniProgramHeader(bounds, setOf(name), stillActive).match(current) == name
        } finally {
            current.recycle()
        }
    }

    private fun isUnlocked(): Boolean = getSystemService(PowerManager::class.java).isInteractive &&
        !getSystemService(KeyguardManager::class.java).isKeyguardLocked

    @Suppress("DEPRECATION")
    private fun screenBounds(): Rect {
        val display = getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY) ?: return Rect()
        val size = Point()
        display.getRealSize(size)
        return Rect(0, 0, size.x, size.y)
    }

    override fun onInterrupt() {
        stop("无障碍服务已中断，读屏已停止")
    }

    override fun onUnbind(intent: Intent): Boolean {
        disconnect()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        android.util.Log.w("EmptorCap", "service onDestroy")
        disconnect()
        // Drain obsolete callbacks so their hardware buffers are still released.
        worker.shutdown()
        super.onDestroy()
    }

    // Read only the system setting for this component. A service can be enabled but unbound.
    private fun logReadState(event: String) {
        val enabled = runCatching {
            val value = android.provider.Settings.Secure.getString(
                contentResolver, android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            )
            val self = android.content.ComponentName(this, CaptureService::class.java)
            value.orEmpty().split(':').any { android.content.ComponentName.unflattenFromString(it) == self }
        }.getOrNull()
        android.util.Log.i(
            "EmptorCap",
            "event=$event enabled=$enabled reading=$isReading desired=${host?.desiredRead != null}",
        )
    }

    private fun disconnect() {
        logReadState("disconnect")
        singleCapture.cancel()
        if (live === this) live = null
        host?.let { owner ->
            if (owner.captureService === this) {
                // 有未完成的读屏需求时这是「系统重启服务」，不是用户要停：交给宿主恢复。
                val wanted = owner.desiredRead
                stop(
                    if (wanted != null) "无障碍服务被系统重启，正在恢复读屏"
                    else "无障碍服务已断开，读屏已停止",
                    recover = wanted != null,
                )
                owner.captureService = null
            }
        }
        if (receiverRegistered) {
            unregisterReceiver(screenOff)
            receiverRegistered = false
        }
    }

    companion object {
        /** Process-wide handle; survives the case where the service binds before Application.onCreate. */
        @Volatile
        var live: CaptureService? = null

        internal const val EXTRA_TOKEN = "com.emptor.collect.READ_TOKEN"
        private const val CHANNEL = "capture-session"
        private const val NOTIFICATION_ID = 1
        private const val ACTIVE_EVENTS = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED or AccessibilityEvent.TYPE_VIEW_CLICKED or
            AccessibilityEvent.TYPE_VIEW_SCROLLED
    }
}

class StopReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        (context.applicationContext as? CaptureServiceHost)?.captureService?.stopFromNotification(
            intent.getStringExtra(CaptureService.EXTRA_TOKEN),
        )
    }
}

private fun nodeText(node: CaptureNode): Sequence<String> = sequence {
    for (value in listOf(node.text, node.desc)) {
        if (value.isNotBlank()) yield(value)
    }
    for (child in node.children) yieldAll(nodeText(child))
}

private fun previewSummary(root: CaptureNode): String? =
    redactPreview(nodeText(root).distinct().take(12).joinToString("\n"))
        .lineSequence().filter(String::isNotBlank).take(3).joinToString("\n") { it.take(100) }
        .takeIf(String::isNotBlank)
