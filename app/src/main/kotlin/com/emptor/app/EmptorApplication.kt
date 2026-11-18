package com.emptor.app

import android.app.Application
import com.emptor.app.entry.createProductionEngine
import com.emptor.engine.api.EngineApi

/**
 * One engine per application process: jobs must survive Activity recreation.
 * Never create an EngineApiImpl in MainActivity (its init recovers unfinished jobs).
 */
class EmptorApplication : Application() {
    val engine: EngineApi by lazy { createProductionEngine(this) }
}
