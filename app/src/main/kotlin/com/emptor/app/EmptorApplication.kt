package com.emptor.app

import android.app.Application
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
    override var captureService: CaptureService? by mutableStateOf(null)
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

    override fun onReadStarted(desired: DesiredRead) {
        desiredRead = desired
    }

    override fun onReadCleared() {
        desiredRead = null
    }

    override fun onManualFrame(frame: CaptureFrame?) = manualCapture.onFrame(frame)
    override fun onAutomaticCapturePaused() = Unit
    override fun onAutomaticFrame(target: AutoTarget, frame: CaptureFrame, fingerprint: String, stillActive: () -> Boolean) =
        manualCapture.onAutoFrame(target, frame, fingerprint)

    @Volatile
    private var cached: EngineApi? = null

    val engine: EngineApi
        get() = cached ?: synchronized(this) {
            cached ?: createProductionEngine(this).also { cached = it }
        }

}
