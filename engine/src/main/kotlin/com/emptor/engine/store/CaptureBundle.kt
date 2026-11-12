package com.emptor.engine.store

import com.emptor.engine.EngineException
import com.emptor.engine.ErrorCodes
import org.json.JSONObject

/**
 * 接口① 的数据形态（C → D，A 送料格式完全相同）。
 * 字段与 `contracts/schemas/capture_bundle.schema.json` 一一对应；不在这里加字段。
 *
 * D 是第二个生产者：A 送来的料由 D 自己组 bundle（同一目录、同一命名、同一份元数据），
 * 不调用 C 的 `CaptureBundleWriter`。
 */
data class CaptureBundle(
    val sessionId: String,
    val sourceApp: String,
    val capturedAt: Long,
    val sourceKind: String,
    val trigger: String,
    val rawPath: String,
    val masked: Int,
    val materialId: String = "",
    val pageKind: String? = null,
    val evidenceRing: String? = null,
    val sha256: String = "",
    val rawBytes: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    val seq: Int = 0,
    val state: String = "STAGING",
    val truncated: Boolean = false,
    val fileCreatedAt: Long? = null,
    val screenshotPath: String? = null,
    val schemaVersion: String = "1.0",
) {
    fun toJson(): String = JSONObject().apply {
        put("schema_version", schemaVersion)
        if (materialId.isNotEmpty()) put("material_id", materialId)
        put("session_id", sessionId)
        put("source_app", sourceApp)
        put("captured_at", capturedAt)
        fileCreatedAt?.let { put("file_created_at", it) }
        put("source_kind", sourceKind)
        put("trigger", trigger)
        put("raw_path", rawPath)
        screenshotPath?.let { put("screenshot_path", it) }
        put("masked", masked)
        pageKind?.let { put("page_kind", it) }
        evidenceRing?.let { put("evidence_ring", it) }
        if (sha256.isNotEmpty()) put("sha256", sha256)
        put("raw_bytes", rawBytes)
        put("width", width)
        put("height", height)
        if (seq > 0) put("seq", seq)
        put("state", state)
        put("truncated", truncated)
    }.toString(2)

    companion object {
        private fun JSONObject.req(name: String): Any =
            if (has(name) && !isNull(name)) get(name)
            else throw EngineException(ErrorCodes.SCHEMA_INVALID, "capture_bundle 缺字段：$name")

        /** 解析一份 .bundle.json；必需字段缺失即 E_SCHEMA_INVALID（不做宽容补默认值）。 */
        fun parse(json: String): CaptureBundle {
            val o = try {
                JSONObject(json)
            } catch (e: Exception) {
                throw EngineException(ErrorCodes.SCHEMA_INVALID, "capture_bundle 不是合法 JSON：${e.message}")
            }
            val version = o.req("schema_version").toString()
            if (version != "1.0") {
                throw EngineException(ErrorCodes.SCHEMA_INVALID, "不支持的 schema_version：$version")
            }
            return CaptureBundle(
                sessionId = o.req("session_id").toString(),
                sourceApp = o.req("source_app").toString(),
                capturedAt = (o.req("captured_at") as Number).toLong(),
                sourceKind = o.req("source_kind").toString(),
                trigger = o.req("trigger").toString(),
                rawPath = o.req("raw_path").toString(),
                masked = (o.req("masked") as Number).toInt(),
                materialId = o.optString("material_id", ""),
                pageKind = o.optString("page_kind", "").ifEmpty { null },
                evidenceRing = o.optString("evidence_ring", "").ifEmpty { null },
                sha256 = o.optString("sha256", ""),
                rawBytes = o.optLong("raw_bytes", 0L),
                width = o.optInt("width", 0),
                height = o.optInt("height", 0),
                seq = o.optInt("seq", 0),
                state = o.optString("state", "STAGING"),
                truncated = o.optBoolean("truncated", false),
                fileCreatedAt = if (o.has("file_created_at")) o.optLong("file_created_at") else null,
                screenshotPath = o.optString("screenshot_path", "").ifEmpty { null },
                schemaVersion = version,
            )
        }
    }
}