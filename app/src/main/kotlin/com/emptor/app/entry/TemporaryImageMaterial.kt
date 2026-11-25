package com.emptor.app.entry

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.util.UUID

/** Copy while the sender's temporary grant is valid. Only D assigns material IDs. */
internal class TemporaryImageMaterial(context: Context) {
    private val app = context.applicationContext
    private val directory = File(app.filesDir, "pending_materials/images")
    private val authority = "${app.packageName}.fileprovider"

    fun stage(uris: List<String>): List<String> = synchronized(lock) {
        require(uris.isNotEmpty() && uris.size <= 20) { "每次最多选择 20 张图片" }
        check(directory.isDirectory || directory.mkdirs())
        var remaining = 100L * 1024 * 1024 - directory.listFiles().orEmpty().sumOf { it.length() }
        val created = mutableListOf<File>()
        try {
            uris.distinct().map { raw ->
                val source = Uri.parse(raw)
                require(source.scheme == "content") { "需要有效的图片分享地址" }
                val file = File(directory, "image-${UUID.randomUUID()}.img")
                created += file
                app.contentResolver.openInputStream(source)?.use { input ->
                    file.outputStream().use { output ->
                        val buffer = ByteArray(8192)
                        var size = 0L
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            check(n > 0) { "图片读取中断" }
                            size += n
                            remaining -= n
                            require(size <= 20L * 1024 * 1024) { "单张图片不能超过 20 MB" }
                            require(remaining >= 0) { "临时图片空间不足，请先处理或放弃待提交图片" }
                            output.write(buffer, 0, n)
                        }
                        require(size > 0) { "图片没有内容" }
                    }
                } ?: error("图片不可读取")
                FileProvider.getUriForFile(app, authority, file).toString()
            }
        } catch (e: Exception) {
            created.forEach { it.delete() }
            throw e
        }
    }

    fun release(uris: List<String>) = synchronized(lock) {
        uris.forEach { raw ->
            val uri = Uri.parse(raw)
            val name = uri.lastPathSegment
            if (uri.authority == authority && name != null &&
                name.matches(Regex("image-[0-9a-f-]{36}\\.img"))) {
                File(directory, name).delete()
            }
        }
    }

    /** Only prune unreferenced files after the durable journal was read successfully. */
    fun prune(referenced: List<String>) = synchronized(lock) {
        val names = referenced.mapNotNull { Uri.parse(it).lastPathSegment }.toSet()
        directory.listFiles()?.filter {
            it.name !in names && it.lastModified() < System.currentTimeMillis() - 24 * 60 * 60 * 1000L
        }?.forEach { it.delete() }
        Unit
    }

    companion object { private val lock = Any() }
}
