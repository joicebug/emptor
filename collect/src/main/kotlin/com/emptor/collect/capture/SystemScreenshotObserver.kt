package com.emptor.collect.capture

import android.Manifest
import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private const val SYSTEM_UI = "com.android.systemui"

data class SystemScreenshot(val uri: Uri, val addedAt: Long) {
    val sourceApp: String get() = SYSTEM_UI
}

/** Watch only after an explicit user request. Cancel the caller's job when its session ends. */
class SystemScreenshotObserver(private val resolver: ContentResolver) {
    suspend fun awaitNext(): SystemScreenshot? = withTimeoutOrNull(60_000L) {
        withContext(Dispatchers.IO) {
            val startedAt = System.currentTimeMillis() / 1_000
            val existing = screenshotsSince(startedAt).mapTo(mutableSetOf()) { it.uri }
            changes().conflate().map {
                screenshotsSince(startedAt).firstOrNull { it.uri !in existing }
            }.filterNotNull().first()
        }
    }

    private fun changes() = callbackFlow {
        val observer = object : ContentObserver(null) {
            override fun onChange(selfChange: Boolean) {
                trySend(Unit)
            }
        }
        resolver.registerContentObserver(IMAGES, true, observer)
        trySend(Unit)
        awaitClose { resolver.unregisterContentObserver(observer) }
    }

    private fun screenshotsSince(epochSeconds: Long): List<SystemScreenshot> {
        val id = MediaStore.Images.Media._ID
        val volume = MediaStore.MediaColumns.VOLUME_NAME
        val path = MediaStore.MediaColumns.RELATIVE_PATH
        val date = MediaStore.MediaColumns.DATE_ADDED
        val owner = MediaStore.MediaColumns.OWNER_PACKAGE_NAME
        val pending = MediaStore.MediaColumns.IS_PENDING
        // Filtering on OWNER_PACKAGE_NAME in SQL can hide other apps' rows in MediaProvider.
        return resolver.query(
            IMAGES, arrayOf(id, volume, owner, path, date),
            "$pending = 0 AND $date >= ?", arrayOf(epochSeconds.toString()),
            "$date ASC, $id ASC",
        )?.use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    if (!isSystemScreenshot(cursor.getString(2), cursor.getString(3))) continue
                    val volumeName = cursor.getString(1) ?: continue
                    val collection = MediaStore.Images.Media.getContentUri(volumeName)
                    add(SystemScreenshot(ContentUris.withAppendedId(collection, cursor.getLong(0)), cursor.getLong(4) * 1_000))
                }
            }
        }.orEmpty()
    }

    companion object {
        private val IMAGES = MediaStore.Images.Media.EXTERNAL_CONTENT_URI

        fun hasFullImageAccess(context: Context): Boolean {
            val permission = if (Build.VERSION.SDK_INT >= 33) {
                Manifest.permission.READ_MEDIA_IMAGES
            } else {
                Manifest.permission.READ_EXTERNAL_STORAGE
            }
            return context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
        }
    }
}

/**
 * 判断一条媒体库记录是不是「用户刚截的图」（P56）。
 *
 * 主判据是**路径里有 `Screenshots` 目录**——名称叫截图的目录只放截图，误收风险很低。
 * 不再强制 `owner == com.android.systemui`：鸿蒙（HarmonyOS 4.x）、部分国产 ROM 把
 * 截图交给图库/系统服务写入，`owner_package_name` 会是空串或是别的包名，
 * 按旧口径一律判「不是截图」，用户点了兜底链再截图也收不到。
 * owner 明确是 SystemUI 时照旧算（保留给旧路径没有 Screenshots 段的机器）。
 */
internal fun isSystemScreenshot(owner: String?, path: String?): Boolean {
    val inScreenshotsDir = path?.split('/')
        ?.any { it.equals("Screenshots", ignoreCase = true) } == true
    if (inScreenshotsDir) return true
    return owner == SYSTEM_UI
}
