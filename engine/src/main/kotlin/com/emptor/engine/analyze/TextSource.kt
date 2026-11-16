package com.emptor.engine.analyze

import android.content.res.AssetManager
import java.io.File

/**
 * 提示词与 schema 的读取口。
 *
 * 引擎不直接 `Context.assets`——`:engine` 是纯逻辑库，测试里也拿不到 `AssetManager`。
 * 运行期由 `:app` 传 `AssetTextSource(assets)`（配 `BuildConfig.PROMPT_DIR`），
 * 单测传 [DirTextSource] 指向仓库里的 `prompts/` 与 `contracts/schemas/`。
 *
 * 读不到返回 null，不抛异常：调用方统一翻成 `E_NOT_FOUND` 或 `E_SCHEMA_INVALID`。
 */
fun interface TextSource {
    fun read(name: String): String?
}

/** 从 APK 的 assets 目录读；[dir] 为空表示 assets 根。 */
class AssetTextSource(
    private val assets: AssetManager,
    private val dir: String = "",
) : TextSource {

    override fun read(name: String): String? {
        val path = if (dir.isBlank()) name else "$dir/$name"
        return try {
            assets.open(path).bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (missing: Exception) {
            null
        }
    }
}

/** 从磁盘目录读，给单测和本机脚本用。 */
class DirTextSource(private val dir: File) : TextSource {

    override fun read(name: String): String? {
        val file = File(dir, name)
        return if (file.isFile) file.readText(Charsets.UTF_8) else null
    }
}