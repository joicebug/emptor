package com.emptor.app.domain

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The ONLY session identifier shared by Decision, Materials and Session features. */
class ActiveSession(initialId: String? = null) {
    private val mutableId = MutableStateFlow(initialId)
    val id = mutableId.asStateFlow()

    fun activate(sessionId: String) {
        require(sessionId.isNotBlank()) { "会话 ID 不能为空" }
        mutableId.value = sessionId
    }
}
