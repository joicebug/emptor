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
import com.emptor.app.capture.ManualCapture
import com.emptor.app.entry.createProductionEngine
import com.emptor.engine.api.EngineApi

/**
 * One engine per application process: jobs must survive Activity recreation.
 * Never create an EngineApiImpl in MainActivity (its init recovers unfinished jobs).
 */
class EmptorApplication : Application(), CaptureServiceHost {
    val manualCapture by lazy { ManualCapture(this) }
    override var captureService: CaptureService? by mutableStateOf(null)
    override val autoCapture = AutoCaptureOptions()
    override fun onCaptureStopped(reason: String?) = manualCapture.onStopped(reason)
    override fun onManualFrame(frame: CaptureFrame?) = manualCapture.onFrame(frame)
    override fun onAutomaticCapturePaused() = Unit
    override fun onAutomaticFrame(target: AutoTarget, frame: CaptureFrame, fingerprint: String, stillActive: () -> Boolean) = Unit

    @Volatile
    private var cached: EngineApi? = null

    val engine: EngineApi
        get() = cached ?: synchronized(this) {
            cached ?: createProductionEngine(this).also { cached = it }
        }

    /**
     * 设置页存完模型参数后调用（P31）：丢掉旧实例，下一个任务用新配置。
     * 不在这里直接建新引擎——没有任务的时候没必要付建 View/恢复未完成任务的代价。
     */
    fun reloadEngine() {
        synchronized(this) { cached = null }
    }
}
