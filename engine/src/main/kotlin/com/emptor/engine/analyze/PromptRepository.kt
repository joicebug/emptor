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
     * 提示层（Precaution）：会话级关注维度 + 商品级逐项展开。
     *
     * 与四接口提示词不同，这份**允许缺失**：没配模型或 B 还没交 insight.md 时，
     * 提示层生成整段跳过，不能把主链路卡在「提示词缺失」上。
     */
    fun insight(): String = cache.getOrPut(INSIGHT) {
        source.read(INSIGHT) ?: throw EngineFailure(
            ErrorCode.NOT_FOUND,
            "提示词缺失：$INSIGHT（应由 B 放在 prompts/ 下并被打进 assets）",
        )
    }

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
     * v4.0 会话式多模态整理提示词（`prompts/chat_multimodal.md`）。
     * 缺失时使用内置默认提示词兜底，避免单测或旧包阻塞。
     */
    fun chatMultimodal(): String = cache.getOrPut(CHAT_MULTIMODAL) {
        source.read(CHAT_MULTIMODAL) ?: com.emptor.engine.chat.ChatOrchestrator.DEFAULT_MULTIMODAL_PROMPT
    }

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
        const val CHAT_MULTIMODAL = "chat_multimodal.md"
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