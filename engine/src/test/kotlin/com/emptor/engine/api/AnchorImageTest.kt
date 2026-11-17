package com.emptor.engine.api

import com.emptor.engine.store.Material
import com.emptor.engine.store.MaterialStore
import com.emptor.engine.store.SessionStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * `getAnchorImage` 的 `rect`：百分比框 → 像素矩形。
 *
 * 不碰 BitmapFactory（JVM 单测里它只有桩）：宽高从 `Material.width/height` 来，
 * 也就是 ② 建 View 时读到的那两个数。真实设备上宽高缺失才会去读文件头。
 */
class AnchorImageTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private class Env(val root: File) {
        val sessions = SessionStore(root)
        val store = MaterialStore(root, sessions::exists)
        val api = EngineApiImpl(
            rootDir = root,
            uriReader = UriReader { null },
            scope = CoroutineScope(Dispatchers.Unconfined),
        )
    }

    private fun env(): Env = Env(tmp.newFolder("engine"))

    private fun seed(env: Env): ByteArray =
        byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A).also {
            File(env.root, "seed.png").writeBytes(it)
        }

    private fun stage(env: Env, width: Int? = 400, height: Int? = 800): Material {
        val session = env.sessions.create("测试")
        return env.store.stageImage(
            sessionId = session.sessionId,
            sourceApp = "com.taobao.taobao",
            bytes = seed(env),
            trigger = "USER_SHARE",
            width = width,
            height = height,
        )
    }

    @Test
    fun `框按 400x800 换算成像素`() {
        val env = env()
        val material = stage(env)

        val ok = env.api.getAnchorImage(material.materialId, listOf(10.0, 20.0, 60.0, 50.0)) as EngineResult.Ok
        assertEquals(listOf(40.0, 160.0, 240.0, 400.0), ok.data.rect)
    }

    @Test
    fun `box 为空时 rect 为 null（整图）`() {
        val env = env()
        val material = stage(env)

        val ok = env.api.getAnchorImage(material.materialId, null) as EngineResult.Ok
        assertNull(ok.data.rect)
        assertTrue(ok.data.imagePath.endsWith(".png"))
    }

    @Test
    fun `越界或反了的框退回整图，不报错`() {
        val env = env()
        val material = stage(env)

        fun rect(box: List<Double>) =
            (env.api.getAnchorImage(material.materialId, box) as EngineResult.Ok).data.rect

        assertNull(rect(listOf(60.0, 20.0, 10.0, 50.0)))
        assertNull(rect(listOf(-1.0, 20.0, 60.0, 50.0)))
        assertNull(rect(listOf(10.0, 20.0, 10.0, 50.0)))
        assertNull(rect(listOf(10.0, 20.0, 60.0)))
    }

    @Test
    fun `宽高未知时退回整图`() {
        val env = env()
        val material = stage(env, width = null, height = null)

        val ok = env.api.getAnchorImage(material.materialId, listOf(10.0, 20.0, 60.0, 50.0)) as EngineResult.Ok
        assertNull(ok.data.rect)
    }
}