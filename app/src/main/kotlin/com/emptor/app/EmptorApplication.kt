package com.emptor.app

import android.app.Application
import android.accessibilityservice.AccessibilityButtonController
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.emptor.collect.service.AutoCaptureOptions
import com.emptor.collect.service.AutoTarget
import com.emptor.collect.service.CaptureFrame
import com.emptor.collect.service.CaptureService
import com.emptor.collect.service.CaptureServiceHost
import com.emptor.collect.service.DesiredRead
import com.emptor.app.capture.ManualCapture
import com.emptor.app.capture.ProductCapture
import com.emptor.app.entry.AutoReadPrefs
import com.emptor.app.entry.createProductionEngine
import com.emptor.engine.api.EngineApi

/**
 * One engine per application process: jobs must survive Activity recreation.
 * Never create an EngineApiImpl in MainActivity (its init recovers unfinished jobs).
 */
class EmptorApplication : Application(), CaptureServiceHost {
    val manualCapture by lazy { ManualCapture(this) }
    internal val productCapture by lazy { ProductCapture(this) }
    private var connectedCaptureService: CaptureService? by mutableStateOf(null)
    private var shortcutController: AccessibilityButtonController? = null
    private val shortcutCallback = object : AccessibilityButtonController.AccessibilityButtonCallback() {
        override fun onClicked(controller: AccessibilityButtonController) {
            val service = connectedCaptureService ?: return
            if (controller !== shortcutController) return
            try {
                service.startActivity(Intent(service, MainActivity::class.java).apply {
                    action = ACTION_CAPTURE_SHORTCUT
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                })
            } catch (e: RuntimeException) {
                Log.w("EmptorShortcut", "Cannot open capture entry", e)
                Toast.makeText(this@EmptorApplication, "无法打开采集入口，请返回交易有据。", Toast.LENGTH_SHORT).show()
            }
        }
    }
    // The A host owns UI navigation; C's service continues to own reading and capture.
    override var captureService: CaptureService?
        get() = connectedCaptureService
        set(value) {
            if (connectedCaptureService === value && (value == null || shortcutController != null)) return
            shortcutController?.unregisterAccessibilityButtonCallback(shortcutCallback)
            shortcutController = null
            connectedCaptureService = value
            if (value != null) {
                try {
                    val controller = value.accessibilityButtonController
                    controller.registerAccessibilityButtonCallback(shortcutCallback, Handler(Looper.getMainLooper()))
                    shortcutController = controller
                } catch (e: RuntimeException) {
                    Log.w("EmptorShortcut", "Cannot register accessibility shortcut", e)
                }
            }
        }

    companion object {
        const val ACTION_CAPTURE_SHORTCUT = "com.emptor.app.action.CAPTURE_SHORTCUT"
    }
    override var autoCapture: AutoCaptureOptions by mutableStateOf(AutoCaptureOptions())
        private set

    /** 当前会话；自动读屏据此判断「会话没换」。由 MainActivity 跟随 ActiveSession 写入。 */
    @Volatile
    var currentSessionId: String? = null

    override val captureSessionId: String?
        get() = currentSessionId

    /**
     * 用户想要保持的读屏；服务被系统重建时据此自动续上，用户点「停止监听」时清空。
     * 只活在进程内存里：进程被杀说明读屏也没了，重建一页都没意义。
     */
    @Volatile
    override var desiredRead: DesiredRead? = null

    /** 读 SharedPreferences 要等 attachBaseContext 之后；构造函数里读会 NPE。 */
    override fun onCreate() {
        super.onCreate()
        autoCapture = AutoReadPrefs.load(this)
        // The accessibility service may have bound before this Application existed.
        CaptureService.live?.let { captureService = it }
        android.util.Log.w("EmptorCap", "app onCreate live=${CaptureService.live}")
    }

    /** 用户显式打开/关闭「自动读取」；别的组件只读 autoCapture。 */
    fun setAutoRead(on: Boolean) {
        AutoReadPrefs.save(this, on)
        autoCapture = AutoReadPrefs.load(this)
        captureService?.refreshOptions()
    }

    override fun onCaptureStopped(reason: String?, recover: Boolean) = manualCapture.onStopped(reason, recover)

    override fun captureChecklistPrompt(sessionId: String): Pair<String, String>? {
        val structured = (engine as? com.emptor.engine.api.StructuredCompareApi)
            ?.getStructuredCompare(sessionId)
            ?.let { (it as? com.emptor.engine.api.EngineResult.Ok)?.data }
        val asks = structured?.askQuestions.orEmpty()
        if (asks.isNotEmpty()) {
            val summary = "待核 ${asks.size} 项：" + asks.take(2).joinToString(" · ") { it.question.take(16) }
            val script = buildString {
                append("你好，下单前想确认以下 ${asks.size} 个问题：\n")
                asks.forEachIndexed { idx, q -> append("${idx + 1}. ${q.question}\n") }
            }.trim()
            return summary to script
        }
        val summaryRes = runCatching { engine.getSessionSummary(sessionId) }.getOrNull()
            as? com.emptor.engine.api.EngineResult.Ok
        val intent = summaryRes?.data?.intent
        if (intent != null && (intent.budgetMinor != null || intent.requiredConditions.isNotEmpty())) {
            val parts = buildList {
                intent.budgetMinor?.let { add("预算 ≤ ¥${it / 100}") }
                if (intent.requiredConditions.isNotEmpty()) {
                    add(intent.requiredConditions.take(3).joinToString("/"))
                }
            }
            val text = parts.joinToString(" · ")
            if (text.isNotBlank()) return text to ""
        }
        val res = runCatching { engine.listPoints(sessionId) }.getOrNull() as? com.emptor.engine.api.EngineResult.Ok
        val pending = res?.data.orEmpty().filter { it.status == "PENDING" }.take(3)
        if (pending.isNotEmpty()) {
            val summary = "待核 ${pending.size} 项：" + pending.joinToString(" · ") { it.title.take(18) }
            val script = if (pending.size == 1) {
                pending.first().suggestion.ifBlank { pending.first().title }
            } else {
                buildString {
                    append("你好，下单前想确认以下 ${pending.size} 个问题：\n")
                    pending.forEachIndexed { idx, p ->
                        append("${idx + 1}. ${p.suggestion.ifBlank { p.title }}\n")
                    }
                }.trim()
            }
            return summary to script
        }
        val sessionsRes = runCatching { engine.listSessions() }.getOrNull() as? com.emptor.engine.api.EngineResult.Ok
        val sessionTitle = sessionsRes?.data?.firstOrNull { it.sessionId == sessionId }?.title?.takeIf { it.isNotBlank() }
        return if (sessionTitle != null) "关注「${sessionTitle.take(14)}」关键参数与报价" to "" else "关注商品价格、规格与售后承诺" to ""
    }

    override fun onAutomaticCapturePaused() = manualCapture.onAutoPaused()

    override fun onReadStarted(desired: DesiredRead) {
        desiredRead = desired
        if (!desired.automatic) manualCapture.onReadStarted(desired)
    }

    override fun onReadCleared() {
        desiredRead = null
    }

    override fun onManualFrame(frame: CaptureFrame?) = manualCapture.onFrame(frame)
    override fun onAutomaticFrame(target: AutoTarget, frame: CaptureFrame, fingerprint: String, stillActive: () -> Boolean) =
        manualCapture.onAutoFrame(target, frame, fingerprint, stillActive)

    @Volatile
    private var cached: EngineApi? = null

    val engine: EngineApi
        get() = cached ?: synchronized(this) {
            cached ?: createProductionEngine(this).also { cached = it }
        }

}
