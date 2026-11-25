package com.emptor.engine.store

/**
 * 落盘层唯一的失败出口。
 *
 * 约定：引擎内部（store / view / analyze / verify / compare）只抛这个异常；
 * [com.emptor.engine.api.EngineApi] 的九个函数在边界把它翻成 `EngineResult.Err`，
 * A 永远拿不到异常和堆栈。
 *
 * 错误码集合与 `contracts/README.md` §错误码 逐行对应，**新增要先改契约表**（2026-11-19 加 `E_NO_TEXT`）。
 */
class EngineFailure(
    val code: String,
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

/** 公开错误码；与 contracts/README.md 的表格逐行对应（2026-11-19 增至十一个）。 */
object ErrorCode {
    const val SESSION_MISSING = "E_SESSION_MISSING"
    const val TOO_LARGE = "E_TOO_LARGE"
    const val HASH_MISMATCH = "E_HASH_MISMATCH"
    const val TRUNCATED = "E_TRUNCATED"
    const val MASK_INCOMPLETE = "E_MASK_INCOMPLETE"
    const val QUOTE_MISS = "E_QUOTE_MISS"
    const val SCHEMA_INVALID = "E_SCHEMA_INVALID"
    const val NOT_FOUND = "E_NOT_FOUND"
    const val NO_IMAGE = "E_NO_IMAGE"
    const val NO_TEXT = "E_NO_TEXT"
    const val INVALID_ACTION = "E_INVALID_ACTION"
    const val JOB_BUSY = "E_JOB_BUSY"
    const val SESSION_ENDED = "E_SESSION_ENDED"
}
