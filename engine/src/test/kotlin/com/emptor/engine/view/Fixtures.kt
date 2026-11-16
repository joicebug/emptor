package com.emptor.engine.view

import org.json.JSONObject
import java.io.File

/**
 * 契约 fixture 的读取器：单测直接拿 `contracts/fixtures/used-camera/` 里的 golden 文件比对，
 * 不复制一份到测试资源里——复制出来的副本迟早和契约底稿对不上。
 *
 * 工作目录是 `engine/`，往上找到仓库根（以 `contracts/schemas/view.schema.json` 为锚）。
 */
object Fixtures {

    val repoRoot: File by lazy {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            if (File(dir, "contracts/schemas/view.schema.json").isFile) return@lazy dir
            dir = dir.parentFile
        }
        error("找不到仓库根（没有 contracts/schemas/view.schema.json），当前目录：${File("").absolutePath}")
    }

    fun usedCamera(relative: String): File = File(repoRoot, "contracts/fixtures/used-camera/$relative")

    fun goldenView(materialId: String): JSONObject =
        JSONObject(usedCamera("views/$materialId.view.json").readText(Charsets.UTF_8))

    fun classpathText(resource: String): String {
        val stream = Fixtures::class.java.classLoader!!.getResourceAsStream(resource)
            ?: error("测试资源不存在：$resource")
        return stream.use { it.readBytes().toString(Charsets.UTF_8) }
    }
}