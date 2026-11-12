package com.emptor.app.domain

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** Domain events: no feature calls another feature's ViewModel. */
sealed interface FeatureEvent {
    data class MaterialsProcessed(val sessionId: String) : FeatureEvent
}

class FeatureEvents {
    private val mutableEvents = MutableSharedFlow<FeatureEvent>(extraBufferCapacity = 8)
    val events = mutableEvents.asSharedFlow()

    fun publish(event: FeatureEvent) {
        mutableEvents.tryEmit(event)
    }
}
