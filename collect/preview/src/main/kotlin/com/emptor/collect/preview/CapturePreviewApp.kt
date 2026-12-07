package com.emptor.collect.preview

import android.app.Application
import android.database.SQLException
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.emptor.collect.capture.CaptureBundle
import com.emptor.collect.capture.CaptureException
import com.emptor.collect.capture.CaptureSource
import com.emptor.collect.capture.Provenance
import com.emptor.collect.capture.SystemScreenshotObserver
import com.emptor.collect.capture.Trigger
import com.emptor.collect.service.AutoCaptureOptions
import com.emptor.collect.service.AutoTarget
import com.emptor.collect.service.CaptureFrame
import com.emptor.collect.service.CaptureService
import com.emptor.collect.service.CaptureServiceHost
import com.emptor.collect.service.ScreenCaptureService
import com.emptor.collect.service.isExternalAppPackage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException
import java.io.IOException

class CapturePreviewApp : Application(), CaptureServiceHost {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val store by lazy { PreviewStore(this) }
    internal val gate by lazy { ScreenCaptureService(store.writer) }

    internal var sessions by mutableStateOf(emptyList<PreviewSession>())
        private set
    internal val current get() = sessions.firstOrNull()
    override val captureSessionId: String? get() = current?.id
    internal var materials by mutableStateOf(emptyList<PreviewMaterial>())
        private set
    internal var busy by mutableStateOf(true)
        private set
    override var autoCapture by mutableStateOf(defaultAutoCapture())
        private set
    internal var autoReadingTarget by mutableStateOf<String?>(null)
        private set
    internal var message by mutableStateOf<String?>(null)
        private set
    internal var frame by mutableStateOf<CaptureFrame?>(null)
        private set
    override var captureService by mutableStateOf<CaptureService?>(null)
    internal var reading by mutableStateOf(false)
        private set

    private var savedFrame: CaptureFrame? = null
    private var readWindow: ScreenCaptureService.ReadWindow? = null
    private var lastAutoSave: Triple<String, String, String>? = null
    private var screenshotWatch by mutableStateOf<Job?>(null)
    internal val awaitingScreenshot: Boolean get() = screenshotWatch != null

    override fun onCreate() {
        super.onCreate()
        scope.launch {
            try {
                val (restored, items, options) = withContext(Dispatchers.IO) {
                    store.writer.cleanInterruptedWrites()
                    val restored = store.sessions()
                    Triple(
                        restored, restored.firstOrNull()?.let(store::materials).orEmpty(), store.autoCaptureOptions(),
                    )
                }
                sessions = restored
                materials = items
                gate.onSessionChanged(current?.id)
                autoCapture = options
                captureService?.refreshOptions()
            } catch (_: IOException) {
                message = "材料目录读取失败"
            } catch (_: JSONException) {
                message = "会话记录读取失败"
            } finally {
                busy = false
            }
        }
    }

    internal fun configureAutoCapture(options: AutoCaptureOptions) {
        if (options.enabled && current == null) return show("请先新建会话，再开启自动采集")
        val chosen = options.copy(enabled = options.enabled && options.hasTargets)
        if (autoCapture == chosen) return
        autoCapture = chosen
        store.saveAutoCaptureOptions(chosen)
        captureService?.stop(null)
        message = if (chosen.enabled) "自动采集已开启" else "自动采集已暂停"
    }

    override fun captureLabel(target: String): String = targetName(target)

    override fun onAutomaticCapturePaused() {
        configureAutoCapture(autoCapture.copy(enabled = false))
    }

    internal fun newSession(target: String) {
        if (busy) return
        if (autoCapture.enabled) configureAutoCapture(autoCapture.copy(enabled = false))
        captureService?.stop(null)
        busy = true
        scope.launch {
            try {
                val existing = sessions
                sessions = withContext(Dispatchers.IO) { store.createSession(target, existing) }
                gate.onSessionChanged(current?.id)
                materials = emptyList()
                message = "会话已建立"
            } catch (_: IOException) {
                message = "会话保存失败，请重试"
            } finally {
                busy = false
            }
        }
    }

    internal fun startRead() {
        if (autoCapture.enabled) return
        val active = current ?: return show("请先新建会话")
        if (!isExternalAppPackage(active.target, packageName)) return show("继续采集此小程序时，请开启自动采集")
        val connected = captureService ?: return show("请先在系统设置开启无障碍服务")
        if (reading) return
        if (!connected.canNotify()) return show("请开启采集通知，读屏时可在通知栏停止")
        try {
            readWindow = gate.start(active.id)
            frame = null
            savedFrame = null
            reading = true
            connected.begin(active.target)
            message = null
        } catch (_: RuntimeException) {
            connected.stop()
            onCaptureStopped("读屏未能启动，请检查系统权限", false)
        } catch (_: CaptureException) {
            connected.stop()
            onCaptureStopped("会话不可用，请重新打开 App", false)
        }
    }

    override fun onCaptureStopped(reason: String?, recover: Boolean) {
        if (awaitingScreenshot) cancelScreenshotWatch()
        gate.stop()
        readWindow = null
        reading = false
        frame = null
        savedFrame = null
        autoReadingTarget = null
        if (reason != null) message = reason
    }

