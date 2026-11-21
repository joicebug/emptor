package com.emptor.engine.privacy

import com.emptor.engine.store.EngineFailure
import com.emptor.engine.store.ErrorCode
import com.emptor.engine.store.MaterialStore
import com.emptor.engine.view.Align
import com.emptor.engine.view.ExtractorVersion
import com.emptor.engine.view.Kind
import com.emptor.engine.view.ViewDoc
import com.emptor.engine.view.ViewItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** 出站两道闸：该遮的遮、该拦的拦。 */
class OutboundMaskerTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val root: File get() = tmp.root
    private val store by lazy { MaterialStore(root) { true } }

    @Test
    fun `有敏感串就遮并落遮盖副本、材料标 masked`() {
        val material = store.stageText("ses_20261118_a1", "com.test", "电话 13812345678", "USER_PASTE")
        val view = textView(material.materialId, "电话 13812345678")
        val masker = OutboundMasker(root, store)

        val out = masker.prepare(view, material)

        assertFalse(out.items.single().text.contains("13812345678"))
        assertTrue(File(root, "materials/ses_20261118_a1/${material.materialId}.masked.view.json").isFile)
        val after = store.material(material.materialId)!!
        assertEquals(1, after.masked)
        assertTrue(after.maskedPath!!.endsWith(".masked.view.json"))
        assertTrue(File(root, "materials/ses_20261118_a1/${material.materialId}.maskmap.json").isFile)
    }

    @Test
    fun `遮过的引用能按对照表换回原文`() {
        val material = store.stageText("ses_20261118_a1", "com.test", "电话 13812345678", "USER_PASTE")
        val view = textView(material.materialId, "电话 13812345678")
        val masked = OutboundMasker(root, store).prepare(view, material).items.single().text
        assertTrue(masked, masked.contains("█"))

        // 模型看到的是遮过的字，它引用的也就是遮过的字；A 要看到原文（P35）
        val restored = QuoteRestorer(root).restore("ses_20261118_a1", material.materialId, masked)
        assertEquals("电话 13812345678", restored)
    }

    @Test
    fun `没有对照表就原样返回，不猜`() {
        assertEquals("4500包邮", QuoteRestorer(root).restore("ses_20261118_a1", "mt_0001", "4500包邮"))
    }

    @Test
    fun `干净的 View 原样返回、不写遮盖件`() {
        val material = store.stageText("ses_20261118_a1", "com.test", "4500包邮", "USER_PASTE")
        val view = textView(material.materialId, "4500包邮")

        val out = OutboundMasker(root, store).prepare(view, material)

        assertEquals(view, out)
        assertEquals(0, store.material(material.materialId)!!.masked)
    }

    @Test
    fun `L3 拦下有敏感串的 payload`() {
        val masker = OutboundMasker(root, store)
        val failure = runCatching { masker.assertClean("""{"text":"打 13812345678"}""") }
            .exceptionOrNull() as EngineFailure
        assertEquals(ErrorCode.MASK_INCOMPLETE, failure.code)
    }

    @Test
    fun `L3 放行干净 payload`() {
        OutboundMasker(root, store).assertClean("""{"text":"4500包邮的，七天可退"}""")
    }

    private fun textView(materialId: String, text: String) = ViewDoc(
        materialId = materialId,
        kind = Kind.TEXT,
        width = 0,
        height = 0,
        extractorVersion = ExtractorVersion.TEXT,
        pageKind = "CHAT",
        items = listOf(ViewItem(text = text, box = null, align = Align.LEFT, depth = 0, vid = "")),
    )
}