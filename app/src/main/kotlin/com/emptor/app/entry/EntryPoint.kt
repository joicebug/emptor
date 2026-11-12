package com.emptor.app.entry

import android.content.Intent
import android.net.Uri
import android.os.Build

/** 仅解析 Android 系统分享输入。D 的材料接口统一在 EngineApi.submitMaterials。 */
sealed interface IncomingShare {
    data class UriFiles(val uris: List<Uri>) : IncomingShare
    data class PlainText(val text: String) : IncomingShare
}

object EntryPoint {
    fun parse(intent: Intent?): IncomingShare? {
        if (intent == null) return null
        return when (intent.action) {
            Intent.ACTION_SEND -> {
                val stream = streamUri(intent)
                    ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
                if (stream != null) {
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
