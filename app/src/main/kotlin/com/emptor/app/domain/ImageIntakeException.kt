package com.emptor.app.domain

/** Only local intake failures that can be stated without guessing the engine error category. */
class ImageIntakeException(val userMessage: String) : Exception(userMessage)
