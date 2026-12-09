package com.emptor.app.entry

import android.content.Intent
import android.net.Uri
import android.os.Build
import com.emptor.engine.api.SubmitItem

/** Android share input; actual persistence and analysis belong to D's EngineApi. */
sealed interface IncomingShare {
    data class UriFiles(val uris: List<Uri>) : IncomingShare
    data class PlainText(val text: String) : IncomingShare
}

object EntryPoint {
    /**
     * 三个送料入口：分享 / 选图 / 粘贴，包成 [SubmitItem] 交给 D 的 submitMaterials。
     * 落盘、算 sha256、去重、定 seq 全在 D（D 自己实现，不调 C 的类；产出的 CaptureBundle
     * 与 C 采集侧同格式，由 `contracts/schemas/capture_bundle.schema.json` 约束）。
     * session_id 必须由 createSession 拿到；拿不到就走 ERROR 态，不许自己新建会话。
     */
    fun shareItems(uris: List<String>): List<SubmitItem> =
        uris.map { SubmitItem(kind = "IMAGE", uri = it, trigger = "USER_SHARE", provenance = "SHARED") }

    fun pickedItems(uris: List<String>): List<SubmitItem> =
        uris.map { SubmitItem(kind = "IMAGE", uri = it, trigger = "USER_CAPTURE", provenance = "OBSERVED") }

    /** TEXT has no image coordinates; D owns the .txt persistence. */
    fun pasteItem(text: String): SubmitItem =
        SubmitItem(kind = "TEXT", text = text.trim(), trigger = "USER_PASTE", provenance = "USER_NOTE")

    /** Parse ACTION_SEND and ACTION_SEND_MULTIPLE without generating business IDs. */
    fun parse(intent: Intent?): IncomingShare? {
        if (intent == null) return null
        return when (intent.action) {
            Intent.ACTION_SEND -> {
                val stream = streamUri(intent)
                    ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
                if (stream != null) {
                    require(stream.scheme == "content") { "分享文件需要 content URI" }
                    IncomingShare.UriFiles(listOf(stream))
                } else {
                    intent.getCharSequenceExtra(Intent.EXTRA_TEXT)
                        ?.toString()?.takeIf(String::isNotBlank)
                        ?.let(IncomingShare::PlainText)
                }
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val list = streamUris(intent)
                val fromClip = intent.clipData?.let { data ->
                    (0 until data.itemCount).mapNotNull { data.getItemAt(it).uri }
                }.orEmpty()
                val all = (list + fromClip).distinct()
                require(all.all { it.scheme == "content" }) { "分享文件需要 content URI" }
                if (all.isEmpty()) null else IncomingShare.UriFiles(all)
            }
            else -> null
        }
    }

    private fun streamUri(intent: Intent): Uri? =
        if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }

    private fun streamUris(intent: Intent): List<Uri> =
        if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                ?.toList().orEmpty()
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)?.toList().orEmpty()
        }
}
