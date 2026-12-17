package com.emptor.engine.group

import com.emptor.engine.analyze.ModelClient
import com.emptor.engine.analyze.PromptRepository
import com.emptor.engine.analyze.TextSource
import com.emptor.engine.store.EngineFailure
import com.emptor.engine.store.Material
import com.emptor.engine.store.MaterialStore
import com.emptor.engine.store.SOURCE_AUTO
import com.emptor.engine.store.SOURCE_MANUAL
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * AI 归组的验收：模型只给「组名 + 材料号」，代码负责把不合法的丢掉、把用户手改的保住、
 * 把空组名用材料标题补上，模型吐坏的整条退回（抛错，由 Pipeline 记 failure 并退回规则分组）。
 */
class AiGrouperTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val session = "ses_20261203_ai"

    private lateinit var dir: File
    private lateinit var store: MaterialStore
    private var grouper: AiGrouper? = null
    private var client: FakeClient? = null

    private class FakeClient(var reply: String) : ModelClient {
        var seenPayload: String? = null
        var seenPrompt: String? = null

        override suspend fun extractPoints(viewJson: String, prompt: String): String {
            seenPayload = viewJson
            seenPrompt = prompt
            return reply
        }

        override suspend fun verify(pointsJson: String, sourcesJson: String, prompt: String): String =
            error("归组不该走 verify")
    }

    private class NoPrompt : TextSource {
        override fun read(name: String): String? = null
    }

    /** 先建库、攒材料（材料号要写进模型的回复里），再装配分组器。 */
    private fun setUpStore() {
        dir = tmp.newFolder("materials")
        store = MaterialStore(dir) { true }
    }

    private fun setUpGrouper(reply: String, lines: suspend (Material) -> List<String>? = { null }) {
        val fake = FakeClient(reply)
        client = fake
        grouper = AiGrouper(
            materials = store,
            groups = GroupStore(dir),
            client = fake,
            prompts = PromptRepository(NoPrompt()),
            linesOf = { material -> lines(material) ?: listOfNotNull(store.titleOf(material)) },
        )
    }

    private fun group(): AiGrouper = requireNotNull(grouper) { "先调用 setUpGrouper" }

    /** 2026-12-06：带「已有分组 / 会话名 / points」上下文的装配。 */
    private fun setUpGrouperWithContext(
        reply: String,
        pointsDoc: com.emptor.engine.analyze.PointsDoc?,
        title: String?,
    ) {
        val fake = FakeClient(reply)
        client = fake
        grouper = AiGrouper(
            materials = store,
            groups = GroupStore(dir),
            client = fake,
            prompts = PromptRepository(NoPrompt()),
            linesOf = { material -> listOfNotNull(store.titleOf(material)) },
            loadPoints = { material -> pointsDoc?.takeIf { it.materialId == material.materialId } },
            sessionTitle = { title },
        )
    }

    @Test
    fun payloadCarriesExistingGroupsTableAndPointsWhenTableHasValue() = runBlocking {
        setUpStore()
        val a1 = stage("iPhone 17 256GB")
        store.setProductGroups(session, mapOf(a1 to "g_0001"), SOURCE_AUTO)
        GroupStore(dir).save(session, listOf(GroupRecord("g_0001", "iPhone 17 256GB")))
        val doc = com.emptor.engine.analyze.PointsDoc(
            materialId = a1,
            pageKind = "PRODUCT",
            points = listOf(com.emptor.engine.analyze.Point("MONEY", "VALUE", "5771", "5771", null)),
            unreadable = emptyList(),
        )
        setUpGrouperWithContext(
            reply = """{"groups":[{"title":"iPhone 17 256GB","material_ids":["$a1"]}],"ungrouped":[]}""",
            pointsDoc = doc,
            title = "手机",
        )

        runCatching { group().reassign(session) }

        val payload = requireNotNull(client).seenPayload.orEmpty()
        // 会话名、已有组、组内页、六维值、抽到的点，五样都要送到模型面前
        assertTrue(payload.contains("session_title"))
        assertTrue(payload.contains("手机"))
        assertTrue(payload.contains("existing_groups"))
        assertTrue(payload.contains("g_0001"))
        assertTrue(payload.contains("5771"))
        assertTrue(payload.contains("\"points\""))
    }

    @Test
    fun allEmptyTableIsNotSent() = runBlocking {
        setUpStore()
        val a1 = stage("iPhone 17 256GB")
        store.setProductGroups(session, mapOf(a1 to "g_0001"), SOURCE_AUTO)
        GroupStore(dir).save(session, listOf(GroupRecord("g_0001", "iPhone 17 256GB")))
        // 没有任何 points：六维表全 UNANALYZED，发过去只是噪声
        setUpGrouperWithContext(
            reply = """{"groups":[{"title":"iPhone 17 256GB","material_ids":["$a1"]}],"ungrouped":[]}""",
            pointsDoc = null,
            title = null,
        )

        runCatching { group().reassign(session) }

        val payload = requireNotNull(client).seenPayload.orEmpty()
        assertFalse(payload.contains("existing_groups"))
        assertFalse(payload.contains("session_title"))
    }

    private fun stage(title: String, page: Int = 1): String =
        store.stageText(session, "com.taobao.taobao", "$title\n第 $page 页参数", "USER_CAPTURE").materialId

    @Test
    fun modelGroupsTwoProductsAndKeysAreWrittenBack() = runBlocking {
        setUpStore()
        val a1 = stage("iPhone 17 256GB")
        val a2 = stage("iPhone 17 256GB 参数")
        val b1 = stage("vivo x300系列")
        setUpGrouper(
            """
            {"groups":[
              {"title":"iPhone 17 256GB","material_ids":["$a1","$a2"]},
              {"title":"vivo x300","material_ids":["$b1"]}
            ],"ungrouped":[]}
            """.trimIndent(),
        )

        val result = group().reassign(session)

        assertEquals(2, result.groups.size)
        assertEquals(setOf("iPhone 17 256GB", "vivo x300"), result.groups.map { it.title }.toSet())
        assertEquals(3, result.materialGroups.size)
        assertEquals(0, result.ungrouped)
        // 组名回写进了 groups.json，不是只存在内存里
        assertEquals(2, GroupStore(dir).load(session).size)
    }

    @Test
    fun inventedMaterialIdIsDroppedAndLegalOnesSurvive() = runBlocking {
        setUpStore()
        val a1 = stage("iPhone 17 256GB")
        setUpGrouper(
            """{"groups":[{"title":"iPhone 17","material_ids":["$a1","mt_9999"]}],"ungrouped":[]}""",
        )

        val result = group().reassign(session)

        assertEquals(1, result.groups.size)
        assertEquals(setOf(a1), result.materialGroups.keys)
    }

    @Test
    fun allGroupsDroppedMeansEmptyPlanAndThrows() = runBlocking {
        setUpStore()
        stage("iPhone 17 256GB")
        setUpGrouper("""{"groups":[{"title":"iPhone 17","material_ids":["mt_9999"]}],"ungrouped":[]}""")

        try {
            group().reassign(session)
            fail("模型只引用了不存在的材料号，应该抛 EngineFailure")
        } catch (e: EngineFailure) {
            assertTrue(e.message.orEmpty().contains("分组结果为空"))
        }
    }

    @Test
    fun garbageReplyThrowsInsteadOfSilentlyUngrouping() = runBlocking {
        setUpStore()
        stage("iPhone 17 256GB")
        setUpGrouper("抱歉，我无法完成这个任务。")

        try {
            group().reassign(session)
            fail("没有 JSON 应该抛 EngineFailure")
        } catch (e: EngineFailure) {
            assertNotNull(e.message)
        }
    }

    @Test
    fun manualAssignmentIsNotOverridden() = runBlocking {
        setUpStore()
        val a1 = stage("iPhone 17 256GB")
        val b1 = stage("vivo x300系列")
        store.setProductGroups(session, mapOf(a1 to "g_manual"), SOURCE_MANUAL)
        setUpGrouper(
            """{"groups":[{"title":"一个商品","material_ids":["$a1","$b1"]}],"ungrouped":[]}""",
        )

        group().reassign(session)

        val after = store.bySession(session).associateBy { it.materialId }
        assertEquals("g_manual", after.getValue(a1).productKey)
        assertTrue(after.getValue(b1).productKey != "g_manual")
    }

    @Test
    fun blankTitleFallsBackToMaterialTitle() = runBlocking {
        setUpStore()
        val a1 = stage("iPhone 17 256GB")
        setUpGrouper("""{"groups":[{"title":"","material_ids":["$a1"]}],"ungrouped":[]}""")

        val result = group().reassign(session)

        assertEquals("iPhone 17 256GB", result.groups.single().title)
    }

    @Test
    fun ungroupedIdsLoseTheirProductKey() = runBlocking {
        setUpStore()
        val a1 = stage("iPhone 17 256GB")
        store.setProductGroups(session, mapOf(a1 to "g_old"), SOURCE_AUTO)
        setUpGrouper("""{"groups":[],"ungrouped":["$a1"]}""")

        val result = group().reassign(session)

        assertNull(store.bySession(session).single().productKey)
        assertEquals(1, result.ungrouped)
    }

    @Test
    fun payloadCarriesTitleAndPageLines() = runBlocking {
        setUpStore()
        stage("iPhone 17 256GB")
        setUpGrouper("""{"groups":[],"ungrouped":[]}""") { listOf("第一行", "第二行") }

        runCatching { group().reassign(session) }

        val payload = requireNotNull(client).seenPayload.orEmpty()
        assertTrue(payload.contains("iPhone 17 256GB"))
        assertTrue(payload.contains("第一行"))
        // 提示词兜底一定要送到模型，不能让 B 没交 grouping.md 时发送空提示词
        assertEquals(GroupingPrompt.DEFAULT, requireNotNull(client).seenPrompt)
    }

    /**
     * 2026-12-17：详情页被截成半屏（正文只剩推荐轮播）时，代码要把「本页节点几乎全在那一页里」
     * 这条旁证送给模型——缺了它，模型只能看见一堆牙膏、电竞椅的名字，把这页判成推荐位。
     */
    @Test
    fun truncatedPageCarriesLayoutContainer() = runBlocking {
        setUpStore()
        val full = stageTree("f", 40)
        val fragment = stageTree("f", 25) // 同一批 vid 的前 25 个：是 full 的真子集
        setUpGrouper("""{"groups":[],"ungrouped":[]}""")

        runCatching { group().reassign(session) }

        val page = pageOfPayload(fragment)
        val container = page.getJSONObject("layout_container")
        assertEquals(full, container.getString("material_id"))
        assertEquals(1.0, container.getDouble("coverage"), 0.0)
        // 有正文的那一页自己不需要旁证
        assertFalse(pageOfPayload(full).has("layout_container"))
    }

    @Test
    fun unrelatedSkeletonDoesNotClaimAContainer() = runBlocking {
        setUpStore()
        stageTree("f", 40)
        // 25 个完全不同的 vid：重合度 0，不该硬指一个「同模板」的页
        val stranger = stageTree("s", 25)
        setUpGrouper("""{"groups":[],"ungrouped":[]}""")

        runCatching { group().reassign(session) }

        assertFalse(pageOfPayload(stranger).has("layout_container"))
    }

    /** 只有两三个节点的页（弹窗、图片）不该报旁证：skeleton 太短，包含关系没有信息量。 */
    @Test
    fun tinyPageDoesNotGetAContainer() = runBlocking {
        setUpStore()
        stageTree("f", 40)
        val popup = stageTree("p", 3)
        setUpGrouper("""{"groups":[],"ungrouped":[]}""")

        runCatching { group().reassign(session) }

        assertFalse(pageOfPayload(popup).has("layout_container"))
    }

    /** 读屏树材料的 vid 前缀 + 数量 → 材料号；anchorsOf 只认 `"vid":"…"` 这些节点 id。 */
    private fun stageTree(prefix: String, count: Int): String {
        val nodes = (1..count).joinToString(",", "{\"nodes\":[", "]}") { "{\"vid\":\"$prefix$it\"}" }
        return store.stageBytes(
            session, "com.emptor.app", MaterialStore.KIND_A11Y_TREE, "json",
            nodes.toByteArray(Charsets.UTF_8), "AUTO_CAPTURE",
        ).materialId
    }

    private fun pageOfPayload(materialId: String): org.json.JSONObject {
        val pages = org.json.JSONObject(requireNotNull(client).seenPayload.orEmpty()).getJSONArray("pages")
        return (0 until pages.length())
            .map { pages.getJSONObject(it) }
            .first { it.getString("material_id") == materialId }
    }
}

