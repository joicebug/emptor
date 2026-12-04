package com.emptor.app.entry

import android.content.Context
import com.emptor.collect.service.AutoCaptureOptions

/**
 * 自动读取的开关（用户显式打开才生效）。
 *
 * 默认是关的：读屏必须由用户开、开着时有常驻通知，这是《项目约定》§2.2 的硬要求。
 * 这个开关只决定「切到目标应用时要不要自动开始读」，不改变通知那一层。
 */
object AutoReadPrefs {
    private const val FILE = "emptor_auto_read"
    private const val KEY = "enabled"
    private const val KEY_TARGET = "target"

    internal val targets = linkedMapOf(
        "com.android.chrome" to "Chrome",
        "com.jingdong.app.mall" to "京东",
        "com.taobao.taobao" to "淘宝",
        "com.taobao.idlefish" to "闲鱼",
        "com.tencent.mm" to "微信",
    )
    val apps: Set<String> = targets.keys

    fun enabled(context: Context): Boolean =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(KEY, false)

    fun load(context: Context): AutoCaptureOptions =
        AutoCaptureOptions(enabled = enabled(context), apps = apps)

    fun save(context: Context, on: Boolean) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean(KEY, on).apply()
    }

    /** 上次选的目标应用；换会话、重启 App 后不用每次重选。 */
    fun target(context: Context): String? =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY_TARGET, null)

    fun saveTarget(context: Context, packageName: String) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString(KEY_TARGET, packageName).apply()
    }
}
