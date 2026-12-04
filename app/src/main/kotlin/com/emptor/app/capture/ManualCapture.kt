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
        id == previewSessionId && (reading || busy || pages.isNotEmpty() || shots.isNotEmpty())

    fun bind(id: String?) {
        if (sessionId == id) return
        stop()
        previewSessionId = null
        sessionId = id
        gate.onSessionChanged(id)
        notice = null
    }

    fun start(id: String, pkg: String) {
        if (reading || busy) return
        recovery?.cancel()
        recovery = null
        bind(id)
        // 先把「要读什么」登记下来：系统在这几秒里重建无障碍服务时，新实例会照这个需求直接续上，
        // 不会因为这次点击把正在进行的监听清掉（那就是「一按开始又莫名结束」的来源）。
        app.desiredRead = DesiredRead(id, pkg, automatic = false)
        busy = true
        val attempt = ++generation
        scope.launch {
            // 切换页面时系统可能重建无障碍服务；等它回来再开，不要立即失败。
            var svc = app.captureService ?: CaptureService.live
            var waited = 0
            while (svc == null && waited < 2500) {
                kotlinx.coroutines.delay(150)
                waited += 150
                svc = app.captureService ?: CaptureService.live
            }
            if (svc == null) {
                app.desiredRead = null
                notice = "读屏服务还没有连上：到系统设置的无障碍里把「交易有据」关掉再打开，然后回来重试。"
                busy = false
                return@launch
            }
            if (!svc.canNotify()) {
                app.desiredRead = null
                notice = "请允许采集通知，才能开启读屏"
                busy = false
                return@launch
            }
            if (!isExternalAppPackage(pkg, app.packageName) || pkg == "com.android.systemui" || pkg == "android") {
                app.desiredRead = null
                notice = "请选择有效的目标应用"
                busy = false
                return@launch
            }
            try {
                val result = setReadFlag(id, true)
                if (sessionId != id || generation != attempt || (app.captureService ?: CaptureService.live) !== svc) {
                    // 服务在这几秒里被重建过：desiredRead 还留着，新实例会自己把读屏续上。
                    if (result is EngineResult.Ok) setReadFlag(id, false)
                    return@launch
                }
                if (result !is EngineResult.Ok) {
                    app.desiredRead = null
                    notice = "无法开启当前会话的读屏"
                    return@launch
                }
                window = gate.start(id)
                previewSessionId = id
                this@ManualCapture.target = pkg
                frame = null
                pages = emptyList()
                persisted.clear()
                savedPages = 0
                svc.begin(pkg)
                reading = true
                notice = "请切换到目标应用，浏览要采集的页面，再返回这里预览。"
            } catch (_: Exception) {
                app.desiredRead = null
                if (svc.isReading) svc.stop("读屏启动失败，请检查系统权限")
                else onStopped("读屏启动失败，请检查系统权限")
                setReadFlag(id, false)
            } finally { busy = false }
        }
    }

    /** 本次监听读到的页面；去重后攒着，用户点「保存本次所有材料」才一起入库并停止。 */
    var pages by mutableStateOf<List<CaptureFrame>>(emptyList())
        private set

    fun onFrame(value: CaptureFrame?) {
        if (!reading || busy || value == null) return
        frame = value
        if (pages.lastOrNull()?.summary != value.summary) {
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
            val saved = try {
                gate.onTreeCaptured(active, pkg, page.capturedAt, page.tree) != null
            } catch (_: Exception) {
                false
            }
            if (saved) scope.launch { savedPages += 1 }
            saved
        }
    }

    fun stop() {
        recovery?.cancel()
        recovery = null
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
        shots = emptyList()
        autoWindow = null
        lastAutoKey = null
        reading = false
        // 不清 pages / window / target：读屏被系统解绑时，已经写盘的页还要能保存
        if (wasActive && id != null) scope.launch {
            setReadFlag(id, false)
        }
        if (!recover) {
            recovery?.cancel()
            recovery = null
            app.desiredRead = null
            if (reason != null) notice = reason
            else if (pages.isNotEmpty()) notice = "读屏已暂停，已读的 ${pages.size} 页仍可保存"
            return
        }
        // 系统重启了无障碍服务：用户不用重来，这里等它回来并续上。
        notice = "读屏被系统重启，正在自动恢复…"
        scheduleRecovery()
    }

    /**
     * 等被系统重建的无障碍服务回来。
     *
     * 小米会在切前台、权限弹窗、甚至 `uiautomator dump` 时把服务销毁重建，重建后旧代码会直接
     * 停在「已停止」。这里最多等 15 秒：服务回来（服务侧会按 desiredRead 自己 begin）就接着采，
     * 等不到再让用户手动重开。
     */
    private fun scheduleRecovery() {
        val id = sessionId ?: return
        recovery?.cancel()
        recovery = scope.launch {
            val deadline = System.currentTimeMillis() + 15_000
            while (System.currentTimeMillis() < deadline) {
                if (app.desiredRead?.sessionId != id) return@launch
                val svc = app.captureService ?: CaptureService.live
                if (svc != null && svc.isReading) {
                    setReadFlag(id, true)
                    reading = true
                    notice = "读屏已自动恢复，继续浏览并回来预览"
                    return@launch
                }
                kotlinx.coroutines.delay(200)
            }
            if (app.desiredRead?.sessionId != id) return@launch
            notice = "读屏没有自动恢复：到系统设置的无障碍里关掉「交易有据」再打开，然后回来点「开始监听」。"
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
        val pkg = target ?: return
        if (busy) return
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
                frame = null
                persisted.clear()
                savedPages = 0
                notice = buildString {
                    append("已保存本次 ")
                    if (saved > 0) append("$saved 页材料")
                    if (saved > 0 && shotSaved > 0) append(" + ")
                    if (shotSaved > 0) append("$shotSaved 张截图")
                    append("，开始核对")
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
            else "已收到 ${shots.size} 张，点「提交这 ${shots.size} 张」核对"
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
                notice = "已提交 $saved 张截图，开始核对"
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
     * 同一页（指纹相同）只存一次；存完直接跑一次核对，让结论自己出来。
     */
    fun onAutoFrame(target: AutoTarget, frame: CaptureFrame, fingerprint: String) {
        val id = sessionId ?: return
        if (fingerprint == lastAutoKey) return
        lastAutoKey = fingerprint
        val window = autoWindow ?: gate.start(id).also { autoWindow = it }
        scope.launch {
            val saved = withContext(Dispatchers.IO) {
                gate.onTreeCaptured(window, target.pkg, frame.capturedAt, frame.tree)
            }
            if (saved == null) { notice = "自动读取：这一页没能存下来"; return@launch }
            notice = "自动读取：已存下一页，正在核对"
            withContext(Dispatchers.IO) { app.engine.analyzeCapturedMaterials(id) }
            notice = "自动读取：已存下一页并核对完"
        }
    }
}
