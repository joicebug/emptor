package com.emptor.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.joinAll

/** Clear and await scopes before replacing the process-wide test Main dispatcher. */
internal class TestViewModels {
    private val store = ViewModelStore()
    private val jobs = mutableListOf<Job>()

    fun <T : ViewModel> track(model: T): T {
        store.put("model-${jobs.size}", model)
        model.viewModelScope.coroutineContext[Job]?.let(jobs::add)
        return model
    }

    suspend fun close() {
        store.clear()
        jobs.joinAll()
    }
}
