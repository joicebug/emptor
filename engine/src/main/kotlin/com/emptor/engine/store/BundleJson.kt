package com.emptor.engine.store

import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * CaptureBundle 的读写（`contracts/schemas/capture_bundle.schema.json`）。
 *
 * 这里是**最小结构校验**：必填字段、枚举、masked 取值、sha256 形状。完整的 JSON Schema
 * 校验在 analyze 层的 `SchemaValidator` 里做，两边都不要偷偷放宽——放宽一处，A 那边就会
 * 收到一份合不了法却进了库的材料。
 *
 * 用 `org.json` 是因为它随 Android 平台提供，`tools/` 之外不引第三方依赖（AGENTS.md §6）。
 */
internal object BundleJson {

    fun read(file: File): BundleMeta {
        if (!file.isFile) {
            throw EngineFailure(ErrorCode.NOT_FOUND, "CaptureBundle 不存在：${file.name}")
        }
        val text = try {
            file.readText(Charsets.UTF_8)
        } catch (e: IOException) {
            throw EngineFailure(ErrorCode.NOT_FOUND, "CaptureBundle 读不了：${file.name}", e)
        }
        val obj = try {
            JSONObject(text)
        } catch (e: JSONException) {
            throw EngineFailure(ErrorCode.SCHEMA_INVALID, "CaptureBundle 不是合法 JSON：${file.name}", e)
        }
        validate(obj, file.name)
        return parse(obj)
    }

    fun write(meta: BundleMeta, file: File) {
        val obj = JSONObject()
        obj.put("schema_version", BundleMeta.SCHEMA_VERSION)
        meta.materialId?.let { obj.put("material_id", it) }
        obj.put("session_id", meta.sessionId)
        obj.put("source_app", meta.sourceApp)
        obj.put("captured_at", meta.capturedAt)
        meta.fileCreatedAt?.let { obj.put("file_created_at", it) }
        obj.put("source_kind", meta.sourceKind)
        obj.put("trigger", meta.trigger)
        obj.put("provenance", meta.provenance)
        obj.put("raw_path", meta.rawPath)
        meta.screenshotPath?.let { obj.put("screenshot_path", it) }
        obj.put("masked", meta.masked)
        meta.pageKind?.let { obj.put("page_kind", it) }
        meta.evidenceRing?.let { obj.put("evidence_ring", it) }
        meta.sha256?.let { obj.put("sha256", it) }
        meta.rawBytes?.let { obj.put("raw_bytes", it) }
        meta.width?.let { obj.put("width", it) }
        meta.height?.let { obj.put("height", it) }
        meta.seq?.let { obj.put("seq", it) }
        meta.state?.let { obj.put("state", it) }
        meta.truncated?.let { obj.put("truncated", it) }
        meta.maskedPath?.let { obj.put("masked_path", it) }
        file.parentFile?.mkdirs()
        file.writeText(obj.toString(2), Charsets.UTF_8)
    }

