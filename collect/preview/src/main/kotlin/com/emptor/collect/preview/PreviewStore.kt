package com.emptor.collect.preview

import android.content.Context
import com.emptor.collect.capture.CaptureBundleWriter
import com.emptor.collect.capture.SourceKind
import com.emptor.collect.service.AutoCaptureOptions
import com.emptor.collect.service.isAutoApp
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.UUID

internal data class PreviewSession(val id: String, val target: String, val createdAt: Long)

internal data class PreviewMaterial(
    val file: File,
    val kind: SourceKind,
    val sourceApp: String,
    val capturedAt: Long,
    val truncated: Boolean,
) {
    val title: String get() = when (kind) {
        SourceKind.A11Y_TREE -> "页面原文"
        SourceKind.IMAGE -> "图片"
        SourceKind.TEXT -> "文本"
    }
}

internal class PreviewStore(context: Context) {
    private val root = context.noBackupFilesDir
    private val hostPackage = context.packageName
    private val settings = context.getSharedPreferences("capture_preview", Context.MODE_PRIVATE)
    val writer = CaptureBundleWriter(root)

    fun autoCaptureOptions(): AutoCaptureOptions {
        val defaults = defaultAutoCapture()
        val apps = settings.getStringSet("auto_apps", defaults.apps).orEmpty().filter { isAutoApp(it, hostPackage) }.toSet()
        val miniPrograms = settings.getStringSet("auto_wechat_names", emptySet()).orEmpty()
            .filter { it.isNotBlank() && it.length <= 80 }.toSet()
        val enabled = settings.getBoolean("auto_enabled", false) && (apps.isNotEmpty() || miniPrograms.isNotEmpty())
        return AutoCaptureOptions(enabled, apps, miniPrograms)
    }

    fun saveAutoCaptureOptions(options: AutoCaptureOptions) {
        settings.edit()
            .putBoolean("auto_enabled", options.enabled)
            .putStringSet("auto_apps", options.apps)
            .putStringSet("auto_wechat_names", options.wechatMiniPrograms)
            .apply()
    }

    fun sessions(): List<PreviewSession> {
        val data = JSONArray(settings.getString("sessions", "[]"))
        return List(data.length()) { i ->
            val entry = data.getJSONObject(i)
            PreviewSession(entry.getString("id"), entry.getString("target"), entry.getLong("created_at"))
        }
    }

    fun createSession(target: String, sessions: List<PreviewSession>): List<PreviewSession> {
        val date = LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE)
        val id = "ses_" + date + "_" + UUID.randomUUID().toString().replace("-", "")
        val updated = listOf(PreviewSession(id, target, System.currentTimeMillis())) + sessions
        val data = JSONArray()
        updated.forEach {
            data.put(JSONObject().put("id", it.id).put("target", it.target).put("created_at", it.createdAt))
        }
        if (!settings.edit().putString("sessions", data.toString()).commit()) {
            throw IOException("无法保存新会话")
        }
        return updated
    }

    fun materials(session: PreviewSession): List<PreviewMaterial> =
        File(root, "materials/" + session.id).listFiles().orEmpty()
            .filter { it.isFile && it.name.endsWith(".bundle.json") }
            .mapNotNull { manifest -> readMaterial(manifest, session) }
            .sortedByDescending { it.capturedAt }

    fun readMaterial(manifest: File, session: PreviewSession): PreviewMaterial? = try {
        val data = JSONObject(manifest.readText())
        val file = File(root, data.getString("raw_path")).canonicalFile
        if (data.getString("session_id") != session.id ||
            file.parentFile != manifest.parentFile?.canonicalFile || !file.isFile
        ) null else PreviewMaterial(
            file, SourceKind.valueOf(data.getString("source_kind")), data.getString("source_app"),
            data.getLong("captured_at"), data.optBoolean("truncated"),
        )
    } catch (_: IOException) {
        null
    } catch (_: JSONException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }
}

internal fun pageText(node: JSONObject): Sequence<String> = sequence {
    for (key in listOf("text", "desc")) {
        val text = node.optString(key)
        if (text.isNotBlank()) yield(text)
    }
    val children = node.getJSONArray("children")
    for (index in 0 until children.length()) yieldAll(pageText(children.getJSONObject(index)))
}
