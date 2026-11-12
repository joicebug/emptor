package com.emptor.app.ui

/** UI loading state is not an Engine/Job business state. */
enum class UiStatus { LOADING, EMPTY, ERROR, READY }

data class DataState<out T>(
    val status: UiStatus = UiStatus.LOADING,
    val value: T? = null,
    val message: String? = null,
)
