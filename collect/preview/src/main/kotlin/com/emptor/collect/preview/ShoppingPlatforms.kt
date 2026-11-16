package com.emptor.collect.preview

internal const val TAOBAO = "com.taobao.taobao"
internal const val IDLE_FISH = "com.taobao.idlefish"
internal val SHOPPING_PLATFORMS = mapOf(
    TAOBAO to "淘宝",
    IDLE_FISH to "闲鱼",
    "com.jingdong.app.mall" to "京东",
    "com.xunmeng.pinduoduo" to "拼多多",
)

internal fun defaultAutoCapture() = com.emptor.collect.service.AutoCaptureOptions(apps = setOf(TAOBAO, IDLE_FISH))
