package com.emptor.collect.service

import android.os.Build
import androidx.annotation.ChecksSdkIntAtLeast

@ChecksSdkIntAtLeast(api = 30)
internal fun supportsScreenshot(sdk: Int = Build.VERSION.SDK_INT): Boolean = sdk >= 30

// Android settings expose the switch, not the user's action in the consent dialog.
// Only an explicitly observed refusal (e.g. in a supervised test) counts as declined.
internal enum class ReadDisconnect(val message: String, val recover: Boolean = false) {
    DECLINED("用户已拒绝读屏授权"),
    DISABLED("系统无障碍服务已关闭，读屏已停止"),
    DISCONNECTED("无障碍服务已断开，读屏已停止"),
    REBIND("无障碍服务被系统重启，正在恢复读屏", true),
}

internal fun readDisconnect(enabled: Boolean?, wanted: Boolean, declined: Boolean = false): ReadDisconnect = when {
    declined -> ReadDisconnect.DECLINED
    enabled == false -> ReadDisconnect.DISABLED
    enabled == true && wanted -> ReadDisconnect.REBIND
    else -> ReadDisconnect.DISCONNECTED
}
