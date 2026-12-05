package com.emptor.engine.store

import com.emptor.engine.view.Kind
import com.emptor.engine.view.Provenance
import com.emptor.engine.view.ViewBuilder
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * B04：来源身份（`provenance`）从材料一路带到 View。
 *
 * 三条断言对应三件容易做错的事：
 * 1. 1.2 的新材料**必须**写 provenance，缺了要在入库时就拦住，不能悄悄补成 OBSERVED；
 * 2. 1.0 / 1.1 的旧材料没有这个字段是正常的，读入按 OBSERVED 补，不追溯；
 * 3. `USER_NOTE` 要能原样到 View——它是 B 判「不产生 VALUE」的唯一依据，半路丢了就等于没做。
 */
class ProvenanceTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun store(): MaterialStore = MaterialStore(tmp.newFolder("materials"), { true })

    private fun bundleText(session: String, version: String, provenance: String?): String {
        val prov = if (provenance == null) "" else """,
              "provenance": "$provenance""""
        return """
            {
              "schema_version": "$version",
              "session_id": "$session",
              "source_app": "com.tencent.mm",
              "captured_at": 1762821600000,
              "source_kind": "TEXT",
              "trigger": "USER_PASTE",
              "raw_path": "m.txt",
              "masked": 0$prov
            }
            """.trimIndent()
    }

    private fun dropBundle(text: String): File {
        val drop = File(tmp.root, "drop").apply { mkdirs() }
        File(drop, "m.txt").writeText("卖家说九成新，包邮", Charsets.UTF_8)
        return File(drop, "m.bundle.json").apply { writeText(text, Charsets.UTF_8) }
    }

    private fun failureOf(block: () -> Unit): EngineFailure {
        try {
            block()
        } catch (e: EngineFailure) {
            return e
        }
        fail("期望抛 EngineFailure，实际没有抛")
        throw AssertionError("unreachable")
    }

    @Test
    fun `1_2 缺 provenance 在入库时就拦下`() {
        val bundle = dropBundle(bundleText("ses_20261112_a1", "1.2", null))

        val failure = failureOf { store().ingest(bundle) }

        assertEquals(ErrorCode.SCHEMA_INVALID, failure.code)
        assertTrue("报错要点名缺的是 provenance：${failure.message}", failure.message.orEmpty().contains("provenance"))
    }

    @Test
    fun `1_0 旧材料没有 provenance，按 OBSERVED 读`() {
        val bundle = dropBundle(bundleText("ses_20261112_a1", "1.0", null))

        val material = store().ingest(bundle)

        assertEquals(BundleMeta.PROVENANCE_OBSERVED, material.provenance)
    }

    @Test
    fun `1_2 的 USER_NOTE 原样读回来`() {
        val bundle = dropBundle(bundleText("ses_20261112_a1", "1.2", BundleMeta.PROVENANCE_USER_NOTE))

        val material = store().ingest(bundle)

        assertEquals(BundleMeta.PROVENANCE_USER_NOTE, material.provenance)
    }

    @Test
    fun `未知 provenance 值被拒`() {
        val bundle = dropBundle(bundleText("ses_20261112_a1", "1.2", "SOMEBODY_SAID"))

        val failure = failureOf { store().ingest(bundle) }

        assertEquals(ErrorCode.SCHEMA_INVALID, failure.code)
    }

    @Test
    fun `建 View 时把来源身份带过去`() = runBlocking {
        val dir = tmp.newFolder("materials")
        val session = "ses_20261112_a1"
        val sub = File(dir, "materials/$session").apply { mkdirs() }
        File(sub, "mt_0001.txt").writeText("卖家说包邮", Charsets.UTF_8)
        val material = Material(
            materialId = "mt_0001",
            sessionId = session,
            rawPath = "materials/$session/mt_0001.txt",
            sourceKind = Kind.TEXT,
            state = "PROMOTED",
            seq = 1,
            sha256 = "0".repeat(64),
            capturedAt = 1L,
            provenance = Provenance.USER_NOTE,
        )

        val doc = ViewBuilder(dir).build(material)

        assertEquals(Provenance.USER_NOTE, doc.provenance)
        assertTrue(
            "落盘的 View 也要带 provenance：${doc.toJsonString()}",
            doc.toJsonString().contains("\"provenance\": \"USER_NOTE\""),
        )
    }
}