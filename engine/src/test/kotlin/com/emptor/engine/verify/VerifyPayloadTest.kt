package com.emptor.engine.verify

import com.emptor.engine.api.CellStatus
import com.emptor.engine.api.GroupTable
import com.emptor.engine.api.GroupTableCell
import com.emptor.engine.api.GroupTableRow
import com.emptor.engine.store.Material
import org.junit.Assert.assertEquals
import org.junit.Test

/** ④ 的输入里每个 group 要带 `product_key`，模型才知道「只在同一商品内比」。 */
class VerifyPayloadTest {

    private fun material(id: String, productKey: String?): Material = Material(
        materialId = id,
        sessionId = "ses_test",
        rawPath = "materials/ses_test/$id.txt",
        sourceKind = "TEXT",
        state = "PROMOTED",
        seq = 1,
        sha256 = "0".repeat(64),
        capturedAt = 1L,
        productKey = productKey,
    )

    @Test
    fun `只把 VALUE 点发给查证模型`() {
        val doc = com.emptor.engine.analyze.PointsDoc(
            materialId = "mt_0001",
            pageKind = "PRODUCT",
            points = listOf(
                com.emptor.engine.analyze.Point("MONEY", "VALUE", "100", "原价 100", null),
                com.emptor.engine.analyze.Point("COND", "UNVERIFIABLE", "包邮", "卖家说包邮", null),
                com.emptor.engine.analyze.Point("UNTIL", "MISSING", null, null, null),
            ),
            unreadable = emptyList(),
        )

        val payload = VerifyPayload.build(
            sessionId = "ses_test",
            groups = listOf(material("mt_0001", "g_phone_a") to doc),
            sources = emptyList(),
        )

        val points = payload.getJSONArray("groups").getJSONObject(0).getJSONArray("points")
        assertEquals(1, points.length())
        assertEquals("VALUE", points.getJSONObject(0).getString("state"))
        assertEquals("100", points.getJSONObject(0).getString("value_raw"))
    }

    @Test
    fun `每个 group 带上材料所属商品`() {
        val payload = VerifyPayload.build(
            sessionId = "ses_test",
            groups = listOf(material("mt_0001", "g_phone_a") to null, material("mt_0002", null) to null),
            sources = emptyList(),
        )

        val groups = payload.getJSONArray("groups")
        assertEquals(2, groups.length())
        assertEquals("g_phone_a", groups.getJSONObject(0).getString("product_key"))
        assertEquals("", groups.getJSONObject(1).getString("product_key"))
    }

    @Test
    fun `单商品会话不额外塞分组表`() {
        val payload = VerifyPayload.build(
            sessionId = "ses_test",
            groups = listOf(material("mt_0001", "g_phone_a") to null),
            sources = emptyList(),
            sessionTitle = "手机",
            table = null,
        )

        // 会话名可以带：它只是称呼。分组表不给——一组时它没有信息量，白白占 token。
        assertEquals("手机", payload.getString("session_title"))
        assertEquals(null, payload.optJSONArray("session_groups"))
    }

    @Test
    fun `多商品会话把已确认的格子一起给模型`() {
        val table = GroupTable(
            groupKeys = listOf("g_phone_a", "g_pad"),
            titles = listOf("iPhone 17 Pro", "iPad Pro 11"),
            rows = listOf(
                GroupTableRow(
                    "PRICE",
                    listOf(
                        GroupTableCell("5771", "mt_0001", "5771", status = CellStatus.PRESENT),
                        GroupTableCell("3999", "mt_0002", "3999", status = CellStatus.PRESENT),
                    ),
                ),
                GroupTableRow(
                    "INVOICE",
                    listOf(
                        GroupTableCell(null, null, null, status = CellStatus.ABSENT),
                        GroupTableCell("无发票", "mt_0002", "无发票", status = CellStatus.PRESENT),
                    ),
                ),
            ),
        )
        val payload = VerifyPayload.build(
            sessionId = "ses_test",
            groups = listOf(
                material("mt_0001", "g_phone_a") to null,
                material("mt_0002", "g_pad") to null,
            ),
            sources = emptyList(),
            sessionTitle = "手机",
            table = table,
        )

        val groups = payload.getJSONArray("session_groups")
        assertEquals(2, groups.length())
        assertEquals("iPhone 17 Pro", groups.getJSONObject(0).getString("title"))
        assertEquals("5771", groups.getJSONObject(0).getJSONObject("known").getString("PRICE"))
        // 「没写」的格子不能进 known：模型只该看到已经确认过的事实，
        // 否则它会把「这家没写发票」当成「这家没有发票」再去和别人比。
        assertEquals(false, groups.getJSONObject(0).getJSONObject("known").has("INVOICE"))
        assertEquals("无发票", groups.getJSONObject(1).getJSONObject("known").getString("INVOICE"))
    }
}