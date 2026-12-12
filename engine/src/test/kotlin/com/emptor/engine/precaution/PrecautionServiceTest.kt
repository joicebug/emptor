package com.emptor.engine.precaution

import com.emptor.engine.analyze.DirTextSource
import com.emptor.engine.analyze.FakeModelClient
import com.emptor.engine.analyze.Point
import com.emptor.engine.analyze.PointsDoc
import com.emptor.engine.analyze.PromptRepository
import com.emptor.engine.group.GroupRecord
import com.emptor.engine.store.EngineFailure
import com.emptor.engine.store.Material
import com.emptor.engine.view.Fixtures
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PrecautionServiceTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val prompts = PromptRepository(DirTextSource(File(Fixtures.repoRoot, "prompts")))
    private val session = "ses_20261213_a1"

    private fun material(id: String = "mt_0001", productKey: String? = "g_0001") = Material(
        materialId = id,
        sessionId = session,
        rawPath = "materials/$session/$id.png",
        sourceKind = "IMAGE",
        state = "PROMOTED",
        seq = 1,
        sha256 = "deadbeef",
        productKey = productKey,
    )

    private fun points(vararg ps: Point) = PointsDoc(
        materialId = "mt_0001",
        pageKind = "PRODUCT",
        points = ps.toList(),
        unreadable = emptyList(),
    )

    private fun service(
        respond: (String, String) -> String = { _, _ -> GOOD },
        materials: List<Material> = listOf(material()),
        pointsOf: (Material) -> PointsDoc? = { mt ->
            points(
                Point("WHAT", "VALUE", "FoYes 锌镁肌酸粉 180g", "FoYes 锌镁肌酸粉", null),
                Point("WHAT", "VALUE", "肌酸 180g", "肌酸 180g", null),
                Point("MONEY", "MISSING", null, null, null),
            ).takeIf { mt.materialId == "mt_0001" }
        },
    ) = PrecautionService(
        reportDir = tmp.root,
        client = FakeModelClient(respond),
        prompts = prompts,
        materialsOf = { materials },
        groupsOf = { listOf(GroupRecord("g_0001", "FoYes 肌酸", 0L)) },
        pointsOf = pointsOf,
    )

    @Test
    fun `模型给出三级结构时落盘成契约形态`() = runBlocking {
        val svc = service()
        val result = svc.generate(session)

        assertNotNull(result)
        val p = result!!
        assertEquals(3, p.dimensions.size)
        assertEquals(listOf("sd_0001", "sd_0002", "sd_0003"), p.dimensions.map { it.dimId })
        assertEquals(3, p.groups.single().checks.size)
        assertEquals("PRESENT", p.groups.single().checks.first().status)

        val file = File(tmp.root, "reports/precautions/$session.json")
        assertTrue("应当落盘", file.isFile)
        assertTrue(file.readText(Charsets.UTF_8).contains("sd_0001"))
        // 回读一遍，契约形态能还原成内存形态
        assertNotNull(svc.load(session))
    }

    @Test
    fun `少了一条 check 就整份退回`() {
        val missingOne = """
            {"dimensions":[
              {"name":"成分与含量","why":"看有效成分","source":{"kind":"COMMON"}},
              {"name":"保质期","why":"入口的东西看有效期","source":{"kind":"COMMON"}},
              {"name":"储存条件","why":"受潮会结块","source":{"kind":"COMMON"}}],
             "groups":[{"group_key":"g_0001","checks":[
              {"dim_name":"成分与含量","status":"PRESENT","material_id":"mt_0001","quote":"肌酸 180g","box":null},
              {"dim_name":"保质期","status":"ABSENT","issue":"没写"}]}]}
        """.trimIndent()
        val e = assertThrows(EngineFailure::class.java) {
            runBlocking { service(respond = { _, _ -> missingOne }).generate(session) }
        }
        assertTrue(e.message!!.contains("缺少"))
    }

    @Test
    fun `PRESENT 的 quote 落不回原文就退回`() {
        val fabricated = """
            {"dimensions":[
              {"name":"成分与含量","why":"看有效成分","source":{"kind":"COMMON"}},
              {"name":"保质期","why":"看有效期","source":{"kind":"COMMON"}},
              {"name":"储存条件","why":"受潮会结块","source":{"kind":"COMMON"}}],
             "groups":[{"group_key":"g_0001","checks":[
              {"dim_name":"成分与含量","status":"PRESENT","material_id":"mt_0001","quote":"官方宣称每份 5g","box":null},
              {"dim_name":"保质期","status":"ABSENT","issue":"没写"},
              {"dim_name":"储存条件","status":"ABSENT","issue":"没写"}]}]}
        """.trimIndent()
        val e = assertThrows(EngineFailure::class.java) {
            runBlocking { service(respond = { _, _ -> fabricated }).generate(session) }
        }
        assertTrue(e.message!!.contains("找不到"))
    }

    @Test
    fun `没有商品身份的组跳过，不猜`() = runBlocking {
        val svc = service(pointsOf = { null })
        assertNull("拿不到 WHAT 点就整份不生成", svc.generate(session))
        assertNull(svc.prepare(session))
    }

    private companion object {
        const val GOOD = """
        {"dimensions":[
          {"name":"成分与含量","why":"补剂先看有效成分有多少","ask":"每份含多少肌酸？","source":{"kind":"COMMON"}},
          {"name":"保质期","why":"入口的东西要看有效期","source":{"kind":"COMMON"}},
          {"name":"储存条件","why":"受潮会结块，影响溶解度","source":{"kind":"COMMON"}}],
         "groups":[{"group_key":"g_0001","checks":[
          {"dim_name":"成分与含量","status":"PRESENT","material_id":"mt_0001","quote":"肌酸 180g","box":null,"actual_value":"180g"},
          {"dim_name":"保质期","status":"ABSENT","issue":"材料没写保质期"},
          {"dim_name":"储存条件","status":"ABSENT","issue":"材料没写储存条件"}],
          "extra_checks":[]}]}
        """
    }
}

