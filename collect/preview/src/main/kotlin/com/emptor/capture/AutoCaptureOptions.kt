package com.emptor.capture

import com.emptor.collect.capture.CaptureNode
import java.security.MessageDigest
import java.util.Base64

internal const val WECHAT = "com.tencent.mm"
internal const val ALIPAY = "com.eg.android.AlipayGphone"
internal const val TAOBAO = "com.taobao.taobao"
internal const val IDLE_FISH = "com.taobao.idlefish"
internal val SHOPPING_PLATFORMS = mapOf(
    TAOBAO to "淘宝",
    IDLE_FISH to "闲鱼",
    "com.jingdong.app.mall" to "京东",
    "com.xunmeng.pinduoduo" to "拼多多",
)

internal val APP_PACKAGE = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")
private val HOSTS_AND_SYSTEM = setOf(WECHAT, ALIPAY, "com.emptor.capture", "com.android.systemui", "android")
private const val MINI_PROGRAM_ACTIVITY = "com.tencent.mm.plugin.appbrand.ui.AppBrandUI"

internal fun isAutoApp(pkg: String): Boolean =
    pkg.length <= 200 && APP_PACKAGE.matches(pkg) && pkg !in HOSTS_AND_SYSTEM

internal data class AutoCaptureOptions(
    val enabled: Boolean = false,
    val apps: Set<String> = setOf(TAOBAO, IDLE_FISH),
    val wechatMiniPrograms: Set<String> = emptySet(),
) {
    val hasTargets: Boolean get() = apps.isNotEmpty() || wechatMiniPrograms.isNotEmpty()

    fun acceptsWindow(pkg: String, windowClass: String): Boolean {
        if (!enabled) return false
        if (pkg in apps && isAutoApp(pkg)) return true
        return pkg == WECHAT && wechatMiniPrograms.isNotEmpty() &&
            windowClass.startsWith(MINI_PROGRAM_ACTIVITY) &&
            windowClass.removePrefix(MINI_PROGRAM_ACTIVITY).all { it in '0'..'9' }
    }
}

internal data class AutoTarget(val pkg: String, val miniProgram: String? = null) {
    val sessionTarget: String get() = miniProgram?.let { "$pkg/$it" } ?: pkg
}

/** Compare readable content across frames without treating coordinate or window changes as new material. */
internal fun frameFingerprint(root: CaptureNode): String {
    val digest = MessageDigest.getInstance("SHA-256")
    fun visit(node: CaptureNode) {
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
