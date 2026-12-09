package com.emptor.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Debug 构建专用：给 adb 一个不经过 uiautomator 的控制面。
 *
 * `uiautomator dump` 会让系统销毁并重建无障碍服务，用它做自动化测试本身就会打断监听；
 * 这个 receiver 直接调 [com.emptor.app.capture.ManualCapture]，状态写 logcat 与
 * `filesDir/debug_capture.log`，agent 只读结果，不抓界面。
 */
class DebugControlReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? EmptorApplication ?: return
        val capture = app.manualCapture
        when (intent.action) {
            ACTION_START -> {
                val asked = intent.getStringExtra(EXTRA_TARGET)?.trim().orEmpty()
                val target = asked.ifBlank { capture.selectedTarget }
                val session = app.currentSessionId
                if (session == null) {
                    report(context, "start:failed 没有当前会话")
                    return
                }
                if (target.isBlank()) {
                    report(context, "start:failed 缺少 target（--es target com.taobao.taobao）")
                    return
                }
                capture.selectTarget(target)
                capture.start(session, target)
                report(context, "start:queued session=$session target=$target")
            }

            ACTION_TARGET -> {
                val target = intent.getStringExtra(EXTRA_TARGET)?.trim().orEmpty()
                if (target.isBlank()) {
                    report(context, "target:failed 缺少 target")
                    return
                }
                capture.selectTarget(target)
                report(context, "target:ok $target")
            }

            ACTION_STOP -> {
                capture.stop()
                report(context, "stop:ok")
            }

            ACTION_SAVE -> {
                capture.saveAll { id -> report(context, "save:done session=$id") }
                report(context, "save:queued")
            }

            ACTION_STATUS -> report(context, "status ${status(app)}")

            ACTION_ANALYZE -> {
                val session = app.currentSessionId
                if (session == null) {
                    report(context, "analyze:failed 没有当前会话")
                    return
                }
                val pending = goAsync()
                report(context, "analyze:queued session=$session")
                kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
                    try {
                        // 用 force 版：材料都分析过时非 force 会直接跳过整条链，分组也不会重算。
                        val result = app.engine.retryAnalysis(session)
                        report(context, "analyze:done $result")
                    } catch (t: Throwable) {
                        report(context, "analyze:failed ${t.javaClass.simpleName}: ${t.message}")
                    } finally {
                        pending.finish()
                    }
                }
            }

            else -> report(context, "unknown action=${intent.action}")
        }
    }

    private fun status(app: EmptorApplication): String {
        val capture = app.manualCapture
        val service = app.captureService ?: com.emptor.collect.service.CaptureService.live
        return buildString {
            append("session=${app.currentSessionId ?: "null"}")
            append(" service=${if (service == null) "null" else "connected"}")
            append(" serviceReading=${service?.isReading ?: false}")
            append(" reading=${capture.reading}")
            append(" busy=${capture.busy}")
            append(" target=${capture.selectedTarget}")
            append(" desired=${app.desiredRead}")
            append(" pages=${capture.pages.size}")
            append(" written=${capture.pageProgress.written} pending=${capture.pageProgress.pending} failed=${capture.pageProgress.failed}")
            append(" recovering=${capture.recovering} needsSettings=${capture.recoveryNeedsSettings}")
            append(" shots=${capture.shots.size}")
            append(" watching=${capture.watching}")
            append(" notice=${capture.notice ?: "null"}")
        }
    }

    private fun report(context: Context, message: String) {
        Log.w(TAG, message)
        runCatching {
            File(context.filesDir, "debug_capture.log").appendText(message + "\n")
        }
    }

    companion object {
        const val TAG = "EmptorDbg"
        const val ACTION_START = "com.emptor.app.DEBUG_START"
        const val ACTION_STOP = "com.emptor.app.DEBUG_STOP"
        const val ACTION_SAVE = "com.emptor.app.DEBUG_SAVE"
        const val ACTION_STATUS = "com.emptor.app.DEBUG_STATUS"
        const val ACTION_TARGET = "com.emptor.app.DEBUG_TARGET"
        const val ACTION_ANALYZE = "com.emptor.app.DEBUG_ANALYZE"
        const val EXTRA_TARGET = "target"
    }
}