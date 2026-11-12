package com.emptor.capture

import android.app.Application
import android.net.Uri
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.emptor.collect.capture.CaptureBundle
import com.emptor.collect.capture.CaptureException
import com.emptor.collect.capture.CaptureSource
import com.emptor.collect.capture.CaptureTree
import com.emptor.collect.capture.Trigger
import com.emptor.collect.service.ScreenCaptureService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException
import java.io.IOException

internal data class PreviewFrame(
    val tree: CaptureTree,
    val capturedAt: Long,
    val summary: String,
)

class CapturePreviewApp : Application() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val store by lazy { PreviewStore(this) }
    internal val gate by lazy { ScreenCaptureService(store.writer) }

    internal var sessions by mutableStateOf(emptyList<PreviewSession>())
        private set
    internal val current get() = sessions.firstOrNull()
    internal var materials by mutableStateOf(emptyList<PreviewMaterial>())
        private set
    internal var busy by mutableStateOf(true)
        private set
    internal var autoCapture by mutableStateOf(AutoCaptureOptions())
        private set
    internal var autoReadingTarget by mutableStateOf<String?>(null)
        private set
    internal var message by mutableStateOf<String?>(null)
        private set
    internal var frame by mutableStateOf<PreviewFrame?>(null)
        private set
    internal var service by mutableStateOf<CaptureService?>(null)
    internal var reading by mutableStateOf(false)
        private set
    internal var readingSince = 0L
        private set

    private var savedFrame: PreviewFrame? = null
    private var readWindow: ScreenCaptureService.ReadWindow? = null
    private var lastAutoSave: Pair<String, String>? = null

    override fun onCreate() {
        super.onCreate()
        scope.launch {
            try {
                val (restored, items, options) = withContext(Dispatchers.IO) {
                    val restored = store.sessions()
                    Triple(
                        restored, restored.firstOrNull()?.let(store::materials).orEmpty(), store.autoCaptureOptions(),
                    )
                }
                sessions = restored
                materials = items
                gate.onSessionChanged(current?.id)
                autoCapture = options
                service?.refreshOptions()
            } catch (_: JSONException) {
                message = "会话记录读取失败"
            } finally {
                busy = false
            }
        }
    }

    internal fun configureAutoCapture(options: AutoCaptureOptions) {
        val chosen = options.copy(enabled = options.enabled && options.hasTargets)
        if (autoCapture == chosen) return
        autoCapture = chosen
        store.saveAutoCaptureOptions(chosen)
        service?.stop(null)
        message = if (chosen.enabled) "自动采集已开启" else "自动采集已暂停"
    }

    internal fun noteAutoCapture(target: String?) {
        autoReadingTarget = target
    }

    internal fun newSession(target: String) {
        if (busy) return
        service?.stop(null)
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
        if (!APP_PACKAGE.matches(active.target)) return show("继续采集此小程序时，请开启自动采集")
        val connected = service ?: return show("请先在系统设置开启无障碍服务")
        if (reading) return
        if (!connected.canNotify()) return show("请开启采集通知，读屏时可在通知栏停止")
        try {
            readWindow = gate.start(active.id)
            readingSince = SystemClock.uptimeMillis()
            frame = null
            savedFrame = null
            reading = true
            connected.begin(active.target)
            message = null
        } catch (_: RuntimeException) {
            connected.stop("读屏未能启动，请检查系统权限")
        } catch (_: CaptureException) {
            connected.stop("会话不可用，请重新打开 App")
        }
    }

    internal fun stopRead(reason: String?) {
        gate.stop()
        readWindow = null
        reading = false
        frame = null
        savedFrame = null
        autoReadingTarget = null
        if (reason != null) message = reason
    }

    internal fun receiveFrame(next: PreviewFrame?) {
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

    internal fun saveAutomatic(
        target: AutoTarget,
        captured: PreviewFrame,
        fingerprint: String,
        stillActive: () -> Boolean,
    ) {
        if (!autoCapture.enabled || busy || !stillActive()) return
        val active = current
        if (active?.target == target.sessionTarget && lastAutoSave == (active.id to fingerprint)) return

        busy = true
        scope.launch {
            try {
                if (active?.target != target.sessionTarget) {
                    val existing = sessions
                    sessions = withContext(Dispatchers.IO) { store.createSession(target.sessionTarget, existing) }
                    gate.onSessionChanged(current?.id)
                    materials = emptyList()
                }
                val session = current ?: return@launch
                if (!stillActive()) return@launch
                val window = gate.start(session.id)
                val result = withContext(Dispatchers.IO) {
                    if (!stillActive()) null else readSavedMaterial(session) {
                        gate.onTreeCaptured(window, target.pkg, captured.capturedAt, captured.tree)
                    }
                } ?: return@launch
                addMaterial(result)
                lastAutoSave = session.id to fingerprint
                message = if (result.truncated) "已自动保存页面可读部分" else "已自动保存页面原文"
            } catch (_: IOException) {
                message = "自动保存失败，请检查可用空间"
            } finally {
                busy = false
            }
        }
    }

    internal fun addText(text: String, trigger: Trigger = Trigger.USER_PASTE, onSaved: () -> Unit = {}) {
        val active = current ?: return show("请先新建会话，再添加材料")
        if (text.isBlank()) return show("请输入要保存的文本")
        val source = CaptureSource(active.id, packageName)
        persist(active, afterSave = onSaved) { store.writer.writeText(source, text, trigger) }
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
