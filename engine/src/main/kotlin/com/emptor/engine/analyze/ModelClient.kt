package com.emptor.engine.analyze

/**
 * 模型输出只是线索：解析后必须再过 [SchemaValidator] 与 `com.emptor.engine.verify.CitationValidator`。
 * 提示词由 B 提供（`prompts/` 下的 `extract.md`、`verify.md` 等），这里只负责调用与结构校验。
 *
 * 实现不许自己重试：重试策略在 [Analyzer]，一处管住「失败重试一次」。
 */
interface ModelClient {

    /** 接口③：View JSON → point JSON（contracts/schemas/points.schema.json）。 */
    suspend fun extractPoints(viewJson: String, prompt: String): String

    /** 查证：points + 白名单正文 → findings 候选。 */
    suspend fun verify(pointsJson: String, sourcesJson: String, prompt: String): String
}