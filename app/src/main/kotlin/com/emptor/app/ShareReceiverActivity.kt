package com.emptor.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity

/** 系统分享独立入口：仅转发 Intent 到 MainActivity，不解析交易内容。 */
class ShareReceiverActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val forwarded = Intent(this, MainActivity::class.java).apply {
            action = intent?.action
            type = intent?.type
            intent?.extras?.let(::putExtras)
            clipData = intent?.clipData
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            addFlags((intent?.flags ?: 0) and Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(forwarded)
        finish()
    }
}
