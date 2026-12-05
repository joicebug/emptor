package com.emptor.engine.analyze

/**
 * 会「记住这次带没带图」的假客户端。
 *
 * 与 [FakeModelClient] 分开是有原因的：那个类的尾随 lambda 绑的是 `respond`，
 * 这里要多收一个 `image` 参数，硬改到同一个构造器里会让二十多处既有用法全部要改。
 */
class FakeVisionModelClient(
    private val respond: (viewJson: String, prompt: String) -> String,
) : ModelClient {

    /** 最近一次收到的图；没带图时为 null。 */
    var lastImage: ByteArray? = null
        private set

    /** 最近一次收到的 payload（带图时会比 View 的 JSON 多一段约束说明）。 */
    var lastPayload: String = ""
        private set

    override suspend fun extractPoints(viewJson: String, prompt: String): String =
        respond(viewJson, prompt)

    override suspend fun extractPointsWithImage(viewJson: String, prompt: String, image: ByteArray?): String {
        lastImage = image
        lastPayload = viewJson
        return respond(viewJson, prompt)
    }

    override suspend fun verify(pointsJson: String, sourcesJson: String, prompt: String): String =
        """{"candidates":[]}"""
}