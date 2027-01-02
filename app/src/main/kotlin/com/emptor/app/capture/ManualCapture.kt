package com.emptor.app.capture

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.emptor.app.EmptorApplication
import com.emptor.app.entry.AutoReadPrefs
import com.emptor.collect.capture.CaptureBundle
import com.emptor.collect.capture.CaptureBundleWriter
import com.emptor.collect.capture.SystemScreenshot
import com.emptor.collect.capture.SystemScreenshotObserver
import com.emptor.collect.service.AutoTarget
import com.emptor.collect.service.CaptureFrame
import com.emptor.collect.service.CaptureService
import com.emptor.collect.service.DesiredRead
import com.emptor.collect.service.ScreenCaptureService
import com.emptor.collect.service.isExternalAppPackage
import com.emptor.engine.api.EngineResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.Collections
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit

/** Process-owned manual capture; the user chooses the target and confirms each saved page. */
class ManualCapture(private val app: EmptorApplication) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val gate = ScreenCaptureService(CaptureBundleWriter(File(app.filesDir, "engine")))
    private var sessionId: String? = null
    private var previewSessionId: String? = null
    private var window: ScreenCaptureService.ReadWindow? = null
    private var target: String? = null
    private var watch: Job? = null

    /** 服务被系统重建后的自动续采；用户主动停止时取消。 */
    private var recovery: Job? = null
    private var generation = 0L
    private var autoWindow: ScreenCaptureService.ReadWindow? = null
    private var lastAutoKey: String? = null
    var autoSavedRevision by mutableStateOf(0L)
        private set
    private val flagMutex = Mutex()

    /**
     * 边采边写：每读到一页就排进单线程队列落盘。
     *
     * 读屏服务会被系统随时解绑（小米尤其明显），如果页面只存在内存里，服务一断就全丢。
     * 先写盘、保存时只做「确认」，断线也不影响已经读到的材料。
     */
    private val writeQueue = Executors.newSingleThreadExecutor()
    private val writeJobs = Collections.synchronizedList(mutableListOf<Future<Boolean>>())
    private val persisted = Collections.synchronizedSet(mutableSetOf<Long>())
    private var savedPages by mutableStateOf(0)
    private var failedPages by mutableStateOf(0)
    val pageProgress: CapturePageProgress get() = CapturePageProgress(pages.size, savedPages, failedPages)
    var recovering by mutableStateOf(false)
        private set
    var recoveryNeedsSettings by mutableStateOf(false)
        private set
    var lastSampleEmpty by mutableStateOf(false)
        private set

    private suspend fun setReadFlag(id: String, enabled: Boolean): EngineResult<Unit> =
        flagMutex.withLock { withContext(Dispatchers.IO) { app.engine.setScreenRead(id, enabled) } }
    var frame by mutableStateOf<CaptureFrame?>(null)
        private set

    /** 选中的目标应用；界面与 adb 调试广播共用这一个值，免得两边显示不一致。 */
    var selectedTarget by mutableStateOf(AutoReadPrefs.target(app) ?: "com.android.chrome")
        private set

    /** 换目标应用时同时记下来，重启 App 或换会话后不用每次重选。 */
    fun selectTarget(packageName: String) {
        selectedTarget = packageName
        // 选「其他」时这里是空串，别把空值记成上次的选择。
        if (packageName.isNotBlank()) AutoReadPrefs.saveTarget(app, packageName)
    }
    var reading by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var watching by mutableStateOf(false)
        private set
    var notice by mutableStateOf<String?>(null)
        private set

    /** 截图自动读取收到的图；不自动入库，等用户回来点「提交这 N 张」。 */
    var shots by mutableStateOf<List<SystemScreenshot>>(emptyList())
        private set

    /** A return to the app is only routed to preview for the same active manual capture. */
    fun hasReturnableCapture(id: String?): Boolean = id != null && id == sessionId &&
        id == previewSessionId && (reading || recovering || recoveryNeedsSettings || busy || pages.isNotEmpty() || shots.isNotEmpty())

    private val pauseGate = AutoCapturePauseGate()

    fun bind(id: String?) {
        if (sessionId == id) return
        stop()
        // P0-01：切换/新建/恢复交易时默认保持暂停态，只有用户在该交易里明确点击开始监听才解除。
        pauseGate.bind(id)
        autoSuspended = pauseGate.autoSuspended
        autoWindow = null
        lastAutoKey = null
        previewSessionId = null
        sessionId = id
        gate.onSessionChanged(id)
        window = null
        target = null
        frame = null
        pages = emptyList()
        pageScreenshots = emptyMap()
        shots = emptyList()
        persisted.clear()
        writeJobs.clear()
        savedPages = 0
        failedPages = 0
        lastSampleEmpty = false
        notice = null
    }

    fun start(id: String, pkg: String) {
        if (reading || busy) return
        bind(id)
        // 用户在这笔交易里明确点了开始监听：解除目录暂停态，后续自动采集只写这笔。
        pauseGate.start(id)
        autoSuspended = pauseGate.autoSuspended
        if ((pages.isNotEmpty() || shots.isNotEmpty()) && target != pkg) {
            notice = "请先保存已读材料，再切换目标应用。"
            return
        }
        if (!isExternalAppPackage(pkg, app.packageName) || pkg == "com.android.systemui" || pkg == "android") {
            notice = "请选择有效的目标应用"
            return
        }
        recovery?.cancel()
        recovery = null
        recovering = false
        recoveryNeedsSettings = false
        app.desiredRead = null
        busy = true
        val attempt = ++generation
        scope.launch {
            try {
                var waited = 0
                while (app.captureService == null && waited < 2500) {
                    kotlinx.coroutines.delay(150)
                    waited += 150
                    if (sessionId != id || generation != attempt) return@launch
                }
                val connected = app.captureService
                if (connected == null) {
                    notice = "读屏服务尚未连接，请在系统无障碍设置开启「交易有据」，回来后点击开始监听。"
                    return@launch
                }
                if (!connected.canNotify()) {
                    notice = "请允许采集通知，才能开启读屏"
                    return@launch
                }
                val result = setReadFlag(id, true)
                if (sessionId != id || generation != attempt) {
                    if (result is EngineResult.Ok) setReadFlag(id, false)
                    return@launch
                }
                if (result !is EngineResult.Ok) {
                    notice = "无法开启当前会话的读屏"
                    return@launch
                }
                if (window == null || target != pkg) {
                    window = gate.start(id)
                    frame = null
                    pages = emptyList()
                    pageScreenshots = emptyMap()
                    persisted.clear()
                    writeJobs.clear()
                    savedPages = 0
                    failedPages = 0
                    lastSampleEmpty = false
                }
                previewSessionId = id
                this@ManualCapture.target = pkg
                app.desiredRead = DesiredRead(id, pkg, automatic = false)
                val svc = app.captureService
                if (svc == null) {
                    recovering = true
                    notice = "读屏服务正在重新连接，已读材料保留。"
                    scheduleRecovery()
                    return@launch
                }
                svc.begin(pkg)
                reading = true
                notice = "请切换到目标应用，浏览要采集的页面，再返回这里预览。"
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (sessionId == id && generation == attempt) {
                    app.desiredRead = null
                    val svc = app.captureService
                    if (svc?.isReading == true) svc.stop("读屏启动失败，请检查系统权限")
                    else onStopped("读屏启动失败，请检查系统权限")
                    setReadFlag(id, false)
                }
            } finally { busy = false }
        }
    }

    var pageScreenshots by mutableStateOf<Map<Long, String>>(emptyMap())
        private set

    /** 本次监听读到的页面；去重后攒着，用户点「保存本次所有材料」才一起入库并停止。 */
    var pages by mutableStateOf<List<CaptureFrame>>(emptyList())
        private set

    /**
     * P0-01：默认暂停、返回目录即暂停自动采集。没有明确目标交易或尚未在当前交易点开始监听时，
     * 新页面带来的材料与任务增量必须为 0；在当前交易显式点开始监听（[start]）后才解除暂停。
     */
    var autoSuspended by mutableStateOf(true)
        private set

    fun pauseAutoReading() {
        if (autoSuspended) return
        pauseGate.pauseOnDirectory()
        autoSuspended = pauseGate.autoSuspended
        autoWindow = null
        lastAutoKey = null
        notice = "已回到交易目录，自动读取已暂停；进入交易并开始监听后才会继续。"
    }

    fun onFrame(value: CaptureFrame?) {
        if (!reading || busy) return
        lastSampleEmpty = value == null
        if (value == null) return
        frame = value
        // The short preview can be identical while SKU, offer, or lower-page text differs.
        // Only identical adjacent full trees are redundant, not identical preview strings.
        if (isDistinctSnapshot(pages.lastOrNull(), value) && value.capturedAt !in persisted) {
            pages = pages + value
            enqueueWrite(value)
        }
    }

    /** 把一页排进写盘队列；同一页（capturedAt 相同）只写一次。 */
    private fun enqueueWrite(page: CaptureFrame) {
        val active = window ?: return
        val pkg = target ?: return
        if (!persisted.add(page.capturedAt)) return
        writeJobs += writeQueue.submit<Boolean> {
            val bundle = try {
                gate.onTreeCaptured(active, pkg, page.capturedAt, page.tree)
            } catch (_: Exception) {
                null
            }
            val saved = bundle != null
            val screenshotPath = bundle?.file?.let { metaFile ->
                runCatching {
                    val rel = org.json.JSONObject(metaFile.readText(Charsets.UTF_8)).optString("screenshot_path")
                    if (rel.isNotBlank()) {
                        val file = File(File(app.filesDir, "engine"), rel)
                        file.takeIf { it.exists() && it.length() > 0L }?.absolutePath
                    } else null
                }.getOrNull()
            }
            scope.launch {
                if (window === active) {
                    if (saved) savedPages += 1 else failedPages += 1
                    if (screenshotPath != null) {
                        pageScreenshots = pageScreenshots + (page.capturedAt to screenshotPath)
                    }
                }
            }
            saved
        }
    }

    fun stop() {
        recovery?.cancel()
        recovery = null
        recovering = false
        recoveryNeedsSettings = false
        app.desiredRead = null
        if ((app.captureService ?: CaptureService.live)?.isReading == true) (app.captureService ?: CaptureService.live)?.stop()
        else onStopped(null)
    }

    fun onStopped(reason: String?, recover: Boolean = false) {
        generation++
        val wasActive = window != null
        val id = sessionId
        watch?.cancel()
        watch = null
        watching = false
        // Keep pending screenshots and pages across a service rebuild.
        autoWindow = null
        lastAutoKey = null
        reading = false
        recovering = false
        recoveryNeedsSettings = false
        // 不清 pages / window / target：读屏被系统解绑时，已经写盘的页还要能保存
        if (wasActive && id != null) scope.launch {
            setReadFlag(id, false)
        }
        if (!recover || !wasActive || app.desiredRead?.automatic != false) {
            recovery?.cancel()
            recovery = null
            if (!recover) app.desiredRead = null
            if (reason != null) notice = reason
            else if (pages.isNotEmpty() || shots.isNotEmpty()) notice = "读屏已暂停，本次已采材料仍可保存"
            else notice = "读屏已停止"
            return
        }
        // 系统重启了无障碍服务：用户不用重来，这里等它回来并续上。
        recovering = true
        notice = "读屏服务已断开，正在等待恢复；已读材料保留。"
        scheduleRecovery()
    }

    /**
     * 等被系统重建的无障碍服务回来。
     *
     * 小米会在切前台、权限弹窗、甚至 `uiautomator dump` 时把服务销毁重建，重建后旧代码会直接
     * 停在「已停止」。15 秒后显示设置入口，但不丢失用户的恢复意图；
     * C 的 onReadStarted 回调可在任意时刻恢复同一会话。
     */
    private fun scheduleRecovery() {
        val id = sessionId ?: return
        recovery?.cancel()
        recovery = scope.launch {
            val deadline = System.currentTimeMillis() + 15_000
            while (System.currentTimeMillis() < deadline) {
                if (app.desiredRead?.sessionId != id) return@launch
                val svc = app.captureService
                if (svc != null && svc.isReading && !busy) {
                    val desired = app.desiredRead
                    if (desired != null) onReadStarted(desired)
                    return@launch
                }
                kotlinx.coroutines.delay(200)
            }
            if (app.desiredRead?.sessionId != id) return@launch
            recovering = false
            recoveryNeedsSettings = true
            notice = "读屏尚未恢复：请到无障碍设置重新开启服务。恢复后会继续本次监听，也可先保存已读材料。"
        }
    }

    /** C reports every successful begin, including a reconnect after the 15-second UI timeout. */
    fun onReadStarted(desired: DesiredRead) {
        if (!matchesManualRead(desired.sessionId, desired.target, desired.automatic, sessionId, target, window != null)) return
        if (app.desiredRead != desired || reading || busy || (!recovering && !recoveryNeedsSettings)) return
        recovery?.cancel()
        recovery = null
        recovering = false
        recoveryNeedsSettings = false
        reading = true
        notice = "读屏已恢复，继续浏览并回来预览"
        val id = sessionId ?: return
        val attempt = generation
        scope.launch {
            val result = try { setReadFlag(id, true) }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { EngineResult.Err("E_INVALID_ACTION", "读屏状态同步失败") }
            if (generation != attempt || sessionId != id || app.desiredRead != desired) return@launch
            if (result !is EngineResult.Ok) {
                notice = "读屏恢复后未能同步交易状态，请重新开启监听。"
                (app.captureService ?: CaptureService.live)?.stop(notice)
            }
        }
    }

    /**
     * 保存本次监听读到的**所有**页面，然后停止监听。
     *
     * 只存最后一页会丢东西：用户常常先看商品页、再滑到规格/评价，滑的过程里每一页都采样过，
     * 只有一起入库、只跑一次核对，材料之间才谈得上对照。
     */
    fun saveAll(onSaved: (String) -> Unit) {
        val id = sessionId ?: return
        val active = window ?: return
        if (target == null || busy) return
        val batch = pages.ifEmpty { listOfNotNull(frame) }
        if (batch.isEmpty() && shots.isEmpty()) {
            notice = "还没有读到页面，先切到目标应用浏览一下"
            return
        }
        // 断线前最后一帧可能没来得及入队，这里补上
        batch.forEach { if (!persisted.contains(it.capturedAt)) enqueueWrite(it) }
        // 等系统截图时也要能存：先取消等待，否则两个按钮会一起变灰
        watch?.cancel()
        watch = null
        watching = false
        busy = true
        // Freeze this round before waiting for writes; a late service callback cannot add pages.
        stop()
        scope.launch {
            try {
                val pending = synchronized(writeJobs) { writeJobs.toList() }
                val results = withContext(Dispatchers.IO) {
                    pending.map { runCatching { it.get(20, TimeUnit.SECONDS) }.getOrDefault(false) }
                }
                val saved = results.count { it }
                var shotSaved = 0
                val pendingShots = shots
                if (pendingShots.isNotEmpty()) {
                    withContext(Dispatchers.IO) {
                        pendingShots.forEach { shot ->
                            if (gate.onScreenshotCaptured(active, app.contentResolver, shot) != null) shotSaved++
                        }
                    }
                }
                if (sessionId != id) return@launch
                if (saved == 0 && shotSaved == 0) {
                    notice = "采集没能写进材料目录，请重新读取"
                    return@launch
                }
                shots = emptyList()
                stop()
                pages = emptyList()
                pageScreenshots = emptyMap()
                frame = null
                persisted.clear()
                writeJobs.clear()
                savedPages = 0
                failedPages = 0
                window = null
                notice = buildString {
                    append("已保存本次 ")
                    if (saved > 0) append("$saved 页材料")
                    if (saved > 0 && shotSaved > 0) append(" + ")
                    if (shotSaved > 0) append("$shotSaved 张截图")
                    val failed = results.count { !it } + pendingShots.size - shotSaved
                    if (failed > 0) append("；另有 $failed 项未能写入，请重读或补充截图")
                    append("，回到会话选择材料后发送")
                }
                onSaved(id)
            } catch (_: Exception) {
                notice = "保存读屏材料失败，请重试"
            } finally { busy = false }
        }
    }

    /**
     * 截图自动读取：开始收图，但**不**逐张入库。
     *
     * 截图是「多张一起看」的材料（商品页 + 规格 + 聊天），逐张提交会让每张都单独跑一遍模型、
     * 还看不到彼此之间的矛盾。所以这里只把图攒起来，等用户回到 App 点「提交这 N 张」再一起入库。
     */
    fun watchScreenshot() {
        val id = sessionId ?: return
        if (window == null) return
        if (!reading || busy || watching) return
        if (!SystemScreenshotObserver.hasFullImageAccess(app)) {
            notice = "需要完整照片权限；也可以直接选图导入。"; return
        }
        watching = true
        notice = "去截你要核对的页面，可以连截多张；回来点「提交这 N 张」。"
        watch = scope.launch {
            val observer = SystemScreenshotObserver(app.contentResolver)
            while (isActive && watching) {
                val shot = observer.awaitNext() ?: break
                if (!reading || sessionId != id || (app.captureService ?: CaptureService.live)?.isReading != true) break
                shots = shots + shot
                notice = "已收到 ${shots.size} 张，继续截或回来提交。"
            }
            watching = false
            watch = null
            notice = if (shots.isEmpty()) "没有收到系统截图，可手动选图导入"
            else "已收到 ${shots.size} 张，点「提交这 ${shots.size} 张」加入会话"
        }
    }

    /** 把攒下的截图一次入库；只触发一次核对，材料之间才有对照。 */
    fun submitShots(onSaved: (String) -> Unit) {
        val id = sessionId ?: return
        val active = window ?: return
        if (busy) return
        val batch = shots
        if (batch.isEmpty()) return
        watch?.cancel()
        watch = null
        watching = false
        busy = true
        scope.launch {
            try {
                var saved = 0
                withContext(Dispatchers.IO) {
                    batch.forEach { shot ->
                        if (gate.onScreenshotCaptured(active, app.contentResolver, shot) != null) saved++
                    }
                }
                shots = emptyList()
                if (saved == 0) { notice = "截图没能入库，请重试"; return@launch }
                notice = "已保存 $saved 张截图，回到会话选择材料后发送"
                watch = null
                stop()
                onSaved(id)
            } catch (_: Exception) {
                notice = "提交截图失败，请重试"
            } finally { busy = false }
        }
    }

    fun cancelShots() {
        watch?.cancel()
        watch = null
        watching = false
        val n = shots.size
        shots = emptyList()
        notice = if (n > 0) "已清空 $n 张截图" else "已停止收集截图"
    }

    /**
     * 自动读取：用户显式打开开关后，切到目标应用就由系统事件推来一页。
     * 仅本地暂存。回到会话后由用户选择批次并明确发送，采集回调不启动模型任务。
     */
    fun onAutoFrame(
        target: AutoTarget,
        frame: CaptureFrame,
        fingerprint: String,
        stillActive: () -> Boolean = { true },
    ) {
        val id = sessionId ?: return
        if (!pauseGate.canAccept(id, stillActive())) return
        if (fingerprint == lastAutoKey) return
        lastAutoKey = fingerprint
        val window = autoWindow ?: gate.start(id).also { autoWindow = it }
        scope.launch {
            val saved = try {
                withContext(Dispatchers.IO) {
                    if (!stillActive()) return@withContext null
                    gate.onTreeCaptured(window, target.pkg, frame.capturedAt, frame.tree)
                }
            } catch (_: java.io.IOException) {
                null
            }
            if (sessionId != id) return@launch
            if (saved != null) autoSavedRevision++
            if (autoWindow !== window || !pauseGate.canAccept(id, stillActive())) return@launch
            if (saved == null) {
                if (lastAutoKey == fingerprint) lastAutoKey = null
                notice = "这一页未保存，请重新采集。"
            } else {
                notice = "已保存到本地，回到会话选择材料后发送。"
            }
        }
    }

    /** C 报告自动采集被暂停（目标切换/服务停止）；同步 UI 状态，不把后续页面归给旧交易。 */
    fun onAutoPaused() {
        autoWindow = null
        lastAutoKey = null
        if (!autoSuspended && (reading || pages.isNotEmpty() || shots.isNotEmpty())) {
            notice = "自动读取已暂停；已读材料保留，可回交易保存。"
        }
    }
}

/**
 * P0-01 自动采集暂停门禁的纯状态校验（与 [ManualCapture] 的 `autoSuspended` 转换规则一致）：
 * 默认暂停；切换/新建/恢复交易与返回目录均进入暂停态；只有在该交易显式开始监听后才放行。
 */
internal class AutoCapturePauseGate(
    sessionId: String? = null,
    autoSuspended: Boolean = true,
) {
    var sessionId: String? = sessionId
        private set
    var autoSuspended: Boolean = autoSuspended
        private set

    fun bind(id: String?) {
        if (sessionId == id) return
        autoSuspended = true
        sessionId = id
    }

    fun start(id: String) {
        bind(id)
        autoSuspended = false
    }

    fun pauseOnDirectory() {
        autoSuspended = true
    }

    fun canAccept(targetSessionId: String?, stillActive: Boolean): Boolean =
        !targetSessionId.isNullOrBlank() && targetSessionId == sessionId && !autoSuspended && stillActive
}
