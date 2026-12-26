package com.emptor.collect.service

import com.emptor.collect.capture.CaptureNode
import com.emptor.collect.capture.isValidSessionId
import java.security.MessageDigest
import java.util.Base64

const val WECHAT = "com.tencent.mm"
internal const val ALIPAY = "com.eg.android.AlipayGphone"
internal val APP_PACKAGE = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")
private val HOSTS_AND_SYSTEM = setOf(WECHAT, ALIPAY, "com.android.systemui", "android")
private const val MINI_PROGRAM_ACTIVITY = "com.tencent.mm.plugin.appbrand.ui.AppBrandUI"

internal fun isMiniProgramWindow(windowClass: String): Boolean =
    windowClass.startsWith(MINI_PROGRAM_ACTIVITY) &&
        windowClass.removePrefix(MINI_PROGRAM_ACTIVITY).all { it in '0'..'9' }

fun isExternalAppPackage(pkg: String, hostPackage: String): Boolean =
    pkg.length <= 200 && pkg != hostPackage && APP_PACKAGE.matches(pkg)

fun isAutoApp(pkg: String, hostPackage: String): Boolean =
    isExternalAppPackage(pkg, hostPackage) && pkg !in HOSTS_AND_SYSTEM

data class AutoCaptureOptions(
    val enabled: Boolean = false,
    val apps: Set<String> = emptySet(),
    val wechatMiniPrograms: Set<String> = emptySet(),
) {
    val hasTargets: Boolean get() = apps.isNotEmpty() || wechatMiniPrograms.isNotEmpty()

    internal fun canStartAutomatically(sessionId: String?, manualReadActive: Boolean): Boolean =
        enabled && hasTargets && isValidSessionId(sessionId) && !manualReadActive

    internal fun acceptsWindow(pkg: String, windowClass: String, hostPackage: String): Boolean {
        if (!enabled || pkg == hostPackage) return false
        if (pkg in apps && isAutoApp(pkg, hostPackage)) return true
        return pkg == WECHAT && wechatMiniPrograms.isNotEmpty() &&
            isMiniProgramWindow(windowClass)
    }
}

data class AutoTarget(val pkg: String, val miniProgram: String? = null) {
    val sessionTarget: String get() = miniProgram?.let { "$pkg/$it" } ?: pkg
}

/** Compare readable content across frames without treating coordinate or window changes as new material. */
internal fun frameFingerprint(root: CaptureNode): String {
    val digest = MessageDigest.getInstance("SHA-256")
    fun visit(node: CaptureNode) {
        if (node.selectionState != 0) {
            digest.update(node.selectionState.toByte())
            digest.update(node.vid.toByteArray(Charsets.UTF_8))
            digest.update(0)
        }
        for (value in listOf(node.text, node.desc)) {
            if (value.isNotBlank()) {
                digest.update(value.toByteArray(Charsets.UTF_8))
                digest.update(0)
            }
        }
        node.children.forEach(::visit)
    }
    visit(root)
    return Base64.getEncoder().encodeToString(digest.digest())
}
