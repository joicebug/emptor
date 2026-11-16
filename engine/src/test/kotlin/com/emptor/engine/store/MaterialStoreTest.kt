package com.emptor.engine.store

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 圈① ingest 的单测：哈希、落盘、去重、seq、大小、会话、哈希不符。
 *
 * 全部跑在临时目录上，不依赖 Android 运行时；第二步索引换 Room 后这组用例应原样通过。
 */
class MaterialStoreTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun store(exists: (String) -> Boolean = { true }): MaterialStore =
        MaterialStore(tmp.newFolder("materials"), exists)

    /** 落盘后的会话目录：`<materialsDir>/materials/<session_id>/`（META_ROOT 再套一层）。 */
    private fun sessionDir(sessionId: String): File = File(tmp.root, "materials/materials/$sessionId")

    private fun textFile(name: String, content: String): File =
        tmp.newFile(name).also { it.writeText(content, Charsets.UTF_8) }

    private fun bundleJson(
        sessionId: String,
        rawPath: String,
        sha256: String? = null,
        sourceKind: String = "TEXT",
    ): String {
        val sha = if (sha256 != null) ",\n  \"sha256\": \"$sha256\"" else ""
        return """
            {
              "schema_version": "1.0",
              "session_id": "$sessionId",
              "source_app": "com.tencent.mm",
              "captured_at": 1762821600000,
              "source_kind": "$sourceKind",
              "trigger": "USER_PASTE",
              "raw_path": "$rawPath",
              "masked": 0$sha
            }
        """.trimIndent()
    }

    @Test
    fun sha256MatchesKnownVector() {
        // "abc" 的 SHA-256 是公开测试向量
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            store().sha256(textFile("abc.txt", "abc")),
        )
    }

    @Test
    fun stageTextStoresRawBundleAndIndex() {
        val store = store()
        val material = store.stageText("ses_20261112_a1", "local", "你好", "USER_PASTE")

        assertEquals("mt_0001", material.materialId)
        assertEquals(1, material.seq)
        assertEquals("STAGING", material.state)
        assertEquals("materials/ses_20261112_a1/mt_0001.txt", material.rawPath)
        assertTrue(File(sessionDir("ses_20261112_a1"), "mt_0001.txt").isFile)
        // 元数据随文件走：bundle 里要带 D 补的 material_id 与 seq
        val bundle = File(sessionDir("ses_20261112_a1"), "mt_0001.bundle.json").readText()
        assertTrue(bundle.contains("mt_0001"))
        assertTrue(bundle.contains("\"seq\""))
        assertTrue(File(tmp.root, "materials/index.json").isFile)
    }

    @Test
    fun sameContentInSameSessionIsDeduped() {
        val store = store()
        val first = store.stageText("ses_20261112_a1", "local", "同一份材料", "USER_PASTE")
        val second = store.stageText("ses_20261112_a1", "local", "同一份材料", "USER_PASTE")

        assertEquals(first.materialId, second.materialId)
        assertEquals(1, store.bySession("ses_20261112_a1").size)
        assertEquals(first.materialId, store.findDuplicate("ses_20261112_a1", first.sha256))
    }

    @Test
    fun sameContentInAnotherSessionIsNotDeduped() {
        val store = store()
        val first = store.stageText("ses_20261112_a1", "local", "跨会话", "USER_PASTE")
        val second = store.stageText("ses_20261112_b2", "local", "跨会话", "USER_PASTE")

        assertNotEquals(first.materialId, second.materialId)
        assertEquals(1, store.bySession("ses_20261112_a1").size)
        assertEquals(1, store.bySession("ses_20261112_b2").size)
        assertEquals(1, second.seq) // seq 按会话各自从 1 开始
    }

    @Test
    fun seqIncreasesWithinSession() {
        val store = store()
        store.stageText("ses_20261112_a1", "local", "一", "USER_PASTE")
        store.stageText("ses_20261112_a1", "local", "二", "USER_PASTE")
        val third = store.stageText("ses_20261112_a1", "local", "三", "USER_PASTE")

        assertEquals(listOf(1, 2, 3), store.bySession("ses_20261112_a1").map { it.seq })
        assertEquals("mt_0003", third.materialId)
    }

    @Test
    fun oversizedMaterialIsRejectedWithoutLeavingHalfFile() {
        val store = store()
        val tooBig = ByteArray((MaterialStore.MAX_RAW_BYTES + 1).toInt())
        val failure = assertThrowsEngine {
            store.stageBytes("ses_20261112_a1", "local", "TEXT", "txt", tooBig, "USER_PASTE")
        }

        assertEquals(ErrorCode.TOO_LARGE, failure.code)
        val dir = sessionDir("ses_20261112_a1")
        val leftovers = dir.listFiles()
            ?.filter { it.name.startsWith("mt_") || it.name.startsWith(".incoming-") }
            ?: emptyList()
        assertTrue("超限材料不许留下半截文件：$leftovers", leftovers.isEmpty())
        assertTrue(store.bySession("ses_20261112_a1").isEmpty())
    }

    @Test
    fun unknownSessionIsRejected() {
        val store = store { it == "ses_20261112_a1" }
        val failure = assertThrowsEngine {
            store.stageText("ses_20261112_b2", "local", "x", "USER_PASTE")
        }

        assertEquals(ErrorCode.SESSION_MISSING, failure.code)
    }

    @Test
    fun ingestReadsBundleFromDropDirectoryAndRewritesMetadata() {
        val store = store()
        val session = "ses_20261112_a1"
        val drop = File(tmp.root, "drop").apply { mkdirs() }
        val raw = File(drop, "m.txt").apply { writeText("卖家说九成新", Charsets.UTF_8) }
        val sha = store.sha256(raw)
        val bundle = File(drop, "m.bundle.json").apply {
            writeText(bundleJson(session, "m.txt", sha), Charsets.UTF_8)
        }

        val material = store.ingest(bundle)

        assertEquals("mt_0001", material.materialId)
        assertEquals("materials/$session/mt_0001.txt", material.rawPath)
        assertEquals(sha, material.sha256)
        assertEquals(1, material.seq)
        assertTrue(File(sessionDir(session), "mt_0001.txt").isFile)
        val rewritten = File(sessionDir(session), "mt_0001.bundle.json").readText()
        assertTrue(rewritten.contains("mt_0001"))
        assertTrue(rewritten.contains("materials/$session/mt_0001.txt"))
    }

    @Test
    fun declaredHashMismatchIsRejected() {
        val store = store()
        val drop = File(tmp.root, "drop").apply { mkdirs() }
        File(drop, "m.txt").writeText("真材料", Charsets.UTF_8)
        val bundle = File(drop, "m.bundle.json").apply {
            writeText(bundleJson("ses_20261112_a1", "m.txt", "0".repeat(64)), Charsets.UTF_8)
        }

        val failure = assertThrowsEngine { store.ingest(bundle) }

        assertEquals(ErrorCode.HASH_MISMATCH, failure.code)
        assertTrue(store.bySession("ses_20261112_a1").isEmpty())
    }

    @Test
    fun ingestPendingTakesBundlesCollectorLeftInSharedRoot() {
        val store = store()
        val session = "ses_20261112_a1"
        collectorBundle(session, "shot-1", "第一张")
        collectorBundle(session, "shot-2", "第二张")

        val first = store.ingestPending()

        assertEquals(2, first.ingested)
        assertTrue(first.failed.isEmpty())
        assertEquals(listOf("mt_0001", "mt_0002"), store.bySession(session).map { it.materialId })
        // 入库后元数据回写成 D 的形态，C 的原件还在原处（不搬家，P21）
        assertTrue(File(sessionDir(session), "mt_0001.bundle.json").isFile)
        assertTrue(File(tmp.root, "materials/materials/$session/shot-1.bundle.json").isFile)
    }

    @Test
    fun ingestPendingIsIdempotentAcrossCalls() {
        val store = store()
        val session = "ses_20261112_a1"
        collectorBundle(session, "shot-1", "只有一条")
        assertEquals(1, store.ingestPending().ingested)

        val second = store.ingestPending()

        assertEquals(0, second.ingested)
        assertEquals(1, store.bySession(session).size)
    }

    @Test
    fun ingestPendingSkipsBrokenBundleButKeepsTheRest() {
        val store = store()
        val session = "ses_20261112_a1"
        collectorBundle(session, "ok-1", "好的")
        File(File(tmp.root, "materials/materials/$session"), "bad.bundle.json")
            .writeText("{ 这不是 json", Charsets.UTF_8)

        val scan = store.ingestPending()

        assertEquals(1, scan.ingested)
        assertEquals(listOf("bad.bundle.json"), scan.failed)
    }

    /** 模拟 C：把原件与 `<stem>.bundle.json` 一起写进共享私有根，不碰 D 的代码。 */
    private fun collectorBundle(sessionId: String, stem: String, text: String): File {
        val dir = File(tmp.root, "materials/materials/$sessionId").apply { mkdirs() }
        File(dir, "$stem.txt").writeText(text, Charsets.UTF_8)
        return File(dir, "$stem.bundle.json").apply {
            writeText(bundleJson(sessionId, "$stem.txt"), Charsets.UTF_8)
        }
    }

    private fun assertThrowsEngine(block: () -> Unit): EngineFailure =
        try {
            block()
            throw AssertionError("预期抛 EngineFailure，但没有抛")
        } catch (e: EngineFailure) {
            e
        }
}