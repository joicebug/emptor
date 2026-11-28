package com.emptor.app.capture

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.emptor.app.EmptorApplication
import com.emptor.collect.capture.CaptureBundle
import com.emptor.collect.capture.CaptureBundleWriter
import com.emptor.collect.capture.SystemScreenshotObserver
import com.emptor.collect.service.CaptureFrame
import com.emptor.collect.service.ScreenCaptureService
import com.emptor.collect.service.isExternalAppPackage
import com.emptor.engine.api.EngineResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

/** Process-owned manual capture; the user chooses the target and confirms each saved page. */
class ManualCapture(private val app: EmptorApplication) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val gate = ScreenCaptureService(CaptureBundleWriter(File(app.filesDir, "engine")))
    private var sessionId: String? = null
    private var window: ScreenCaptureService.ReadWindow? = null
    private var target: String? = null
    private var watch: Job? = null
    private var generation = 0L
    private val flagMutex = Mutex()

    private suspend fun setReadFlag(id: String, enabled: Boolean): EngineResult<Unit> =
        flagMutex.withLock { withContext(Dispatchers.IO) { app.engine.setScreenRead(id, enabled) } }
    var frame by mutableStateOf<CaptureFrame?>(null)
        private set
    var reading by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var watching by mutableStateOf(false)
        private set
    var notice by mutableStateOf<String?>(null)
        private set

    fun bind(id: String?) {
        if (sessionId == id) return
        stop()
        sessionId = id
        gate.onSessionChanged(id)
        notice = null
    }

    fun start(id: String, pkg: String) {
        if (reading || busy) return
        bind(id)
        val service = app.captureService
        if (service == null) { notice = "请先在无障碍设置启用正式版读屏"; return }
        if (!service.canNotify()) { notice = "请允许采集通知，才能开启读屏"; return }
        if (!isExternalAppPackage(pkg, app.packageName) || pkg == "com.android.systemui" || pkg == "android") {
            notice = "请选择有效的目标应用"; return
        }
        busy = true
        val attempt = ++generation
        scope.launch {
            try {
                val result = setReadFlag(id, true)
                if (sessionId != id || generation != attempt || app.captureService !== service) {
                    if (result is EngineResult.Ok) setReadFlag(id, false)
                    return@launch
                }
                if (result !is EngineResult.Ok) { notice = "无法开启当前会话的读屏"; return@launch }
                window = gate.start(id)
                target = pkg
                frame = null
                service.begin(pkg)
                reading = true
                notice = "请切换到目标应用，浏览要采集的页面，再返回这里预览。"
            } catch (_: Exception) {
                if (service.isReading) service.stop("读屏启动失败，请检查系统权限")
                else onStopped("读屏启动失败，请检查系统权限")
                setReadFlag(id, false)
            } finally { busy = false }
        }
    }

    fun onFrame(value: CaptureFrame?) {
        if (reading && !busy) frame = value
    }

    fun stop() {
        if (app.captureService?.isReading == true) app.captureService?.stop()
        else onStopped(null)
    }

    fun onStopped(reason: String?) {
        generation++
        val wasActive = window != null
        val id = sessionId
        watch?.cancel()
        watch = null
        watching = false
        gate.stop()
        window = null
        target = null
        reading = false
        frame = null
        if (wasActive && id != null) scope.launch {
            setReadFlag(id, false)
        }
        if (reason != null) notice = reason
    }

    fun save(onSaved: (String) -> Unit) {
        val id = sessionId ?: return
        val snapshot = frame ?: return
        val active = window ?: return
        val pkg = target ?: return
        if (busy || !reading) return
        // 等系统截图时也要能存：先取消等待，否则两个按钮会一起变灰
        watch?.cancel()
        watch = null
        watching = false
        busy = true
        scope.launch {
            try {
                val saved = withContext(Dispatchers.IO) {
                    gate.onTreeCaptured(active, pkg, snapshot.capturedAt, snapshot.tree)
                }
                finishSave(id, saved, onSaved)
            } catch (_: Exception) {
                notice = "保存读屏材料失败，请重试"
            } finally { busy = false }
        }
    }

    fun watchScreenshot(onSaved: (String) -> Unit) {
        val id = sessionId ?: return
        val active = window ?: return
        if (!reading || busy || watching) return
        if (!SystemScreenshotObserver.hasFullImageAccess(app)) {
            notice = "需要完整照片权限；也可直接选图导入。"; return
        }
        watching = true
        notice = "60 秒内手动截取目标页面；通知栏可随时停止。"
        watch = scope.launch {
            try {
                val shot = SystemScreenshotObserver(app.contentResolver).awaitNext()
                if (shot == null) { notice = "未收到系统截图，可手动选图"; return@launch }
                if (!reading || sessionId != id || app.captureService?.isReading != true) return@launch
                val saved = withContext(Dispatchers.IO) {
                    gate.onScreenshotCaptured(active, app.contentResolver, shot)
                }
                finishSave(id, saved, onSaved)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                notice = "截图读取失败，请检查照片权限"
            } finally { watching = false; watch = null }
        }
    }

    fun cancelWatch() {
        if (!watching) return
        watch?.cancel()
        watch = null
        watching = false
        notice = "已取消等待截图，仍可点「保存这一页并核对」"
    }

    private fun finishSave(id: String, saved: CaptureBundle?, onSaved: (String) -> Unit) {
        if (saved == null || sessionId != id) {
            if (sessionId == id) notice = "采集已停止或会话已切换，请重新读取"
            return
        }
        // Clear the running watcher before stop(), otherwise it cancels its own completion.
        watch = null
        stop()
        notice = "材料已保存，开始核对"
        onSaved(id)
    }
}
