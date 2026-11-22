package com.emptor.app

import android.app.Application
import com.emptor.app.entry.createProductionEngine
import com.emptor.engine.api.EngineApi

/**
 * One engine per application process: jobs must survive Activity recreation.
 * Never create an EngineApiImpl in MainActivity (its init recovers unfinished jobs).
 */
class EmptorApplication : Application() {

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