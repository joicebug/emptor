package com.emptor.app.entry

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.util.UUID

/**
 * 用户主动粘贴或分享纯文本时，只制作等待提交的 UTF-8 文件 URI。
 * C/D 负责正式落盘、元数据与哈希；这里不会生成 material_id。
 */
class TemporaryTextMaterial(private val context: Context) {
    fun createUri(text: String): Uri {
        require(text.isNotBlank()) { "没有可提交的文字" }
        val bytes = text.toByteArray(Charsets.UTF_8)
        require(bytes.size <= 20 * 1024 * 1024) { "E_TOO_LARGE：单文件超过 20 MB" }
        val directory = File(context.cacheDir, "pending_materials")
        check(directory.isDirectory || directory.mkdirs()) { "无法创建临时材料文件夹" }
        val file = File(directory, "paste-${UUID.randomUUID()}.txt")
        file.writeBytes(bytes)
        return FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file,
        )
    }
}