/** 纯解析层的边界：编造 id、重复 id、空组、组名清洗与截断。 */
class GroupingOutputTest {

    private val valid = setOf("mt_a", "mt_b", "mt_c")

    @Test
    fun repeatedMaterialOnlyCountsOnce() {
        val plan = GroupingOutput.parseJson(
            """{"groups":[{"title":"A","material_ids":["mt_a","mt_a"]},{"title":"B","material_ids":["mt_a"]}]}""",
            valid,
        )
        assertEquals(1, plan.groups.size)
        assertEquals(listOf("mt_a"), plan.groups.single().materialIds)
        // 第一组里 mt_a 重复一次、第二组里又出现一次，再加上第二组因此变成空组：三条都计数
        assertEquals(3, plan.dropped)
    }

    @Test
    fun emptyGroupIsDropped() {
        val plan = GroupingOutput.parseJson(
            """{"groups":[{"title":"空","material_ids":[]}],"ungrouped":["mt_b"]}""",
            valid,
        )
        assertTrue(plan.groups.isEmpty())
        assertEquals(setOf("mt_b"), plan.ungrouped)
        assertEquals(1, plan.dropped)
    }

    @Test
    fun titleIsTrimmedAndCapped() {
        val long = "苹果 iPhone 17 Pro Max 256GB 深空黑 国行 全新未拆封"
        val plan = GroupingOutput.parseJson(
            """{"groups":[{"title":"  $long  ","material_ids":["mt_a"]}]}""",
            valid,
        )
        assertEquals(GroupingOutput.MAX_TITLE, plan.groups.single().title.length)
    }

    @Test
    fun ungroupedSkipsUnknownAndAlreadyClaimed() {
        val plan = GroupingOutput.parseJson(
            """{"groups":[{"title":"A","material_ids":["mt_a"]}],"ungrouped":["mt_a","mt_zzz","mt_b"]}""",
            valid,
        )
        assertEquals(setOf("mt_b"), plan.ungrouped)
        assertEquals(1, plan.dropped)
    }

    @Test
    fun markdownFenceIsTolerated() {
        val plan = GroupingOutput.parse(
            "```json\n{\"groups\":[{\"title\":\"A\",\"material_ids\":[\"mt_a\"]}]}\n```",
            valid,
        )
        assertEquals(1, plan.groups.size)
    }
}