package com.emptor.engine.analyze

/**
 * 模型输出只是线索：解析后必须再过 [SchemaValidator] 与 `com.emptor.engine.verify.CitationValidator`。
 * 提示词由 B 提供（`prompts/` 下的 `extract.md`、`verify.md` 等），这里只负责调用与结构校验。
 *
 * 实现不许自己重试：重试策略在 [Analyzer]，一处管住「失败重试一次」。
 */
interface ModelClient {

    /**
     * 接口③：View JSON → point JSON（contracts/schemas/points.schema.json）。
     */
    suspend fun extractPoints(viewJson: String, prompt: String): String

    /**
     * 同 [extractPoints]，但可以随请求带一张图（多模态）。
     *
     * 图片材料的 View 是 OCR 文本，断行与错字会让模型把「7天无理由」的 7 当成金额，
     * 原图能补上版面信息。默认实现直接忽略图、退回纯文本——老客户端与假客户端不用改。
     */
    suspend fun extractPointsWithImage(viewJson: String, prompt: String, image: ByteArray?): String =
        extractPoints(viewJson, prompt)

    /**
     * 会话级抽取：一次请求带多份材料的 View 与多张图。
     *
     * 默认实现退回单图/纯文本：老客户端与假客户端不用改；[HttpModelClient] 才真正发多图。
     * 图片顺序与 payload 里 `materials[].image_index` 一一对应，调用方负责对齐。
     */
    suspend fun extractPointsWithImages(
        viewJson: String,
        prompt: String,
        images: List<ByteArray>,
    ): String = when {
        images.isEmpty() -> extractPoints(viewJson, prompt)
        images.size == 1 -> extractPointsWithImage(viewJson, prompt, images.single())
        // 默认实现不知道怎么发第二张：宁可退回纯文本，也不静默丢图后假装带过图。
        else -> extractPoints(viewJson, prompt)
    }

    /** 查证：points + 白名单正文 → findings 候选。 */
    suspend fun verify(pointsJson: String, sourcesJson: String, prompt: String): String

    /**
     * 提示层（Precaution）：会话级关注维度 + 商品级逐项展开。
     *
     * 通道与 [extractPoints] 相同（JSON 进、JSON 出、同样要过结构校验）。
     * 默认直接复用 [extractPoints]；目前没有单独配模型 / 温度的入口，真要换时再覆盖。
     */
    suspend fun insight(inputJson: String, prompt: String): String =
        extractPoints(inputJson, prompt)

    /**
     * 带服务端联网工具的一次提示层调用（DeepSeek 官方 Chat Completions 的 `tools` 扩展）。
     *
     * `toolsJson` 是请求体里 `tools` 数组的原样 JSON，例如 `[{"type":"deepseek_web_search"}]`；
     * 搜索抓取都在服务端完成，客户端不执行工具。默认实现忽略工具、退回 [insight]——
     * 非官方网关没有这个能力，宁可返回常识结果，也不假装搜过。
     */
    suspend fun insightWithTools(inputJson: String, prompt: String, toolsJson: String): String =
        insight(inputJson, prompt)

    /**
     * ⑤ 的减法：已校验的 findings + 画像信号 → 确认点候选。
     *
     * 传的东西变了、传法没变，所以默认直接复用 [extractPoints]，免得每个客户端写两遍。
     */
    suspend fun confirmPoints(inputJson: String, prompt: String): String =
        extractPoints(inputJson, prompt)

    /**
     * 归组（2026-12-03 起）：若干页摘要 → 分组方案 JSON（`{"groups":[…],"ungrouped":[…]}`）。
     *
     * 通道与 [extractPoints] 相同（同样是 JSON 进、JSON 出、同样要过结构校验），
     * 所以默认直接复用；单独开一个方法是为了让「哪天要给分组单独换模型 / 换温度」有地方改。
     */
    suspend fun groupMaterials(pagesJson: String, prompt: String): String =
        extractPoints(pagesJson, prompt)

    /** 通用语音转写：输入标准 WAV 音频字节，返回纯中文转写文字（不依赖手机厂商语音组件）。 */
    suspend fun transcribeAudio(wavBytes: ByteArray): String =
        throw com.emptor.engine.store.EngineFailure(
            com.emptor.engine.store.ErrorCode.INVALID_ACTION,
            "当前模型客户端不支持语音转写",
        )
}