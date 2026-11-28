package com.emptor.engine.view

import com.emptor.engine.store.EngineFailure
import com.emptor.engine.store.ErrorCode
import com.emptor.engine.store.Material
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** 接口② 的入口：[ViewBuilder] 认材料目录、分发三条路径、把异常统一成 `EngineFailure`。 */
class ViewBuilderTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun material(
        id: String,
        kind: String,
        rawPath: String,
        width: Int? = null,
        height: Int? = null,
        pageKind: String? = null,
    ) = Material(
        materialId = id,
        sessionId = "ses_test",
        rawPath = rawPath,
        sourceKind = kind,
        state = "PROMOTED",
        seq = 1,
        sha256 = "0".repeat(64),
        capturedAt = 1_762_821_000_000,
        pageKind = pageKind,
        width = width,
        height = height,
    )

    private fun stage(dir: File, name: String, content: String): String {
        val sessionDir = File(dir, "materials/ses_test")
        sessionDir.mkdirs()
        File(sessionDir, name).writeText(content, Charsets.UTF_8)
        return "materials/ses_test/$name"
    }

    @Test
    fun `TEXT 材料按 raw_path 读原文`() = runBlocking {
        val dir = tmp.newFolder("store")
        val rawPath = stage(dir, "mt_0003.txt", "运费到付，验货宝走平台，保修剩三个月。\n")
        val doc = ViewBuilder(dir).build(material("mt_0003", Kind.TEXT, rawPath, pageKind = "CHAT"))

        assertEquals(1, doc.items.size)
        assertEquals("运费到付，验货宝走平台，保修剩三个月。", doc.items.single().text)
        assertEquals("CHAT", doc.pageKind)
    }

    @Test
    fun `A11Y 材料把 width height 带进 View`() = runBlocking {
        val dir = tmp.newFolder("store")
        val tree = Fixtures.classpathText("fixtures/mt_0001.tree.json")
        val rawPath = stage(dir, "mt_0001.json", tree)
        val doc = ViewBuilder(dir).build(
            material("mt_0001", Kind.A11Y_TREE, rawPath, width = 1080, height = 2400),
        )
        assertEquals(1080, doc.width)
        assertEquals(2400, doc.height)
        assertEquals(5, doc.items.size)
    }

    @Test
    fun `图片材料没有 OCR 引擎直接报 E_NO_IMAGE`() = runBlocking {
        val dir = tmp.newFolder("store")
        val sessionDir = File(dir, "materials/ses_test").apply { mkdirs() }
        File(sessionDir, "mt_0002.png").writeBytes(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47))
        try {
            ViewBuilder(dir).build(material("mt_0002", Kind.IMAGE, "materials/ses_test/mt_0002.png"))
            fail("应当抛 E_NO_IMAGE")
        } catch (e: EngineFailure) {
            assertEquals(ErrorCode.NO_IMAGE, e.code)
        }
    }

    @Test
    fun `图片材料走注入口的 OCR`() = runBlocking {
        val dir = tmp.newFolder("store")
        val sessionDir = File(dir, "materials/ses_test").apply { mkdirs() }
        File(sessionDir, "mt_0002.png").writeBytes(byteArrayOf(1, 2, 3))
        val ocr = OcrEngine { file ->
            assertTrue("OCR 拿到的应该是原图路径", file.name == "mt_0002.png")
            OcrResult(1080, 2400, listOf(OcrLine("¥4500", listOf(61.2, 22.4, 78.0, 26.1))))
        }
        val doc = ViewBuilder(dir, ocr).build(material("mt_0002", Kind.IMAGE, "materials/ses_test/mt_0002.png"))

        assertEquals(Kind.IMAGE, doc.kind)
        assertEquals(listOf("¥4500"), doc.items.map { it.text })
        assertEquals(2400, doc.height)
    }

    @Test
    fun `截图里的左右标签不会被判成聊天`() = runBlocking {
        val dir = tmp.newFolder("store")
        val sessionDir = File(dir, "materials/ses_test").apply { mkdirs() }
        File(sessionDir, "mt_0003.png").writeBytes(byteArrayOf(1, 2, 3))
        // 商品页的典型形状：左边标签、右边数值，左右各有两行短句——
        // 结构判据会把它当聊天气泡，所以 IMAGE 来源必须关掉结构判据（P61）。
        val ocr = OcrEngine {
            OcrResult(
                1080, 2400,
                listOf(
                    OcrLine("商品介绍", listOf(2.0, 10.0, 20.0, 12.0)),
                    OcrLine("规格参数", listOf(2.0, 14.0, 20.0, 16.0)),
                    OcrLine("¥8999", listOf(60.0, 10.0, 80.0, 12.0)),
                    OcrLine("128G", listOf(60.0, 14.0, 80.0, 16.0)),
                ),
            )
        }
        val doc = ViewBuilder(dir, ocr).build(material("mt_0003", Kind.IMAGE, "materials/ses_test/mt_0003.png"))

        assertEquals(PageKindJudge.PRODUCT, doc.pageKind)
    }

    @Test
    fun `原文件不在报 E_NOT_FOUND`() = runBlocking {
        val dir = tmp.newFolder("store")
        try {
            ViewBuilder(dir).build(material("mt_0009", Kind.TEXT, "materials/ses_test/mt_0009.txt"))
            fail("应当抛 E_NOT_FOUND")
        } catch (e: EngineFailure) {
            assertEquals(ErrorCode.NOT_FOUND, e.code)
        }
    }

    @Test
    fun `未知 source_kind 报 E_SCHEMA_INVALID`() = runBlocking {
        val dir = tmp.newFolder("store")
        val rawPath = stage(dir, "mt_0010.bin", "x")
        try {
            ViewBuilder(dir).build(material("mt_0010", "AUDIO", rawPath))
            fail("应当抛 E_SCHEMA_INVALID")
        } catch (e: EngineFailure) {
            assertEquals(ErrorCode.SCHEMA_INVALID, e.code)
        }
    }
}