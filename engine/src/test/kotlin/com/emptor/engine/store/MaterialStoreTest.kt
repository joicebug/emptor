package com.emptor.engine.store

import com.emptor.engine.EngineException
import com.emptor.engine.ErrorCodes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * ① ingest 的第一步单测：哈希、去重、大小、会话、哈希不符、seq 单调。
 * 全部跑在临时目录上，不依赖 Android 运行时（Room 第二步换索引后这组用例应仍然通过）。
 */
class MaterialStoreTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun store(max: Long = 20L * 1024 * 1024) = MaterialStore(tmp.newFolder("materials"), max)

    private fun text(bytes: String, session: String = "ses_20261112_a1") = CaptureBundle(
        sessionId = session,
        sourceApp = "local",
        capturedAt = 1762821600000,
        sourceKind = "TEXT",
        trigger = "USER_PASTE",
        rawPath = "",
        masked = 0,
    )

    private fun file(name: String, content: String): File =
        tmp.newFile(name).also { it.writeText(content) }

    @Test
    fun sha256MatchesKnownVector() {
        // "abc" 的 SHA-256 是公开测试向量
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            store().sha256(file("abc.txt", "abc")),
        )
    }

    @Test
    fun ingestWritesRawFileAndBundleWithFirstIds() {
        val store = store()
        store.createSession("ses_20261112_a1")
        val material = store.ingest(text("你好"), file("m1.txt", "你好"))

        assertEquals("mt_0001", material.materialId)
        assertEquals(1, material.seq)
        assertEquals("STAGING", material.state)
        assertEquals("materials/ses_20261112_a1/mt_0001.txt", material.rawPath)

        val dir = File(tmp.root, "materials/ses_20261112_a1")
        assertTrue(File(dir, "mt_0001.txt").isFile)
        assertTrue(File(dir, "mt_0001.bundle.json").isFile)
        // 元数据随文件走：重新解析出来的 bundle 必须自带 material_id 与真实哈希
        val reparsed = CaptureBundle.parse(File(dir, "mt_0001.bundle.json").readText())
        assertEquals("mt_0001", reparsed.materialId)
        assertEquals(material.sha256, reparsed.sha256)
        assertEquals(1, reparsed.seq)
    }

    @Test
    fun sameContentInSameSessionIsDeduped() {
        val store = store()
        store.createSession("ses_20261112_a1")
        val first = store.ingest(text("同一份材料"), file("a.txt", "同一份材料"))
        val second = store.ingest(text("同一份材料"), file("b.txt", "同一份材料"))

        assertEquals(first.materialId, second.materialId)
        assertEquals(1, store.of("ses_20261112_a1").size)
        assertEquals(1, store.of("ses_20261112_a1").maxOf { it.seq })
    }

    @Test
    fun sameContentInAnotherSessionIsNotDeduped() {
        val store = store()
        store.createSession("ses_20261112_a1")
        store.createSession("ses_20261112_b2")
        val first = store.ingest(text("跨会话"), file("a.txt", "跨会话"))
        val second = store.ingest(text("跨会话", "ses_20261112_b2"), file("b.txt", "跨会话"))

        assertNotEquals(first.materialId, second.materialId)
        assertEquals(1, store.of("ses_20261112_a1").size)
        assertEquals(1, store.of("ses_20261112_b2").size)
        assertEquals(1, second.seq) // seq 按会话各自从 1 开始
    }

    @Test
    fun seqIncreasesWithinSession() {
        val store = store()
        store.createSession("ses_20261112_a1")
        store.ingest(text("一"), file("a.txt", "一"))
        store.ingest(text("二"), file("b.txt", "二"))
        val third = store.ingest(text("三"), file("c.txt", "三"))

        assertEquals(listOf(1, 2, 3), store.of("ses_20261112_a1").map { it.seq })
        assertEquals("mt_0003", third.materialId)
    }

    @Test
    fun oversizedMaterialIsRejectedBeforeCopying() {
        val store = store(max = 4)
        store.createSession("ses_20261112_a1")
        val e = assertThrowsEngine { store.ingest(text("一二三四五"), file("big.txt", "一二三四五")) }

        assertEquals(ErrorCodes.TOO_LARGE, e.code)
        assertFalse(File(tmp.root, "materials/ses_20261112_a1").exists())
    }

    @Test
    fun unknownSessionIsRejected() {
        val store = store()
        val e = assertThrowsEngine { store.ingest(text("x"), file("x.txt", "x")) }

        assertEquals(ErrorCodes.SESSION_MISSING, e.code)
    }

    @Test
    fun declaredHashMismatchIsRejected() {
        val store = store()
        store.createSession("ses_20261112_a1")
        val bundle = text("真材料").copy(sha256 = "0".repeat(64))
        val e = assertThrowsEngine { store.ingest(bundle, file("m.txt", "真材料")) }

        assertEquals(ErrorCodes.HASH_MISMATCH, e.code)
    }

    @Test
    fun promoteMovesStagingToPromoted() {
        val store = store()
        store.createSession("ses_20261112_a1")
        val material = store.ingest(text("待提"), file("p.txt", "待提"))

        assertEquals("PROMOTED", store.promote(material.materialId).state)
        assertEquals("PROMOTED", store.byId(material.materialId)?.state)
    }

    private fun assertThrowsEngine(block: () -> Unit): EngineException =
        try {
            block()
            throw AssertionError("预期抛 EngineException，但没有抛")
        } catch (e: EngineException) {
            e
        }
}