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

    /**
     * 归组提示词（2026-12-03 起）。
     *
     * 与上面三份不同：这份**允许缺失**。分组是「用户先看到结果」的必经一步，
     * 不能因为 B 还没交 `prompts/grouping.md` 就把整条流程报 `提示词缺失` 卡住，
     * 缺了就用 [com.emptor.engine.group.GroupingPrompt.DEFAULT] 兜底，B 补上文件后自动改读文件。
     */
    fun grouping(): String = cache.getOrPut(GROUPING) {
        source.read(GROUPING) ?: com.emptor.engine.group.GroupingPrompt.DEFAULT
    }

    /**
     * 购前须知提示词（`prompts/insight.md`，v0.6 起正式接入）。
     *
     * 与 grouping 不同：这一份**必须存在**——它没有代码兜底，缺了就直接报错，
     * 由调用方（[com.emptor.engine.precaution.PrecautionService]）决定「跳过提示层」。
     * 之所以不在这里吞掉：提示层缺失是 B 侧交付问题，静默降级会让人以为功能已经接上了。
     */
    fun insight(): String = load(INSIGHT)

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
        const val GROUPING = "grouping.md"
        const val INSIGHT = "insight.md"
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