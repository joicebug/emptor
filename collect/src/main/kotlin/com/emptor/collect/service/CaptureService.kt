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
import com.emptor.collect.capture.requireSessionId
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
    private val checklistOverlay by lazy { ChecklistOverlayController(this) }
    private val timeout = Runnable {
        stop("10 分钟未操作，读屏已关闭。会话仍可继续使用。")
    }
    private var pendingLeaveReason: String? = null
    private val leaveStop = Runnable {
        val reason = pendingLeaveReason ?: "已离开目标应用，读屏已停止"
        pendingLeaveReason = null
        val pkg = target
        if (readToken != null && (pkg == null || activeWindowFor(pkg) == null)) {
            stop(reason)
        }
    }
    private val sample = Runnable(::sampleWindow)
    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            stop("屏幕已关闭，读屏已停止")
        }
    }

    @Volatile private var readToken: String? = null
    @Volatile private var eventWindow = 0
    @Volatile private var pageRevision = 0L
    @Volatile private var contentRevision = 0L
    private var target: String? = null
    private var automatic = false
    private var round: ReadRound? = null
    private var armedSession: String? = null
    private var enteredTarget = false
    private var enteredTargetAtMs = 0L
    private var armedAt = 0L
    private var startedAt = 0L
    private var lastInteraction = 0L
    private val samples = SampleSchedule()
    private var sampleInProgress = false
    private var pendingScreenshotRetry: Long? = null
    private var receiverRegistered = false
    private var currentChecklistSummary: String = ""
    private var deliveredPagesCount: Int = 0
    private var lastDeliveredTreeSignature: String? = null
    private var lastDeliveredAtMs: Long = 0L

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
        // A saved preference or DesiredRead never authorizes a new connection.
        stop(null)
    }

    fun canNotify(): Boolean = (Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
        notifications.areNotificationsEnabled() &&
        notifications.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE

    fun begin(target: String) = begin(target, auto = false)

    @SuppressLint("MissingPermission") // canNotify checks the runtime permission before enabling any reads.
    private fun begin(target: String, auto: Boolean) {
        val owner = checkNotNull(host)
        val session = checkNotNull(owner.captureSessionId)
        requireSessionId(session)
        if (auto) check(armedSession == session)
        if (isReading) stop(null)
        armedSession = null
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
        val checklist = runCatching { host?.captureChecklistPrompt(session) }.getOrNull()
        val details = checklist?.first ?: if (auto) "原文保存到本机，允许时一并截图" else "返回交易有据预览原文，系统允许时一并截图"
        val stopLabel = if (auto) "暂停自动采集" else "停止读屏"
        val builder = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_reading)
            .setContentTitle(if (checklist != null) "$title · 随身待核" else title)
            .setContentText(details)
            .setStyle(Notification.BigTextStyle().bigText(details))
            .setContentIntent(open)
            .setDeleteIntent(stop)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
        if (checklist != null && checklist.second.isNotBlank()) {
            val copyPending = PendingIntent.getBroadcast(
                this,
                2,
                Intent(this, CopyPromptReceiver::class.java).putExtra(EXTRA_PROMPT, checklist.second),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            builder.addAction(Notification.Action.Builder(null, "复制待问", copyPending).build())
        }
        builder.addAction(Notification.Action.Builder(null, stopLabel, stop).build())
        notifications.notify(NOTIFICATION_ID, builder.build())
        currentChecklistSummary = checklist?.first ?: "正在核对商品参数与商家承诺"
        deliveredPagesCount = 0
        checklistOverlay.resetRound()
        checklistOverlay.hide()
        resetSamples()
        this.target = target
        automatic = auto
        round = ReadRound(session, target, owner.autoCapture.takeIf { auto })
        enteredTarget = false
        enteredTargetAtMs = 0L
        readToken = token
        startedAt = SystemClock.uptimeMillis()
        applyOptions()
        restartTimeout()
        host?.onReadStarted(DesiredRead(session, target, auto))
        logReadState("started")
    }

    fun stop(reason: String? = null) {
        handler.removeCallbacks(leaveStop)
        pendingLeaveReason = null
        checklistOverlay.hide()
        round?.invalidate()
        round = null
        armedSession = null
        val wasReading = readToken != null
        val wasAutomatic = automatic
        readToken = null
        singleCapture.cancel()
        target = null
        automatic = false
        enteredTarget = false
        enteredTargetAtMs = 0L
        lastDeliveredTreeSignature = null
        lastDeliveredAtMs = 0L
        deliveredPagesCount = 0
        resetSamples()
        handler.removeCallbacks(timeout)
        host?.onReadCleared()
        if (wasReading) host?.onCaptureStopped(reason, false)
        if (wasAutomatic) host?.onAutomaticCapturePaused()
        if (wasReading) logReadState("stopped")
        notifications.cancel(NOTIFICATION_ID)
        applyOptions()
    }

    internal fun stopFromNotification(token: String?) {
        if (singleCapture.cancel(token)) return
        if (token == null || token != readToken) return
        stop(if (automatic) "自动采集已暂停" else "读屏已关闭")
    }

    fun checkNotificationSetting() {
        if (canNotify()) return
        if (readToken != null || armedSession != null) stop("采集通知已关闭，读屏已停止")
        else singleCapture.cancel()
    }

    /** Only the explicit settings action arms idle automatic capture. */
    fun refreshOptions() {
        val owner = host ?: return
        if (isReading) {
            if (automatic || round?.session != owner.captureSessionId) stop("采集设置已变更")
            return
        }
        armedAt = SystemClock.uptimeMillis()
        armedSession = owner.captureSessionId?.takeIf { owner.autoCapture.canStartAutomatically(it, false) }
        applyOptions()
    }

    private fun applyOptions() {
        serviceInfo?.let { info ->
            val pkg = target
            // Observe departures too. Only the bound package can reach the tree reader.
            info.packageNames = emptyArray()
            // Coalescing state events can hide a short trip to Home. Debounce only sampling.
            info.notificationTimeout = 0L
            // The production host supplies its own service XML, so enable window geometry here.
            val windowFlag = AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            info.flags = if (pkg == null) info.flags and windowFlag.inv() else info.flags or windowFlag
            info.eventTypes = when {
                target != null -> ACTIVE_EVENTS
                armedSession != null -> AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                else -> 0
            }
            serviceInfo = info
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        checkNotificationSetting()
        val owner = event.packageName?.toString().orEmpty()
        val options = host?.autoCapture ?: return
        val state = event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        val cls = event.className?.toString().orEmpty()
        if (!isUnlocked() || !canNotify()) {
            stop("屏幕已锁定或权限已关闭")
            return
        }
        if (event.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED) {
            val focusChanges = AccessibilityEvent.WINDOWS_CHANGE_ACTIVE or AccessibilityEvent.WINDOWS_CHANGE_FOCUSED
            if (enteredTarget && isReading && event.windowChanges and focusChanges != 0) {
                val pkg = target ?: return
                if (activeWindowFor(pkg) == null) {
                    val activePkg = currentActivePackage()
                    if (isTransientOverlayPackage(activePkg)) return
                    if (SystemClock.uptimeMillis() - enteredTargetAtMs < ENTER_TRANSITION_GRACE_MS) {
                        android.util.Log.d("EmptorCap", "ignore transient windows change active=$activePkg")
                        return
                    }
                    if (activePkg == packageName) {
                        scheduleLeaveStop("已返回交易有据，读屏已暂停")
                    } else {
                        scheduleLeaveStop("前台窗口已切换，读屏已停止")
                    }
                } else {
                    handler.removeCallbacks(leaveStop)
                    pendingLeaveReason = null
                }
            }
            return
        }
        if (!isReading) {
            val session = armedSession ?: return
            if (session != host?.captureSessionId || !options.enabled) return stop(null)
            if (event.eventTime < armedAt || !state || !options.acceptsWindow(owner, cls, packageName)) return
            if (privateClass(cls) || event.isPassword) return stop(null)
            try {
                begin(owner, auto = true)
            } catch (_: RuntimeException) {
                stop("自动采集未能启动，请检查权限")
                return
            }
        } else if (event.eventTime < startedAt) return

        if (round?.accepts(host?.captureSessionId, target.orEmpty(), options) != true) {
            stop("当前交易或授权已变更")
            return
        }
        if (owner != target) {
            // 忽略输入法、通知栏、系统弹窗与权限弹框等瞬态窗口，杜绝误自杀退出
            if (isTransientOverlayPackage(owner)) return
            if (owner == packageName && state && enteredTarget) {
                if (SystemClock.uptimeMillis() - enteredTargetAtMs < ENTER_TRANSITION_GRACE_MS) return
                checklistOverlay.hide()
                stop("已返回交易有据，读屏已暂停")
                return
            }
            // Allow the user to navigate to the chosen app before its first window appears.
            if (state && enteredTarget) scheduleLeaveStop("已离开目标应用，读屏已停止")
            return
        }
        handler.removeCallbacks(leaveStop)
        pendingLeaveReason = null
        if (owner == WECHAT && !enteredTarget && !state) return
        if (event.isPassword || privateClass(cls) || (state && event.text.any(::privateText)) ||
            (state && owner == WECHAT && !isMiniProgramWindow(cls))
        ) {
            stop("已离开允许采集的页面")
            return
        }
        if (!enteredTarget && !state && activeWindowFor(owner) == null) return
        val firstEnter = !enteredTarget
        enteredTarget = true
        if (firstEnter) {
            enteredTargetAtMs = SystemClock.uptimeMillis()
            checklistOverlay.show(currentChecklistSummary, deliveredPagesCount)
        }
        if (state || event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED ||
            event.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED
        ) {
            lastInteraction = SystemClock.uptimeMillis()
            restartTimeout()
        } else if (automatic && SystemClock.uptimeMillis() - lastInteraction > 6_000L && !sampleInProgress) {
            contentRevision++
            return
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
        if (readToken == null) return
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
    private fun activeWindowFor(pkg: String): Int? {
        val root = try {
            rootInActiveWindow
        } catch (_: SecurityException) {
            stop("读屏权限已关闭")
            return null
        } ?: return null
        return try {
            root.windowId.takeIf { root.packageName?.toString() == pkg }
        } finally {
            root.recycle()
        }
    }

    @Suppress("DEPRECATION")
    private fun sampleWindow() {
        if (!canNotify() || !isUnlocked()) {
            stop("已锁屏或采集通知已关闭，读屏已停止")
            return
        }
        val token = readToken ?: return
        val pkg = target ?: return
        if (round?.accepts(host?.captureSessionId, pkg, host?.autoCapture) != true) return stop(null)
        // An outgoing window can send the last content event during a task transition.
        // Resolve the foreground window before binding BOTH the tree and the screenshot.
        val activeWindow = activeWindowFor(pkg)
        if (activeWindow != null && activeWindow != eventWindow) {
            eventWindow = activeWindow
            pageRevision++
        }
        val window = eventWindow
        val revision = pageRevision
        val content = contentRevision
        val auto = automatic
        val currentRound = round ?: return
        val wechatNames = if (auto && pkg == WECHAT) host?.autoCapture?.wechatMiniPrograms.orEmpty() else emptySet()
        val stillActive: () -> Boolean = {
            readToken == token && eventWindow == window &&
                currentRound.accepts(host?.captureSessionId, pkg, host?.autoCapture)
        }
        val samePage: () -> Boolean = { stillActive() && revision == pageRevision && content == contentRevision }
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
                                        pkg, bounds, skipPasswordWindows = true,
                                        windowCoordinates = area != null && Build.VERSION.SDK_INT >= 34,
                                    )
                                    val tree = reader.read(root, samePage)
                                    passwordWindow = reader.containsPassword || reader.sensitive
                                    val summary = tree?.root?.let(::previewSummary)
                                    if (tree != null && summary != null &&
                                        (observed == null || confirmWindow(observed, window, bounds, samePage))
                                    ) {
                                        frame = CaptureFrame(tree, capturedAt, summary)
                                        fingerprint = frameKey(window, observed ?: AutoTarget(pkg), tree)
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
                passwordWindow = true
            } finally {
                handler.post deliver@{
                    if (token != readToken) return@deliver
                    if (passwordWindow || (relevant && auto && pkg == WECHAT && observed == null && samePage())) {
                        stop("页面受保护，已停止读屏")
                        return@deliver
                    }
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
                        if (relevant && isForegroundPage()) {
                            if (captured == null || stamp == null) {
                                if (!auto) host?.onManualFrame(null)
                            } else if (currentRound.distinct(stamp, screenshot.png != null)) {
                                // 连续静止/弹窗浮层去重：忽略纯数字倒计时抖动，8 秒内同内容不重复落盘连拍
                                val sig = treeContentSignature(captured.tree.root)
                                val nowMs = SystemClock.uptimeMillis()
                                val duplicateStatic = sig.isNotEmpty() &&
                                    sig == lastDeliveredTreeSignature &&
                                    (nowMs - lastDeliveredAtMs) < 8_000L
                                if (!duplicateStatic) {
                                    lastDeliveredTreeSignature = sig
                                    lastDeliveredAtMs = nowMs
                                    deliveredPagesCount++
                                    checklistOverlay.updateCount(deliveredPagesCount)
                                    captured.tree.readScreenshot = screenshot
                                    captured.tree.round = currentRound
                                    captured.tree.mayPublish = { samePage() && isUnlocked() && canNotify() }
                                    if (!auto) host?.onManualFrame(captured)
                                    else if (resolved != null) host?.onAutomaticFrame(resolved, captured, "$stamp:${screenshot.png != null}", samePage)
                                }
                            }
                        }
                        if (token == readToken) postSample()
                    }
                    when {
                        !supportsScreenshot() -> publish(ReadScreenshot(ReadScreenshotStatus.API_UNAVAILABLE))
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
    private fun accessibilityEnabled(): Boolean? = runCatching {
        val value = android.provider.Settings.Secure.getString(
            contentResolver, android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        )
        val self = android.content.ComponentName(this, CaptureService::class.java)
        value.orEmpty().split(':').any { android.content.ComponentName.unflattenFromString(it) == self }
    }.getOrNull()

    private fun logReadState(event: String, enabled: Boolean? = accessibilityEnabled()) {
        android.util.Log.i(
            "EmptorCap",
            "event=$event enabled=$enabled reading=$isReading desired=${host?.desiredRead != null}",
        )
    }

    private fun disconnect() {
        val enabled = accessibilityEnabled()
        logReadState("disconnect", enabled)
        round?.invalidate()
        singleCapture.cancel()
        if (live === this) live = null
        host?.let { owner ->
            if (owner.captureService === this) {
                val state = readDisconnect(enabled)
                stop(state.message)
                owner.captureService = null
            }
        }
        if (receiverRegistered) {
            unregisterReceiver(screenOff)
            receiverRegistered = false
        }
    }

    private fun scheduleLeaveStop(reason: String) {
        pendingLeaveReason = reason
        handler.removeCallbacks(leaveStop)
        handler.postDelayed(leaveStop, LEAVE_STOP_GRACE_MS)
    }

    @Suppress("DEPRECATION")
    private fun currentActivePackage(): String = runCatching {
        val root = rootInActiveWindow ?: return@runCatching ""
        try {
            root.packageName?.toString().orEmpty()
        } finally {
            root.recycle()
        }
    }.getOrDefault("")

    private fun isTransientOverlayPackage(pkg: String): Boolean {
        if (pkg.isBlank()) return true
        val low = pkg.lowercase()
        return low == "android" ||
            low == "com.android.systemui" ||
            low.contains("inputmethod") ||
            low.contains(".ime") ||
            low.contains("sogou") ||
            low.contains("gboard") ||
            low.contains("iflytek") ||
            low.contains("miui.freeform") ||
            low.contains("miui.notification") ||
            low.contains("securitycenter") ||
            low.contains("permissioncontroller")
    }

    private fun treeContentSignature(root: CaptureNode): String {
        val collected = LinkedHashSet<String>()
        fun walk(node: CaptureNode) {
            if (collected.size >= 30) return
            val raw = node.text.ifBlank { node.desc }.trim()
            if (raw.length >= 2) {
                val normalized = raw.replace(Regex("""\d{1,2}:\d{2}(?::\d{2})?"""), "")
                    .replace(Regex("""\s+"""), " ")
                    .trim()
                if (normalized.length >= 2) collected.add(normalized)
            }
            for (c in node.children) walk(c)
        }
        walk(root)
        return collected.joinToString("|")
    }

    companion object {
        /** Process-wide handle; survives the case where the service binds before Application.onCreate. */
        @Volatile
        var live: CaptureService? = null

        private const val LEAVE_STOP_GRACE_MS = 3_500L
        private const val ENTER_TRANSITION_GRACE_MS = 2_000L
        internal const val EXTRA_TOKEN = "com.emptor.collect.READ_TOKEN"
        internal const val EXTRA_PROMPT = "com.emptor.collect.CHECKLIST_PROMPT"
        private const val CHANNEL = "capture-session"
        private const val NOTIFICATION_ID = 1
        private const val ACTIVE_EVENTS = AccessibilityEvent.TYPE_WINDOWS_CHANGED or
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or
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

/** 跨应用随身核对通知按钮：一键把当前会话待确认问法复制到剪贴板，逛电商找客服直接粘贴。 */
class CopyPromptReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val prompt = intent.getStringExtra(CaptureService.EXTRA_PROMPT)?.trim().orEmpty()
        if (prompt.isEmpty()) return
        val cm = context.getSystemService(android.content.ClipboardManager::class.java)
        cm?.setPrimaryClip(android.content.ClipData.newPlainText("交易有据待核问法", prompt))
        android.widget.Toast.makeText(context, "已复制待核问法，可直接发客服", android.widget.Toast.LENGTH_SHORT).show()
    }
}

private fun nodeText(node: CaptureNode): Sequence<String> = sequence {
    for (value in listOf(node.text, node.desc)) {
        if (value.isNotBlank()) yield(value)
    }
    for (child in node.children) yieldAll(nodeText(child))
}

private fun previewSummary(root: CaptureNode): String? {
    val text = nodeText(root).distinct()
    if (navigationOnly(text)) return null
    return redactPreview(text.take(12).joinToString("\n"))
        .lineSequence().filter(String::isNotBlank).take(3).joinToString("\n") { it.take(100) }
        .takeIf(String::isNotBlank)
}
