package com.emptor.app.ui.components

import java.net.URI

/** 只看协议与主机名，判断这个字符串能否作为网页地址打开；不做联网检查。 */
internal fun parseWebUrl(raw: String?): URI? {
    val value = raw?.trim()?.takeIf { it.isNotBlank() } ?: return null
    val uri = runCatching { URI(value.substringBefore('#')) }.getOrNull() ?: return null
    val scheme = uri.scheme?.lowercase()
    if (scheme != "http" && scheme != "https") return null
    if (uri.host.isNullOrBlank()) return null
    return uri
}

internal fun isOpenableUrl(url: String?): Boolean = parseWebUrl(url) != null
