package com.emptor.engine.analyze

import com.emptor.engine.store.MaterialStore
import com.emptor.engine.view.Fixtures
import com.emptor.engine.view.ViewBuilder
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * ③ 的整段：真实 MaterialStore + 真实 ViewBuilder（TEXT 路径）+ 假模型。
 * 验的是「一份材料能不能变成一份可回读的点文件」，模型好不好不归这里管。
 */
class AnalysisServiceTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var root: File
    private lateinit var store: MaterialStore
    private lateinit var service: AnalysisService

    @Before
    fun setUp() {
        root = tmp.newFolder("engine")
        store = MaterialStore(root)
        val prompts = PromptRepository(DirTextSource(File(Fixtures.repoRoot, "prompts")))
        val schemas = SchemaRepository(DirTextSource(File(Fixtures.repoRoot, "contracts/schemas")))
        val analyzer = Analyzer(FakeModelClient { view, _ -> respondTo(view) }, prompts, schemas)
        service = AnalysisService(root, ViewBuilder(root), analyzer)
    }

    @Test
    fun `TEXT 材料分析后点文件落在材料旁边`() {
        val material = store.stageText("ses_20261112_a1", "com.emptor.app", "运费到付，验货宝走平台", "USER_PASTE")

        val doc = runBlocking { service.analyze(material) }

        assertEquals(material.materialId, doc.materialId)
        assertEquals(1, doc.points.size)
        val expected = File(root, "materials/ses_20261112_a1/${material.materialId}.points.json")
        assertEquals(true, expected.isFile)

        val reloaded = service.loadPoints(material)
        assertNotNull(reloaded)
        assertEquals("运费到付", reloaded!!.points.single().valueRaw)
    }

    @Test
    fun `没分析过的材料回读是 null 而不是空文档`() {
        val material = store.stageText("ses_20261112_a1", "com.emptor.app", "还没分析", "USER_PASTE")

        assertNull(service.loadPoints(material))
    }

    /** 假模型：从 View 里取第一行字当 quote，material_id / page_kind 原样回填。 */
    private fun respondTo(viewJson: String): String {
        val view = org.json.JSONObject(viewJson)
        val firstText = view.getJSONArray("items").getJSONObject(0).getString("text")
        val pageKind = if (view.has("page_kind")) view.getString("page_kind") else "OTHER"
        val quote = firstText.split('，', '。').first()
        return """
            {"schema_version":"1.0","material_id":"${view.getString("material_id")}",
             "page_kind":"$pageKind",
             "points":[{"dim":"COND","state":"VALUE","value_raw":"$quote","quote":"$quote","box":null}],
             "unreadable":[]}
        """.trimIndent()
    }
}