    private fun validate(obj: JSONObject, name: String) {
        for (field in BundleMeta.REQUIRED_FIELDS) {
            if (!obj.has(field) || obj.isNull(field)) {
                throw EngineFailure(ErrorCode.SCHEMA_INVALID, "CaptureBundle 缺必填字段 `$field`：$name")
            }
        }
        if (obj.optString("schema_version") !in BundleMeta.ACCEPTED_VERSIONS) {
            throw EngineFailure(
                ErrorCode.SCHEMA_INVALID,
                "CaptureBundle 的 schema_version 必须是 ${BundleMeta.ACCEPTED_VERSIONS} 之一：$name",
            )
        }
        // 1.2 起 provenance 必填；1.0 / 1.1 的旧材料没有它，读入时按 OBSERVED 补
        val version = obj.optString("schema_version")
        for (field in BundleMeta.REQUIRED_SINCE[version].orEmpty()) {
            if (!obj.has(field) || obj.isNull(field)) {
                throw EngineFailure(
                    ErrorCode.SCHEMA_INVALID,
                    "CaptureBundle（$version）缺必填字段 `$field`：$name",
                )
            }
        }
        obj.optString("provenance").takeIf { it.isNotEmpty() }?.let {
            if (it !in BundleMeta.PROVENANCES) {
                throw EngineFailure(ErrorCode.SCHEMA_INVALID, "provenance 不在枚举内：$it（$name）")
            }
        }
        val kind = obj.optString("source_kind")
        if (kind !in BundleMeta.SOURCE_KINDS) {
            throw EngineFailure(ErrorCode.SCHEMA_INVALID, "source_kind 不在枚举内：$kind（$name）")
        }
        val trigger = obj.optString("trigger")
        if (trigger !in BundleMeta.TRIGGERS) {
            throw EngineFailure(ErrorCode.SCHEMA_INVALID, "trigger 不在枚举内：$trigger（$name）")
        }
        val masked = obj.optInt("masked", -1)
        if (masked != 0 && masked != 1) {
            throw EngineFailure(ErrorCode.SCHEMA_INVALID, "masked 只能是 0 或 1：$masked（$name）")
        }
        obj.optString("page_kind").takeIf { it.isNotEmpty() }?.let {
            if (it !in BundleMeta.PAGE_KINDS) {
                throw EngineFailure(ErrorCode.SCHEMA_INVALID, "page_kind 不在枚举内：$it（$name）")
            }
        }
        obj.optString("evidence_ring").takeIf { it.isNotEmpty() }?.let {
            if (it !in BundleMeta.EVIDENCE_RINGS) {
                throw EngineFailure(ErrorCode.SCHEMA_INVALID, "evidence_ring 不在枚举内：$it（$name）")
            }
        }
        obj.optString("sha256").takeIf { it.isNotEmpty() }?.let {
            if (!SHA256_PATTERN.matches(it)) {
                throw EngineFailure(ErrorCode.SCHEMA_INVALID, "sha256 必须是 64 位小写十六进制（$name）")
            }
        }
    }

    private fun parse(obj: JSONObject): BundleMeta = BundleMeta(
        sessionId = obj.optString("session_id"),
        sourceApp = obj.optString("source_app"),
        capturedAt = obj.optLong("captured_at", 0L),
        fileCreatedAt = obj.optLongOrNull("file_created_at"),
        sourceKind = obj.optString("source_kind"),
        trigger = obj.optString("trigger"),
        provenance = obj.optString("provenance").takeIf { it.isNotEmpty() }
            ?: BundleMeta.PROVENANCE_OBSERVED,
        rawPath = obj.optString("raw_path"),
        screenshotPath = obj.optString("screenshot_path").takeIf { it.isNotEmpty() },
        masked = obj.optInt("masked", 0),
        maskedPath = obj.optString("masked_path").takeIf { it.isNotEmpty() },
        pageKind = obj.optString("page_kind").takeIf { it.isNotEmpty() },
        evidenceRing = obj.optString("evidence_ring").takeIf { it.isNotEmpty() },
        truncated = if (obj.has("truncated") && !obj.isNull("truncated")) obj.getBoolean("truncated") else null,
        materialId = obj.optString("material_id").takeIf { it.isNotEmpty() },
        sha256 = obj.optString("sha256").takeIf { it.isNotEmpty() }?.lowercase(),
        rawBytes = obj.optLongOrNull("raw_bytes"),
        width = obj.optIntOrNull("width"),
        height = obj.optIntOrNull("height"),
        seq = obj.optIntOrNull("seq"),
        state = obj.optString("state").takeIf { it.isNotEmpty() },
    )

    private fun JSONObject.optLongOrNull(name: String): Long? =
        if (has(name) && !isNull(name)) getLong(name) else null

    private fun JSONObject.optIntOrNull(name: String): Int? =
        if (has(name) && !isNull(name)) getInt(name) else null

    private val SHA256_PATTERN = Regex("^[0-9a-f]{64}$")
}