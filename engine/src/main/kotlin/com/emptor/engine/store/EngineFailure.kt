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

    /**
     * 图片解不开（字节损坏 / 根本不是图片 / 空了）。
     *
     * 与 [NO_IMAGE] 的区别：`E_NO_IMAGE` 是「这台机器没有 OCR 引擎 / 图被删了」，
     * 让人去配环境；`E_IMAGE_BROKEN` 是**这份文件本身坏了**，换一份就完事。
     * 审查 E05：两者混成一个提示，用户被引去修一个不存在的配置问题。
     */
    const val IMAGE_BROKEN = "E_IMAGE_BROKEN"

    /** 图片能解开，但识别服务这一步失败（ML Kit 初始化 / 推理报错）。与文件损坏无关。 */
    const val OCR_UNAVAILABLE = "E_OCR_UNAVAILABLE"
    const val INVALID_ACTION = "E_INVALID_ACTION"
    const val JOB_BUSY = "E_JOB_BUSY"
    const val SESSION_ENDED = "E_SESSION_ENDED"

    // ---- 省赛（2026-12-22）：报价 / 偏好 / 存储 ----

    /** 还没有选档（或没有可用的报价版本），必须先回选档页。 */
    const val OFFER_TIER_REQUIRED = "E_OFFER_TIER_REQUIRED"

    /** 所选报价版本已被新版本替代：不能拿旧版付款，回选档页确认。 */
    const val OFFER_CHANGED = "E_OFFER_CHANGED"

    /** 没有用户明确的「以后提醒」授权，不能写长期偏好。 */
    const val PREFERENCE_UNAUTHORIZED = "E_PREFERENCE_UNAUTHORIZED"

    /** 省赛快照写入失败（旧快照仍在盘上，可以重试）。 */
    const val STORAGE_FAILED = "E_STORAGE_FAILED"
}
