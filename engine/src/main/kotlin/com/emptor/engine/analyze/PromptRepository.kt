package com.emptor.engine.analyze

import com.emptor.engine.store.EngineFailure
import com.emptor.engine.store.ErrorCode

/**
 * B 交付的三份提示词。文件名与相对路径是契约的一部分（`team/B-提示词/README.md`），
 * 改文件名等于改接口，必须同时改这里与 `build.gradle.kts` 的 assets 挂载。
 *
 * 读一次缓存一次：一次会话里同一份提示词不会变，重复读资产是浪费。
 */
class PromptRepository(private val source: TextSource) {

    private val cache = HashMap<String, String>()

    fun extract(): String = load(EXTRACT)

    fun verify(): String = load(VERIFY)

    fun confirmPoints(): String = load(CONFIRM_POINTS)

    private fun load(name: String): String = cache.getOrPut(name) {
        source.read(name) ?: throw EngineFailure(
            ErrorCode.NOT_FOUND,
            "提示词缺失：$name（应由 B 放在 prompts/ 下并被打进 assets）",
        )
    }

    companion object {
        const val EXTRACT = "extract.md"
        const val VERIFY = "verify.md"
        const val CONFIRM_POINTS = "confirm_points.md"
    }
}

/**
 * `contracts/schemas/` 的读取口。schema 是 D 自己的契约资产，
 * 打包进来是为了运行期也能校验（模型可能吐任何东西，不能只靠单测）。
 */
class SchemaRepository(private val source: TextSource) {

    private val cache = HashMap<String, String>()

    fun points(): String = load("points.schema.json")

    fun view(): String = load("view.schema.json")

    fun sessionSummary(): String = load("session_summary.schema.json")

    fun confirmPoint(): String = load("confirm_point.schema.json")

    private fun load(name: String): String = cache.getOrPut(name) {
        source.read(name) ?: throw EngineFailure(
            ErrorCode.SCHEMA_INVALID,
            "schema 缺失：$name（contracts/schemas/ 应被打进 assets）",
        )
    }
}