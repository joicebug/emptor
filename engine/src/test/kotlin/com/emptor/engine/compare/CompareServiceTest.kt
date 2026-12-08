package com.emptor.engine.compare

import com.emptor.engine.analyze.DirTextSource
import com.emptor.engine.api.CellStatus
import com.emptor.engine.api.GroupTable
import com.emptor.engine.api.GroupTableCell
import com.emptor.engine.api.GroupTableRow
import com.emptor.engine.analyze.FakeModelClient
import com.emptor.engine.analyze.PromptRepository
import com.emptor.engine.store.EngineFailure
import com.emptor.engine.store.ErrorCode
import com.emptor.engine.view.Fixtures
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CompareServiceTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val prompts = PromptRepository(DirTextSource(File(Fixtures.repoRoot, "prompts")))

    private val session = "ses_20261111_a1"

    private fun service(
        respond: (String, String) -> String = { _, _ -> TWO_POINTS },
        groupOf: (String) -> String? = { null },
        tableOf: (String) -> GroupTable? = { null },
    ): CompareService =
        CompareService(
            materialsDir = tmp.root,
            client = FakeModelClient(respond),
            prompts = prompts,
            rules = ConfirmRules(bannedWords = listOf("卖假货", "诈骗")),
            groupOf = groupOf,
            tableOf = tableOf,
        )

    private fun seedFindings(active: Boolean = true) {
        val dir = File(tmp.root, "materials/$session").apply { mkdirs() }
        File(dir, "findings.json").writeText(
            """
            {
              "session_id": "$session",
              "version": 1,
              "findings": [
                {"finding_id": "fd_0001", "session_id": "$session", "version": 1,
                 "type": "CONTRADICTION", "statement": "聊天说 4500 包邮，另一份材料说运费到付",
                 "impact": "MONEY", "state": "${if (active) "ACTIVE" else "SUPERSEDED"}",
                 "refs": [
                   {"kind": "material", "material_id": "mt_0001", "quote": "4500包邮的", "box": [50.0, 63.5, 70.0, 67.2]},
                   {"kind": "material", "material_id": "mt_0003", "quote": "运费到付", "box": null}
                 ]},
                {"finding_id": "fd_0002", "session_id": "$session", "version": 1,
                 "type": "ABSENCE", "statement": "发货时间没有约定",
                 "impact": "USAGE", "state": "ACTIVE",
                 "refs": [
                   {"kind": "material", "material_id": "mt_0001", "quote": "4500包邮的，七天可退", "box": [50.0, 63.5, 96.0, 67.2]}
                 ]}
              ]
            }
            """.trimIndent(),
            Charsets.UTF_8,
        )
    }

    @Test
    fun `没有 findings 时给空结果，不写文件`() = runBlocking {
        val result = service().compare(session)
        assertTrue(result.points.isEmpty())
        assertTrue(result.rejections.isEmpty())
        assertTrue(!File(tmp.root, "materials/$session/confirm_points.json").exists())
    }

    @Test
    fun `正常两轮候选都过判官，分配 cp 号并落盘`() = runBlocking {
        seedFindings()
        val result = service().compare(session)

        assertEquals(listOf("cp_0001", "cp_0002"), result.points.map { it.pointId })
        assertTrue(result.points.all { it.status == "PENDING" })
        assertEquals("MONEY", result.points[0].dim)
        assertEquals(2, result.points[0].anchors.size)

        val summary = service().summary(session)
        assertEquals(2, summary.unconfirmedCount)
        assertEquals(2, summary.items.size)
        assertTrue(!summary.hasMore)
    }

    @Test
    fun `模型编造锚点整条丢掉并计数`() = runBlocking {
        seedFindings()
        val result = service(respond = { _, _ -> ONE_FAKE_POINT }).compare(session)
        assertTrue(result.points.isEmpty())
        assertEquals(1, result.rejections.size)
        assertTrue(result.rejections[0].reason.contains("锚点不在已验证出处里"))
    }

    @Test
    fun `模型两次给不出 JSON 就报 E_SCHEMA_INVALID`() {
        seedFindings()
        val failure = assertThrows(EngineFailure::class.java) {
            runBlocking { service(respond = { _, _ -> "抱歉，我无法完成" }).compare(session) }
        }
        assertEquals(ErrorCode.SCHEMA_INVALID, failure.code)
        assertTrue(failure.message!!.contains("已试 2 次"))
    }

    @Test
    fun `重跑时同一批点不重复发号`() = runBlocking {
        seedFindings()
        val first = service().compare(session)
        assertEquals(listOf("cp_0001", "cp_0002"), first.points.map { it.pointId })

        // P34：模型每轮都会把同一件事再说一遍。上一轮还没人处理的点整批换新（号不变），
        // 而不是每次追加一批——否则首屏会出现两条「包邮还是到付」。
        val second = service().compare(session)
        assertEquals(listOf("cp_0001", "cp_0002"), second.points.map { it.pointId })

        val all = service().points(session)
        assertEquals(2, all.size)
    }

    @Test
    fun `重跑不动已经处理过的点`() = runBlocking {
        seedFindings()
        service().compare(session)
        service().recordAction("cp_0001", "CONFIRMED")

        val second = service().compare(session)

        val kept = second.points.single { it.pointId == "cp_0001" }
        assertEquals("CONFIRMED", kept.status)
        assertEquals(1, second.points.count { it.status == "PENDING" })
    }

    @Test
    fun `锚点跨两个商品组的确认点被拒，同组的那条带上组号`() = runBlocking {
        seedFindings()
        val result = service(groupOf = { id -> if (id == "mt_0001") "g_phone_a" else "g_pad" })
            .compare(session)

        // 「包邮 vs 运费到付」引用的是两台机器的材料——一条结论不能横跨两个商品，
        // 这正是「手机」会话里误报的形态，必须被拒而不是发给用户。
        assertEquals(1, result.points.size)
        assertTrue(result.points[0].title.contains("发货"))
        assertEquals("g_phone_a", result.points[0].groupKey)
        assertTrue(result.rejections.any { it.reason == "CROSS_GROUP" })
    }

    @Test
    fun `全部未归类时一条都不拒`() = runBlocking {
        seedFindings()
        val result = service().compare(session)

        // 未归类是「还没分组」，不是「两个不同商品」。一次改动不能把老会话全部变成
        // 「没有待确认」——那比跨组误报更难发现。
        assertEquals(2, result.points.size)
        assertTrue(result.rejections.none { it.reason == "CROSS_GROUP" })
        assertNull(result.points[0].groupKey)
        // 不拒还不够：这条点没有分组约束，必须让 A 显式看见，否则「不拒绝」就是「看不见」。
        assertEquals(ConfirmedPoint.SCOPE_UNGROUPED, result.points[0].scope)
    }

    @Test
    fun `SKIPPED 之后不进未确认数，非法动作报 INVALID_ACTION`() = runBlocking {
        seedFindings()
        service().compare(session)

        val updated = service().recordAction("cp_0001", "SKIPPED")
        assertNotNull(updated)
        assertEquals("SKIPPED", updated!!.status)
        assertEquals(1, service().summary(session).unconfirmedCount)

        val failure = assertThrows(EngineFailure::class.java) {
            service().recordAction("cp_0001", "MAYBE")
        }
        assertEquals(ErrorCode.INVALID_ACTION, failure.code)
    }

    @Test
    fun `不存在的 point_id 返回 null，由上层报 NOT_FOUND`() {
        assertNull(service().recordAction("cp_9999", "CONFIRMED"))
        assertNull(service().pointDetail("cp_9999"))
    }

    @Test
    fun `整组都没写时报一条缺项线索，不伪造引用`() = runBlocking {
        seedFindings()
        val table = GroupTable(
            groupKeys = listOf("g_phone"),
            titles = listOf("索尼 A7M3"),
            rows = listOf(
                GroupTableRow(
                    "PRICE",
                    listOf(GroupTableCell("4500", "mt_0001", "4500包邮的", null, CellStatus.PRESENT)),
                ),
                GroupTableRow(
                    "SHIPPING",
                    listOf(GroupTableCell(null, null, null, null, CellStatus.ABSENT)),
                ),
            ),
        )
        val result = service(respond = { _, _ -> "{\"confirm_points\": []}" }, tableOf = { table })
            .compare(session)
        val point = result.points.single { it.source == ConfirmedPoint.SOURCE_RULE_ABSENT }
        // 分组表的 SHIPPING 维度映射到确认点的 MONEY 维度，不能直接用分组表枚举
        assertEquals("MONEY", point.dim)
        assertEquals(ConfirmedPoint.SOURCE_RULE_ABSENT, point.source)
        assertEquals("g_phone", point.groupKey)
        assertTrue(point.anchors.isEmpty())
        assertTrue(point.suggestion.contains("运费"))
    }

    @Test
    fun `有一份材料写了运费就不补缺项线索`() = runBlocking {
        seedFindings()
        val table = GroupTable(
            groupKeys = listOf("g_phone"),
            titles = listOf("索尼 A7M3"),
            rows = listOf(
                GroupTableRow(
                    "SHIPPING",
                    listOf(GroupTableCell("包邮", "mt_0001", "4500包邮的", null, CellStatus.PRESENT)),
                ),
            ),
        )
        val result = service(respond = { _, _ -> "{\"confirm_points\": []}" }, tableOf = { table })
            .compare(session)
        assertTrue(result.points.none { it.source == ConfirmedPoint.SOURCE_RULE_ABSENT })
    }

    @Test
    fun `没有 findings 时仍然补出整组没写的缺项，且不调模型`() = runBlocking {
        // 不 seed 任何 finding：这一轮 ④ 一条都没查出来
        val table = GroupTable(
            groupKeys = listOf("g_phone"),
            titles = listOf("索尼 A7M3"),
            rows = listOf(
                GroupTableRow(
                    "SHIPPING",
                    listOf(GroupTableCell(null, null, null, null, CellStatus.ABSENT)),
                ),
            ),
        )
        var called = false
        val result = service(
            respond = { _, _ -> called = true; "{}" },
            tableOf = { table },
        ).compare(session)

        assertFalse("没有 findings 时不该调模型", called)
        val point = result.points.single { it.source == ConfirmedPoint.SOURCE_RULE_ABSENT }
        assertEquals("MONEY", point.dim)
        assertTrue(point.suggestion.contains("运费"))
    }

    /**
     * Issue #23：保修不是普适维度——食品、耗材、服务预付都没有保修这回事。
     * 整组 WARRANTY 为空时不该再补「保修还没写」；价格/运费/退换照补。
     */
    @Test
    fun `保修不是普适维度，整组没写也不补`() = runBlocking {
        val table = GroupTable(
            groupKeys = listOf("g_supplement"),
            titles = listOf("FoYes 锌镁肌酸粉 180g"),
            rows = listOf(
                GroupTableRow(
                    "PRICE",
                    listOf(GroupTableCell(null, null, null, null, CellStatus.ABSENT)),
                ),
                GroupTableRow(
                    "WARRANTY",
                    listOf(GroupTableCell(null, null, null, null, CellStatus.ABSENT)),
                ),
            ),
        )
        val result = service(
            respond = { _, _ -> "{}" },
            tableOf = { table },
        ).compare(session)

        val titles = result.points
            .filter { it.source == ConfirmedPoint.SOURCE_RULE_ABSENT }
            .map { it.title }
        assertTrue("价格缺席该补", titles.any { it.contains("价格") })
        assertTrue("保修缺席不该补：$titles", titles.none { it.contains("保修") })
    }

    @Test
    fun `空轮收尾保留规则缺席点，不会把刚补的线索抹掉`() = runBlocking {
        val table = GroupTable(
            groupKeys = listOf("g_phone"),
            titles = listOf("索尼 A7M3"),
            rows = listOf(
                GroupTableRow(
                    "SHIPPING",
                    listOf(GroupTableCell(null, null, null, null, CellStatus.ABSENT)),
                ),
            ),
        )
        val svc = service(respond = { _, _ -> "{\"confirm_points\": []}" }, tableOf = { table })
        svc.compare(session)
        svc.resolveEmptyRound(session)

        assertTrue(
            "规则缺席点不该被空轮收尾清掉",
            svc.points(session).any { it.source == ConfirmedPoint.SOURCE_RULE_ABSENT },
        )
    }

    @Test
    fun `模型重写的引文只差空白也能补上坐标并通过判官`() = runBlocking {
        seedFindings()
        // 引文多一个空格、且不带 box：归一化后应匹配到 fd_0001 的坐标，不能被判成编造
        val respond = """{"confirm_points":[{"title":"包邮和运费到付对不上","dim":"MONEY","risk":"MONEY",
            "severity":3,"suggestion":"到底是包邮还是到付？",
            "anchors":[{"material_id":"mt_0001","quote":"4500 包邮的","box":null},
                       {"material_id":"mt_0003","quote":"运费到付","box":null}]}]}"""
        val result = service(respond = { _, _ -> respond }).compare(session)

        val point = result.points.first { it.title.contains("包邮") }
        assertNotNull(point.anchors.first().box)
    }

    companion object {
        const val TWO_POINTS = """
        {
          "confirm_points": [
            {"title": "包邮和运费到付两种说法对不上", "dim": "MONEY", "risk": "MONEY", "severity": 3,
             "suggestion": "前面说 4500 包邮，后面又说运费到付，到底是哪一种？",
             "anchors": [
               {"material_id": "mt_0001", "box": [50.0, 63.5, 70.0, 67.2], "quote": "4500包邮的"},
               {"material_id": "mt_0003", "box": null, "quote": "运费到付"}
             ]},
            {"title": "发货时间没有约定", "dim": "UNTIL", "risk": "USAGE", "severity": 2,
             "suggestion": "付款后多久发货？发什么快递？",
             "anchors": [
               {"material_id": "mt_0001", "box": [50.0, 63.5, 96.0, 67.2], "quote": "4500包邮的，七天可退"}
             ]}
          ]
        }
        """

        const val ONE_FAKE_POINT = """
        {"confirm_points": [
          {"title": "卖家可能另有隐情", "dim": "WHO", "risk": "USAGE", "severity": 3,
           "suggestion": "卖家是谁？",
           "anchors": [{"material_id": "mt_0009", "box": null, "quote": "编出来的原文"}]}
        ]}
        """
    }
}