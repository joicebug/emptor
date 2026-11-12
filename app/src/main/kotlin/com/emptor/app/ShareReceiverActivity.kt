package com.emptor.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import com.emptor.app.entry.EntryPoint
import com.emptor.engine.api.SubmitItem

/**
 * 分享入口：把系统分享面板送来的文本 / 图片转成 [SubmitItem]。
 * 首日只打日志；接上接口④ 后在 [onCreate] 里调 `submitMaterials(sessionId, items)` 再轮询 `getJobStatus`（TODO A）。
 */
class ShareReceiverActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val items = itemsFrom(intent)
        Log.i(TAG, "收到 ${items.size} 条材料：" + items.joinToString { "${it.kind}/${it.trigger}" })
        finish()
    }

    private fun itemsFrom(intent: Intent?): List<SubmitItem> {
        if (intent == null) return emptyList()

        val uris = collectUris(intent)
        if (uris.isNotEmpty()) {
            return when (intent.action) {
                Intent.ACTION_SEND_MULTIPLE -> EntryPoint.shareItems(uris.map { it.toString() })
                else -> EntryPoint.pickedItems(uris.map { it.toString() })
            }
        }

        val text = intent.getStringExtra(Intent.EXTRA_TEXT)
        return if (text.isNullOrBlank()) emptyList() else listOf(EntryPoint.pasteItem(text))
    }

    /** EXTRA_STREAM（单张）＋ ClipData（多张）都收，按 URI 去重。 */
    private fun collectUris(intent: Intent): List<Uri> {
        val out = mutableListOf<Uri>()
        @Suppress("DEPRECATION")
        val stream = intent.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri
        if (stream != null) out += stream
        intent.clipData?.let { clip ->
            for (i in 0 until clip.itemCount) {
                clip.getItemAt(i)?.uri?.let { out += it }
            }
        }
        return out.distinct()
    }

    private companion object {
        const val TAG = "EmptorShare"
    }
}