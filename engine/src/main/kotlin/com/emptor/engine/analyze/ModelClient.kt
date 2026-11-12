package com.emptor.engine.analyze

/**
 * 模型输出只是线索：解析后必须再过 SchemaValidator 与 CitationValidator。
 * 提示词由 B 提供（`prompts/` 下的 `extract.md`、`verify.md` 等），这里只负责调用与结构校验。
 */
interface ModelClient {

    /** 接口③：View JSON → point JSON（contracts/schemas/points.schema.json）。 */
    suspend fun extractPoints(viewJson: String, prompt: String): String

    /** 查证：points + 白名单正文 → findings 候选。 */
    suspend fun verify(pointsJson: String, sourcesJson: String, prompt: String): String
}

/** schema 不过 → 重试一次 → 仍不过丢弃（E_SCHEMA_INVALID）。 */
object SchemaValidator {
    fun validate(json: String, schema: String): List<String> = TODO("返回错误列表，空表示通过")
}