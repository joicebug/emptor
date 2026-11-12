package com.emptor.engine

/** 契约错误码，见 contracts/README.md §错误码。A 只拿 code 做文案映射，不解析 message。 */
object ErrorCodes {
    const val SESSION_MISSING = "E_SESSION_MISSING"
    const val TOO_LARGE = "E_TOO_LARGE"
    const val HASH_MISMATCH = "E_HASH_MISMATCH"
    const val TRUNCATED = "E_TRUNCATED"
    const val MASK_INCOMPLETE = "E_MASK_INCOMPLETE"
    const val QUOTE_MISS = "E_QUOTE_MISS"
    const val SCHEMA_INVALID = "E_SCHEMA_INVALID"
    const val NOT_FOUND = "E_NOT_FOUND"
    const val NO_IMAGE = "E_NO_IMAGE"
    const val INVALID_ACTION = "E_INVALID_ACTION"
}

/**
 * 引擎内部异常。只在 engine 内部抛，[com.emptor.engine.api.EngineApi] 的实现负责在边界转成
 * `EngineResult.Err(code, message)`；A 永远收不到异常。
 */
class EngineException(val code: String, message: String) : Exception(message)