    internal fun watchScreenshot(sessionId: String?) {
        val active = current?.takeIf { it.id == sessionId } ?: return show("会话已切换，请重新接收截图")
        val service = captureService?.takeIf { it.isReading && it.canNotify() }
        val window = readWindow
        if (service == null || window == null) return show("请先开启当前会话的读屏和采集通知")
        if (awaitingScreenshot || busy) return
        if (!SystemScreenshotObserver.hasFullImageAccess(this)) {
            return show("接收系统截图需要完整照片访问权限，也可以手动添加图片或分享截图")
        }
        message = null
        screenshotWatch = scope.launch {
            try {
                val screenshot = SystemScreenshotObserver(contentResolver).awaitNext()
                    ?: return@launch show("未收到系统截图，可以手动添加图片或分享截图")
                service.checkNotificationSetting()
                if (!service.isReading) return@launch
                persist(active) { gate.onScreenshotCaptured(window, contentResolver, screenshot) }
            } catch (_: SecurityException) {
                show("照片访问权限已失效，请手动添加图片或分享截图")
            } catch (_: SQLException) {
                show("系统图库暂时无法读取，请手动添加图片或分享截图")
            } finally {
                screenshotWatch = null
            }
        }
    }

    internal fun cancelScreenshotWatch() {
        screenshotWatch?.cancel()
        show("已停止接收截图")
    }

    override fun onManualFrame(next: CaptureFrame?) {
        if (reading) frame = next
    }

    internal val canSaveFrame: Boolean
        get() = reading && frame != null && frame !== savedFrame && !busy

    internal fun saveFrame() {
        val active = current ?: return
        val window = readWindow ?: return
        val captured = frame ?: return
        if (!canSaveFrame) return
        persist(active, afterSave = { savedFrame = captured }) {
            gate.onTreeCaptured(window, active.target, captured.capturedAt, captured.tree)
        }
    }

    override fun onAutomaticFrame(
        target: AutoTarget,
        captured: CaptureFrame,
        fingerprint: String,
        stillActive: () -> Boolean,
    ) {
        if (!autoCapture.enabled || !stillActive()) return
        val active = current ?: return show("请先新建会话，再开启自动采集")
        autoReadingTarget = captureLabel(target.sessionTarget)
        if (busy) return
        if (lastAutoSave == Triple(active.id, target.sessionTarget, fingerprint)) return

        busy = true
        scope.launch {
            try {
                val session = current?.takeIf { it.id == active.id } ?: return@launch
                if (!stillActive()) return@launch
                val window = gate.start(session.id, Trigger.AUTO_OBSERVE)
                val result = withContext(Dispatchers.IO) {
                    if (!stillActive()) null else readSavedMaterial(session) {
                        gate.onTreeCaptured(window, target.pkg, captured.capturedAt, captured.tree)
                    }
                } ?: return@launch
                addMaterial(result)
                lastAutoSave = Triple(session.id, target.sessionTarget, fingerprint)
                message = if (result.truncated) "已自动保存页面可读部分" else "已自动保存页面原文"
            } catch (_: IOException) {
                message = "自动保存失败，请检查可用空间"
            } finally {
                busy = false
            }
        }
    }

    internal fun addText(
        text: String,
        provenance: Provenance,
        trigger: Trigger = Trigger.USER_PASTE,
        onSaved: () -> Unit = {},
    ) {
        val active = current ?: return show("请先新建会话，再添加材料")
        if (text.isBlank()) return show("请输入要保存的文本")
        val source = CaptureSource(active.id, packageName)
        persist(active, afterSave = onSaved) { store.writer.writeText(source, text, trigger, provenance) }
    }

    internal fun addImage(
        uri: Uri,
        trigger: Trigger,
        declaredMimeType: String? = null,
        onSaved: () -> Unit = {},
    ) {
        val active = current ?: return show("请先新建会话，再添加材料")
        if (uri.scheme != "content") return show("图片来源无法读取，请从系统图片选择器添加")
        val source = CaptureSource(active.id, packageName)
        persist(active, afterSave = onSaved) {
            store.writer.writeImage(source, contentResolver, uri, trigger, declaredMimeType)
        }
    }

    internal suspend fun archive(session: PreviewSession): List<PreviewMaterial> =
        withContext(Dispatchers.IO) { store.materials(session) }

    internal fun show(text: String) {
        message = text
    }

    private fun persist(
        session: PreviewSession,
        afterSave: () -> Unit = {},
        write: () -> CaptureBundle?,
    ) {
        if (busy) return show("正在保存材料，请稍后再试")
        busy = true
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    readSavedMaterial(session, write)
                }
                if (result == null) {
                    message = "读屏已关闭，请重新采集"
                } else {
                    addMaterial(result)
                    afterSave()
                    message = if (result.truncated) "已保存页面可读部分" else "已保存到当前会话"
                }
            } catch (e: CaptureException) {
                message = e.message
            } catch (_: SecurityException) {
                message = "图片授权已失效，请重新选择"
            } catch (_: IOException) {
                message = "材料保存失败，请检查图片格式或可用空间"
            } finally {
                busy = false
            }
        }
    }

    private fun readSavedMaterial(session: PreviewSession, write: () -> CaptureBundle?): PreviewMaterial? {
        val file = write()?.file ?: return null
        return store.readMaterial(file, session) ?: throw IOException("无法读取刚保存的材料")
    }

    private fun addMaterial(material: PreviewMaterial) {
        materials = (listOf(material) + materials).sortedByDescending { it.capturedAt }
    }
}
