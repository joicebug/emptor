package com.emptor.engine.precaution

import com.emptor.engine.analyze.FakeModelClient
import com.emptor.engine.analyze.PromptRepository
import com.emptor.engine.analyze.TextSource
import com.emptor.engine.api.Intent
import com.emptor.engine.api.Offer
import com.emptor.engine.group.GroupRecord
import com.emptor.engine.group.GroupStore
import com.emptor.engine.journey.JourneyStore
import com.emptor.engine.outbound.FetchedPage
import com.emptor.engine.outbound.PageFetcher
import com.emptor.engine.store.EngineFailure
import com.emptor.engine.store.ErrorCode
import com.emptor.engine.store.Material
import com.emptor.engine.store.MaterialStore
import com.emptor.engine.store.SOURCE_MANUAL
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** 提示层生成：两级结构、PRESENT 锚点复核、ABSENT 清锚点、SEARCHED 抓正文复核。 */
class PrecautionServiceTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val root: File get() = tmp.root
    private val prompts = PromptRepository(
        TextSource { name -> if (name == "insight.md") "CheckSupport.v0.6" else null },
    )

    private data class P(val dim: String, val value: String?, val quote: String)

    private fun prepare(sessionId: String = "s_test"): Triple<String, Material, Material> {
        val store = MaterialStore(root) { true }
        val m1 = store.stageText(sessionId, "com.test", "索尼 A7M3 机身 99新\n快门数大概 1.2 万", "USER_PASTE")
        val m2 = store.stageText(sessionId, "com.test", "个人闲置 无发票", "USER_PASTE")
        store.setProductGroups(
            sessionId,
            mapOf(m1.materialId to "g_0001", m2.materialId to "g_0001"),
            SOURCE_MANUAL,
        )
        GroupStore(root).save(
            sessionId,
            listOf(GroupRecord("g_0001", "索尼 A7M3", 1L, GroupRecord.SOURCE_MANUAL)),
        )
        writeView(sessionId, m1.materialId, listOf("索尼 A7M3 机身 99新", "快门数大概 1.2 万"))
        writeView(sessionId, m2.materialId, listOf("个人闲置 无发票"))
        writePoints(m1, listOf(P("WHAT", "1.2 万", "快门数大概 1.2 万")))
        writePoints(m2, emptyList())
        return Triple(sessionId, m1, m2)
    }

    private fun service(
        client: FakeModelClient,
        fetcher: PageFetcher? = null,
        banned: List<String> = emptyList(),
    ): PrecautionService = PrecautionService(
        rootDir = root,
        client = client,
        prompts = prompts,
        materials = MaterialStore(root) { true },
        groups = GroupStore(root),
        fetcher = fetcher,
        banned = banned,
    )

    @Test
    fun `生成两级结构：会话维度发号、PRESENT 回填锚点与 box、ABSENT 清锚点`() = runBlocking {
        val (sessionId, m1, m2) = prepare()
        val client = FakeModelClient { _, _ -> modelJson("g_0001", m1.materialId, m2.materialId) }

        val p = service(client).generate(sessionId)!!

        assertEquals(listOf("sd_0001", "sd_0002", "sd_0003"), p.sessionDimensions.map { it.dimId })
        assertEquals("快门数", p.sessionDimensions.first().name)
        val g = p.groups.single()
        assertEquals("g_0001", g.groupKey)
        assertEquals("索尼 A7M3 机身", g.product.title)
        assertEquals(3, g.checks.size)

        val shutter = g.checks.first { it.dimId == "sd_0001" }
        assertEquals("PRESENT", shutter.status)
        assertEquals(m1.materialId, shutter.materialId)
        assertEquals("快门数大概 1.2 万", shutter.quote)
        assertEquals("1.2 万", shutter.actualValue)
        assertEquals(listOf(0.0, 0.0, 100.0, 10.0), shutter.box)

        val quality = g.checks.first { it.dimId == "sd_0002" }
        assertEquals("ABSENT", quality.status)
        assertNull(quality.materialId)
        assertNull(quality.quote)
        assertNull(quality.box)

        val video = g.checks.first { it.dimId == "sd_0003" }
        assertEquals("ABSENT", video.status)
        assertEquals("UNKNOWN", video.requirement?.verdict)

        val extra = g.extraChecks.single()
        assertEquals("发票与保修", extra.name)
        assertEquals("PRESENT", extra.status)
        assertEquals(m2.materialId, extra.materialId)

        // 落盘 + 读回
        assertTrue(File(root, "reports/precautions/$sessionId.json").isFile)
        val loaded = service(client).load(sessionId)!!
        assertEquals(p.sessionDimensions.map { it.dimId }, loaded.sessionDimensions.map { it.dimId })
        assertEquals(p.groups.single().checks.map { it.status }, loaded.groups.single().checks.map { it.status })
    }

    @Test
    fun `PRESENT 引文在组内任何一份材料都核不上时降 UNVERIFIABLE`() = runBlocking {
        val (sessionId, m1, m2) = prepare()
        val json = modelJson("g_0001", m1.materialId, m2.materialId)
            .replace("快门数大概 1.2 万\"", "快门数不到 5 千\"")
        val p = service(FakeModelClient { _, _ -> json }).generate(sessionId)!!
        val shutter = p.groups.single().checks.first { it.dimId == "sd_0001" }
        assertEquals("UNVERIFIABLE", shutter.status)
        assertNull(shutter.materialId)
        assertNull(shutter.quote)
    }

    @Test
    fun `SEARCHED 出处抓正文复核：引文在正文里才算，否则降 UNVERIFIED`() = runBlocking {
        val (sessionId, m1, m2) = prepare()
        val json = """
            {
              "dimensions": [
                {"name":"快门数","why":"影响寿命","source":{"kind":"SEARCHED","tier":"OFFICIAL","url":"https://example.com/a","quote":"官方标称 20 万次"}},
                {"name":"成色与外观","why":"影响价格","source":{"kind":"SEARCHED","tier":"THIRD_PARTY","url":"https://example.com/b","quote":"这句话不在正文里"}}
              ],
              "groups":[{"group_key":"g_0001","product":{"title":"索尼 A7M3 机身"},"checks":[
                {"dim_name":"快门数","status":"PRESENT","material_id":"${m1.materialId}","quote":"快门数大概 1.2 万"},
                {"dim_name":"成色与外观","status":"UNVERIFIABLE"}
              ],"extra_checks":[]}]
            }
        """.trimIndent()
        val fetcher = PageFetcher { url ->
            FetchedPage(url, url, 200, "规格页。官方标称 20 万次。", "sha", 0, 1L, null)
        }
        val p = service(FakeModelClient { _, _ -> json }, fetcher = fetcher).generate(sessionId)!!
        val dims = p.sessionDimensions.associateBy { it.name }
        assertEquals("SEARCHED", dims.getValue("快门数").source.kind)
        assertEquals("OFFICIAL", dims.getValue("快门数").source.tier)
        assertEquals("https://example.com/a", dims.getValue("快门数").source.url)
        assertEquals("UNVERIFIED", dims.getValue("成色与外观").source.kind)
        assertEquals("https://example.com/b", dims.getValue("成色与外观").source.url)
        assertNull(dims.getValue("成色与外观").source.quote)
    }

    @Test
    fun `违禁词维度被丢弃，没有实际值的门槛降 UNKNOWN`() = runBlocking {
        val (sessionId, m1, m2) = prepare()
        val json = """
            {
              "dimensions": [
                {"name":"快门数","why":"影响寿命","source":{"kind":"COMMON"}},
                {"name":"假货问题","why":"别被骗","source":{"kind":"COMMON"}}
              ],
              "groups":[{"group_key":"g_0001","product":{"title":"索尼 A7M3 机身"},"checks":[
                {"dim_name":"快门数","status":"ABSENT","requirement":{"metric":"快门数","required_value":"10 万次以内","required_num":100000,"verdict":"BELOW"}}
              ],"extra_checks":[]}]
            }
        """.trimIndent()
        val p = service(FakeModelClient { _, _ -> json }, banned = listOf("假货")).generate(sessionId)!!
        assertEquals(listOf("快门数"), p.sessionDimensions.map { it.name })
        val requirement = p.groups.single().checks.single().requirement!!
        assertEquals("UNKNOWN", requirement.verdict)
    }

    @Test
    fun `用途写入后进 payload，空用途报 INVALID_ACTION`() = runBlocking {
        val (sessionId, m1, m2) = prepare()
        var lastInput = ""
        val client = FakeModelClient { input, _ ->
            if (!input.contains("\"external_params\"")) lastInput = input
            modelJson("g_0001", m1.materialId, m2.materialId)
        }
        val svc = service(client)
        svc.setUseCase(sessionId, "  旅行拍视频  ", listOf("旅行", "视频", "旅行"))
        val useCase = svc.useCase(sessionId)!!
        assertEquals("旅行拍视频", useCase.raw)
        assertEquals(listOf("旅行", "视频"), useCase.tags)

        svc.generate(sessionId)
        assertTrue(lastInput.contains("\"use_case\""))
        assertTrue(lastInput.contains("旅行拍视频"))

        val err = runCatching { svc.setUseCase(sessionId, "   ", emptyList()) }.exceptionOrNull()
        assertTrue(err is EngineFailure)
        assertEquals(ErrorCode.INVALID_ACTION, (err as EngineFailure).code)
    }

    @Test
    fun `省赛输入带 covered state、required_conditions 与组级 delivery_kind`() = runBlocking {
        val (sessionId, m1, m2) = prepare()
        val journey = JourneyStore(root)
        journey.save(
            journey.load().copy(
                intents = listOf(Intent(sessionId = sessionId, requiredConditions = listOf("回放期限"))),
                offers = listOf(Offer(
                    offerId = "of_0001", sessionId = sessionId, groupKey = "g_0001",
                    version = 1, selectedSpec = "基础班", deliveryKind = "COURSE",
                    createdAt = 1L, updatedAt = 1L, current = true,
                )),
            ),
        )
        var lastInput = ""
        service(
            FakeModelClient { input, _ ->
                if (!input.contains("\"external_params\"")) lastInput = input
                modelJson("g_0001", m1.materialId, m2.materialId)
            },
        ).generate(sessionId)

        val payload = JSONObject(lastInput)
        val required = payload.getJSONArray("required_conditions")
        assertEquals(listOf("回放期限"), (0 until required.length()).map { required.getString(it) })
        val group = payload.getJSONArray("groups").getJSONObject(0)
        assertEquals("COURSE", group.getString("delivery_kind"))
        val covered = group.getJSONArray("covered")
        assertTrue(covered.length() > 0)
        val first = covered.getJSONObject(0)
        assertEquals("VALUE", first.getString("state"))
        assertTrue(first.has("value_raw"))
    }

    @Test
    fun `模型输出两次都解析不了时报 SCHEMA_INVALID`() = runBlocking {
        val (sessionId) = prepare()
        val err = runCatching {
            service(FakeModelClient { _, _ -> "这不是 JSON" }).generate(sessionId)
        }.exceptionOrNull()
        assertTrue(err is EngineFailure)
        assertEquals(ErrorCode.SCHEMA_INVALID, (err as EngineFailure).code)
    }

    @Test
    fun `模型漏掉的组按全 UNVERIFIABLE 补齐`() = runBlocking {
        val (sessionId, m1, m2) = prepare()
        val store = MaterialStore(root) { true }
        val m3 = store.stageText(sessionId, "com.test", "备用机 8 成新", "USER_PASTE")
        store.setProductGroups(
            sessionId,
            mapOf(m1.materialId to "g_0001", m2.materialId to "g_0001", m3.materialId to "g_0002"),
            SOURCE_MANUAL,
        )
        GroupStore(root).save(
            sessionId,
            listOf(
                GroupRecord("g_0001", "索尼 A7M3", 1L, GroupRecord.SOURCE_MANUAL),
                GroupRecord("g_0002", "备用机", 2L, GroupRecord.SOURCE_MANUAL),
            ),
        )
        writeView(sessionId, m3.materialId, listOf("备用机 8 成新"))

        val p = service(
            FakeModelClient { _, _ -> modelJson("g_0001", m1.materialId, m2.materialId) },
        ).generate(sessionId)!!

        val second = p.groups.first { it.groupKey == "g_0002" }
        assertEquals(p.sessionDimensions.size, second.checks.size)
        assertTrue(second.checks.all { it.status == "UNVERIFIABLE" })
    }

    @Test
    fun `materials 摘要只送 kind page_kind provenance，不送原文与标题`() = runBlocking {
        val (sessionId, m1, m2) = prepare()
        var lastInput = ""
        service(
            FakeModelClient { input, _ ->
                if (!input.contains("\"external_params\"")) lastInput = input
                modelJson("g_0001", m1.materialId, m2.materialId)
            },
        ).generate(sessionId)

        val materials = JSONObject(lastInput).getJSONArray("materials")
        assertTrue(materials.length() > 0)
        val first = materials.getJSONObject(0)
        assertEquals(setOf("kind", "page_kind", "provenance"), first.keys().asSequence().toSet())
        assertTrue(first.getString("provenance").isNotBlank())
        assertTrue(!lastInput.contains("\"lines\""))
    }

    @Test
    fun `模型给的未知组被丢弃，超长维度名截断后仍能映射 check`() = runBlocking {
        val (sessionId, m1, _) = prepare()
        val longName = "气压杆等级与安全认证情况"
        val longAsk = "问卖家气压杆的等级和认证，以及承重测试情况，最好能提供检测报告编号"
        val json = """
            {
              "dimensions": [
                {"name":"$longName","why":"等级越高承重与安全性越好","ask":"$longAsk","source":{"kind":"COMMON"}},
                {"name":"价格区间","why":"价格偏离市场太多要警惕","source":{"kind":"COMMON"}},
                {"name":"发票与保修","why":"保修凭证影响后续维修","source":{"kind":"COMMON"}}
              ],
              "groups": [
                {"group_key":"g_0001","product":{"title":"索尼 A7M3 机身"},"checks":[
                  {"dim_name":"$longName","status":"PRESENT","material_id":"${m1.materialId}","quote":"快门数大概 1.2 万","actual_value":"1.2 万"},
                  {"dim_name":"价格区间","status":"ABSENT","issue":"材料没写价格"},
                  {"dim_name":"发票与保修","status":"ABSENT","issue":"材料没写保修"}
                ]},
                {"group_key":"g_9999","product":{"title":"幽灵商品"},"checks":[
                  {"dim_name":"$longName","status":"ABSENT"},
                  {"dim_name":"价格区间","status":"ABSENT"},
                  {"dim_name":"发票与保修","status":"ABSENT"}
                ]}
              ]
            }
        """.trimIndent()

        val p = service(FakeModelClient { _, _ -> json }).generate(sessionId)!!

        assertEquals(listOf("sd_0001", "sd_0002", "sd_0003"), p.sessionDimensions.map { it.dimId })
        assertEquals(longName.take(10), p.sessionDimensions[0].name)
        assertTrue(p.sessionDimensions[0].ask!!.length <= 40)
        assertEquals(1, p.groups.size)
        assertTrue(p.groups.none { it.groupKey == "g_9999" })
        assertEquals("PRESENT", p.groups[0].checks[0].status)
        assertEquals("快门数大概 1.2 万", p.groups[0].checks[0].quote)
    }

    @Test
    fun `商品级外部标称：按商品名搜到的值填进对应 check，COMMON 来源丢弃`() = runBlocking {
        val (sessionId, m1, m2) = prepare()
        val external = """
            {"items":[
              {"dim_name":"快门数","value":"官方标称寿命 50 万次","match":"EXACT","matched_title":"索尼 A7M3 规格页","source":{"kind":"SEARCHED","tier":"OFFICIAL","url":"https://example.com/spec","title":"规格页","quote":"快门寿命 50 万次"}},
              {"dim_name":"成色与外观","value":"99 新","match":"SERIES","matched_title":"索尼 A7M3 系列","source":{"kind":"SEARCHED","tier":"THIRD_PARTY","url":"https://example.com/b","quote":"正文里没有这句"}},
              {"dim_name":"视频规格","value":"4K 30p","match":"EXACT","matched_title":"索尼 A7M3","source":{"kind":"COMMON"}},
              {"dim_name":"不存在的维度","value":"x","match":"EXACT","matched_title":"x","source":{"kind":"SEARCHED","tier":"OFFICIAL","url":"https://example.com/x","quote":"x"}}
            ]}
        """.trimIndent()
        val client = FakeModelClient { input, _ ->
            if (input.contains("\"external_params\"")) external
            else modelJson("g_0001", m1.materialId, m2.materialId)
        }
        val fetcher = PageFetcher { url ->
            FetchedPage(url, url, 200, "规格页。快门寿命 50 万次。", "sha", 0, 1L, null)
        }

        val p = service(client, fetcher = fetcher).generate(sessionId)!!

        val checks = p.groups.single().checks.associateBy { it.dimId }
        assertEquals("官方标称寿命 50 万次", checks.getValue("sd_0001").external!!.value)
        assertEquals("EXACT", checks.getValue("sd_0001").external!!.match)
        assertEquals("索尼 A7M3 规格页", checks.getValue("sd_0001").external!!.matchedTitle)
        assertEquals("SEARCHED", checks.getValue("sd_0001").external!!.source.kind)
        assertEquals("https://example.com/spec", checks.getValue("sd_0001").external!!.source.url)
        // 抓正文核不上 → UNVERIFIED，保留 URL
        assertEquals("SERIES", checks.getValue("sd_0002").external!!.match)
        assertEquals("UNVERIFIED", checks.getValue("sd_0002").external!!.source.kind)
        assertEquals("https://example.com/b", checks.getValue("sd_0002").external!!.source.url)
        // 外部标称不允许 COMMON
        assertNull(checks.getValue("sd_0003").external)

        // 落盘读回保持 match / matched_title
        val loaded = service(client, fetcher = fetcher).load(sessionId)!!
        val loadedExternal = loaded.groups.single().checks.first { it.dimId == "sd_0001" }.external!!
        assertEquals("官方标称寿命 50 万次", loadedExternal.value)
        assertEquals("EXACT", loadedExternal.match)
        assertEquals("索尼 A7M3 规格页", loadedExternal.matchedTitle)
    }

    @Test
    fun `商品级外部标称：对不上具体型号或系列的条目直接丢弃`() = runBlocking {
        val (sessionId, m1, m2) = prepare()
        val external = """
            {"items":[
              {"dim_name":"快门数","value":"30 万次","source":{"kind":"SEARCHED","tier":"THIRD_PARTY","url":"https://example.com/c","quote":"30 万次"}},
              {"dim_name":"成色与外观","value":"95 新","match":"SERIES","source":{"kind":"SEARCHED","tier":"THIRD_PARTY","url":"https://example.com/d","quote":"95 新"}}
            ]}
        """.trimIndent()
        val client = FakeModelClient { input, _ ->
            if (input.contains("\"external_params\"")) external
            else modelJson("g_0001", m1.materialId, m2.materialId)
        }
        val p = service(client).generate(sessionId)!!
        assertTrue(p.groups.single().checks.all { it.external == null })
    }

    @Test
    fun `商品级外部搜索失败不影响会话级与材料覆盖`() = runBlocking {
        val (sessionId, m1, m2) = prepare()
        val client = FakeModelClient { input, _ ->
            if (input.contains("\"external_params\"")) throw IllegalStateException("搜索超时")
            else modelJson("g_0001", m1.materialId, m2.materialId)
        }
        val p = service(client).generate(sessionId)!!
        assertEquals(3, p.sessionDimensions.size)
        assertTrue(p.groups.single().checks.all { it.external == null })
        assertEquals("PRESENT", p.groups.single().checks.first { it.dimId == "sd_0001" }.status)
    }

    private fun writeView(sessionId: String, materialId: String, lines: List<String>) {
        val dir = File(root, "views/$sessionId")
        dir.mkdirs()
        val items = JSONArray()
        lines.forEach { items.put(JSONObject().put("text", it).put("box", JSONArray(listOf(0, 0, 100, 10)))) }
        File(dir, "$materialId.view.json").writeText(
            JSONObject()
                .put("schema_version", "1.0")
                .put("material_id", materialId)
                .put("session_id", sessionId)
                .put("items", items)
                .toString(),
        )
    }

    private fun writePoints(material: Material, points: List<P>) {
        val parent = File(root, material.rawPath).parentFile ?: return
        val arr = JSONArray()
        points.forEach {
            arr.put(
                JSONObject()
                    .put("dim", it.dim)
                    .put("state", "VALUE")
                    .put("value_raw", it.value)
                    .put("quote", it.quote)
                    .put("box", JSONArray(listOf(0, 0, 100, 10))),
            )
        }
        File(parent, "${material.materialId}.points.json").writeText(
            JSONObject().put("schema_version", "1.0").put("points", arr).toString(),
        )
    }

    private fun modelJson(groupKey: String, m1: String, m2: String): String = """
        {
          "dimensions": [
            {"name":"快门数","why":"快门数影响机身寿命","ask":"快门数多少？","source":{"kind":"COMMON"}},
            {"name":"成色与外观","why":"成色决定值不值得这个价","source":{"kind":"COMMON"}},
            {"name":"视频规格","why":"拍视频时规格是硬门槛","source":{"kind":"COMMON"}}
          ],
          "groups": [{
            "group_key":"$groupKey",
            "product":{"title":"索尼 A7M3 机身"},
            "checks":[
              {"dim_name":"快门数","status":"PRESENT","material_id":"$m1","quote":"快门数大概 1.2 万","actual_value":"1.2 万"},
              {"dim_name":"成色与外观","status":"ABSENT","issue":"材料只写了 99新，没写磕碰与进灰"},
              {"dim_name":"视频规格","status":"ABSENT","requirement":{"metric":"视频规格","required_value":"4K 30p 以上","required_num":30,"unit":"fps","verdict":"UNKNOWN"}}
            ],
            "extra_checks":[{"name":"发票与保修","status":"PRESENT","material_id":"$m2","quote":"个人闲置 无发票","issue":"无发票，保修凭证可能不完整"}]
          }]
        }
    """.trimIndent()
}
