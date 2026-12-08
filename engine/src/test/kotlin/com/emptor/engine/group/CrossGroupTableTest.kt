package com.emptor.engine.group

import com.emptor.engine.analyze.Point
import com.emptor.engine.analyze.PointsDoc
import com.emptor.engine.api.CellStatus
import com.emptor.engine.store.MaterialStore
import com.emptor.engine.store.SOURCE_MANUAL
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CrossGroupTableTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun `六列缺项留空，有值的能指回材料`() {
        val root = tmp.root
        val store = MaterialStore(root) { true }
        val groups = GroupStore(root)
        val session = "ses_g"
        val a1 = store.stageText(session, "com.test", "联想 R7000 2024 价格 ¥6999", "USER_PASTE")
        val a2 = store.stageText(session, "com.test", "保修两年，支持七天无理由", "USER_PASTE")
        val b1 = store.stageText(session, "com.test", "戴尔 灵越 价格 5999", "USER_PASTE")
        store.setProductGroups(
            session,
            mapOf(a1.materialId to "g_0001", a2.materialId to "g_0001", b1.materialId to "g_0002"),
            SOURCE_MANUAL,
        )
        groups.save(
            session,
            listOf(
                GroupRecord("g_0001", "联想 R7000", 0L, "MANUAL"),
                GroupRecord("g_0002", "戴尔 灵越", 0L, "MANUAL"),
            ),
        )

        val docs = mapOf(
            a1.materialId to PointsDoc(
                a1.materialId,
                "PRODUCT",
                listOf(
                    Point("MONEY", "VALUE", "¥6999", "¥6999", null),
                    Point("COND", "VALUE", "包邮", "包邮", null),
                ),
                emptyList(),
            ),
            a2.materialId to PointsDoc(
                a2.materialId,
                "PRODUCT",
                listOf(
                    Point("COND", "VALUE", "保修两年", "保修两年", null),
                    Point("COND", "VALUE", "七天无理由退货", "七天无理由退货", null),
                ),
                emptyList(),
            ),
            b1.materialId to PointsDoc(
                b1.materialId,
                "PRODUCT",
                listOf(Point("MONEY", "VALUE", "5999", "价格 5999", null)),
                emptyList(),
            ),
        )

        val table = CrossGroupTable(store, groups) { docs[it.materialId] }.build(session)

        assertEquals(listOf("g_0001", "g_0002"), table.groupKeys)
        assertEquals(listOf("联想 R7000", "戴尔 灵越"), table.titles)

        val price = table.rows.first { it.dim == "PRICE" }
        assertEquals("¥6999", price.cells[0].value)
        assertEquals(a1.materialId, price.cells[0].materialId)
        assertEquals("5999", price.cells[1].value)

        val shipping = table.rows.first { it.dim == "SHIPPING" }
        assertEquals("包邮", shipping.cells[0].value)
        assertNull(shipping.cells[1].value)

        val warranty = table.rows.first { it.dim == "WARRANTY" }
        assertEquals("保修两年", warranty.cells[0].value)
        assertNull(warranty.cells[1].value)

        val returns = table.rows.first { it.dim == "RETURNS" }
        assertEquals("七天无理由退货", returns.cells[0].value)
        assertNull(returns.cells[1].value)

        val invoice = table.rows.first { it.dim == "INVOICE" }
        assertNull(invoice.cells[0].value)
        assertNull(invoice.cells[0].materialId)
        // 两列都分析过，缺项必须是 ABSENT（没写），而不是 UNANALYZED（未分析）。
        assertEquals(CellStatus.ABSENT, invoice.cells[0].status)
        assertEquals(CellStatus.ABSENT, invoice.cells[1].status)
        assertEquals(CellStatus.PRESENT, price.cells[0].status)
    }

    @Test
    fun `没跑过分析的一组不能被当成没写`() {
        val store = MaterialStore(tmp.root) { true }
        val groups = GroupStore(tmp.root)
        val session = "ses_unanalyzed"
        val analyzed = store.stageText(session, "com.test", "价格 1000", "USER_PASTE")
        val pending = store.stageText(session, "com.test", "还在排队分析的截图", "USER_PASTE")
        store.setProductGroups(
            session,
            mapOf(analyzed.materialId to "g_0001", pending.materialId to "g_0002"),
            SOURCE_MANUAL,
        )
        groups.save(
            session,
            listOf(
                GroupRecord("g_0001", "已分析", 0L, "MANUAL"),
                GroupRecord("g_0002", "未分析", 0L, "MANUAL"),
            ),
        )

        val table = CrossGroupTable(store, groups) { material ->
            // g_0002 的 loadPoints 返回 null：模拟模型还没跑过这一组
            if (material.materialId == analyzed.materialId) {
                PointsDoc(
                    material.materialId,
                    "PRODUCT",
                    listOf(Point("MONEY", "VALUE", "1000", "价格 1000", null)),
                    emptyList(),
                )
            } else {
                null
            }
        }.build(session)

        val price = table.rows.first { it.dim == "PRICE" }
        val warranty = table.rows.first { it.dim == "WARRANTY" }

        assertEquals(CellStatus.PRESENT, price.cells[0].status)
        assertEquals("1000", price.cells[0].value)
        // 已分析但没写 → ABSENT
        assertEquals(CellStatus.ABSENT, warranty.cells[0].status)
        // 一份 points 都没有 → UNANALYZED，绝不能是 ABSENT
        assertEquals(CellStatus.UNANALYZED, price.cells[1].status)
        assertEquals(CellStatus.UNANALYZED, warranty.cells[1].status)
        assertNull(price.cells[1].value)
        assertNull(price.cells[1].materialId)
    }

    @Test
    fun `同组里有一份还没分析时，整组不能判没写`() {
        val store = MaterialStore(tmp.root) { true }
        val groups = GroupStore(tmp.root)
        val session = "ses_half_analyzed"
        val analyzed = store.stageText(session, "com.test", "价格 1000，包邮", "USER_PASTE")
        val pending = store.stageText(session, "com.test", "同商品的第二张截图，还没跑分析", "USER_PASTE")
        store.setProductGroups(
            session,
            mapOf(analyzed.materialId to "g_0001", pending.materialId to "g_0001"),
            SOURCE_MANUAL,
        )
        groups.save(session, listOf(GroupRecord("g_0001", "联想 R7000", 0L, "MANUAL")))

        val table = CrossGroupTable(store, groups) { material ->
            if (material.materialId == analyzed.materialId) {
                PointsDoc(
                    material.materialId,
                    "PRODUCT",
                    listOf(Point("MONEY", "VALUE", "1000", "价格 1000", null)),
                    emptyList(),
                )
            } else {
                // 这一份还没跑过分析：组里一半看过、一半没看
                null
            }
        }.build(session)

        val warranty = table.rows.first { it.dim == "WARRANTY" }
        // 看着像「没写」，但组里还有一份没分析，只能说「未分析」——不许替没看的材料下结论
        assertEquals(CellStatus.UNANALYZED, warranty.cells.single().status)
    }

    @Test
    fun `组内按 seq 取第一条命中的材料`() {
        val root = tmp.root
        val store = MaterialStore(root) { true }
        val groups = GroupStore(root)
        val session = "ses_order"
        val first = store.stageText(session, "com.test", "价格 1000", "USER_PASTE")
        val second = store.stageText(session, "com.test", "价格 2000", "USER_PASTE")
        store.setProductGroups(session, mapOf(first.materialId to "g_0001", second.materialId to "g_0001"), SOURCE_MANUAL)
        groups.save(session, listOf(GroupRecord("g_0001", "商品", 0L, "MANUAL")))

        val table = CrossGroupTable(store, groups) { material ->
            val text = if (material.materialId == first.materialId) "1000" else "2000"
            PointsDoc(material.materialId, "PRODUCT", listOf(Point("MONEY", "VALUE", text, "价格 $text", null)), emptyList())
        }.build(session)

        assertEquals("1000", table.rows.first { it.dim == "PRICE" }.cells.single().value)
        assertEquals(first.materialId, table.rows.first { it.dim == "PRICE" }.cells.single().materialId)
    }

    @Test
    fun `赠品营销文案不会被当成价格`() {
        val store = MaterialStore(tmp.root) { true }
        val groups = GroupStore(tmp.root)
        val session = "ses_promo"
        val id = store.stageText(session, "com.test", "赠价值超4500元互联网权益礼包", "USER_PASTE")
        store.setProductGroups(session, mapOf(id.materialId to "g_0001"), SOURCE_MANUAL)
        groups.save(session, listOf(GroupRecord("g_0001", "商品", 0L, "MANUAL")))

        val table = CrossGroupTable(store, groups) { material ->
            PointsDoc(
                material.materialId,
                "PRODUCT",
                listOf(Point("MONEY", "VALUE", "赠价值超4500元互联网权益礼包", "赠价值超4500元互联网权益礼包", null)),
                emptyList(),
            )
        }.build(session)

        assertNull(table.rows.first { it.dim == "PRICE" }.cells.single().value)
    }

    @Test
    fun `英文材料里的金额不会因为没写价格二字而被当成没写`() {
        val store = MaterialStore(tmp.root) { true }
        val groups = GroupStore(tmp.root)
        val session = "ses_en"
        val id = store.stageText(session, "com.test", "Seller: iphone 17 256G, 5771", "USER_PASTE")
        store.setProductGroups(session, mapOf(id.materialId to "g_0001"), SOURCE_MANUAL)
        groups.save(session, listOf(GroupRecord("g_0001", "iPhone 17", 0L, "MANUAL")))

        val table = CrossGroupTable(store, groups) { material ->
            PointsDoc(
                material.materialId,
                "PRODUCT",
                // 规则层已经把它抽成 MONEY，原文里却没有「价格 / ¥」字样
                listOf(Point("MONEY", "VALUE", "5771", "5771", null)),
                emptyList(),
            )
        }.build(session)

        val price = table.rows.first { it.dim == "PRICE" }.cells.single()
        assertEquals(CellStatus.PRESENT, price.status)
        assertEquals("5771", price.value)
    }

    @Test
    fun `运费也是 MONEY，但不能被当成商品价格`() {
        val store = MaterialStore(tmp.root) { true }
        val groups = GroupStore(tmp.root)
        val session = "ses_freight"
        val id = store.stageText(session, "com.test", "包邮 到付", "USER_PASTE")
        store.setProductGroups(session, mapOf(id.materialId to "g_0001"), SOURCE_MANUAL)
        groups.save(session, listOf(GroupRecord("g_0001", "商品", 0L, "MANUAL")))

        val table = CrossGroupTable(store, groups) { material ->
            PointsDoc(
                material.materialId,
                "PRODUCT",
                listOf(Point("MONEY", "VALUE", "包邮", "包邮", null)),
                emptyList(),
            )
        }.build(session)

        assertNull(table.rows.first { it.dim == "PRICE" }.cells.single().value)
        assertEquals("包邮", table.rows.first { it.dim == "SHIPPING" }.cells.single().value)
    }

    /**
     * 「店铺优惠后 ¥7480 起」是**到手价**，不能因为含「优惠」就当营销词排掉。
     *
     * 上一版 `excluded` 里有整词「优惠」，真机「手机」会话里 mt_0018 的 7480 起
     * 就是这么被吞掉的，最后轮到一张售后页的孤零零的 `7` 当了价格。
     */
    @Test
    fun `优惠后的到手价不能被排除词吞掉`() {
        val store = MaterialStore(tmp.root) { true }
        val groups = GroupStore(tmp.root)
        val session = "ses_discount"
        val id = store.stageText(session, "com.test", "店铺优惠后¥7480起", "USER_PASTE")
        store.setProductGroups(session, mapOf(id.materialId to "g_0001"), SOURCE_MANUAL)
        groups.save(session, listOf(GroupRecord("g_0001", "商品", 0L, "MANUAL")))

        val table = CrossGroupTable(store, groups) { material ->
            PointsDoc(
                material.materialId,
                "PRODUCT",
                listOf(Point("MONEY", "VALUE", "7480起", "店铺优惠后¥7480起", null)),
                emptyList(),
            )
        }.build(session)

        val price = table.rows.first { it.dim == "PRICE" }.cells.single()
        assertEquals(CellStatus.PRESENT, price.status)
        assertEquals("7480起", price.value)
    }

    @Test
    fun `命中格带出 points 的坐标，没有坐标的只留空`() {
        val root = tmp.root
        val store = MaterialStore(root) { true }
        val groups = GroupStore(root)
        val session = "ses_box"
        val a1 = store.stageImage(session, "com.test", ByteArray(64) { it.toByte() }, "USER_CAPTURE")
        store.setProductGroups(session, mapOf(a1.materialId to "g_0001"), SOURCE_MANUAL)
        groups.save(session, listOf(GroupRecord("g_0001", "联想 R7000", 0L, "MANUAL")))
        val docs = mapOf(
            a1.materialId to PointsDoc(
                a1.materialId,
                "PRODUCT",
                listOf(
                    Point("MONEY", "VALUE", "¥6999", "¥6999", listOf(10.0, 20.0, 30.0, 25.0)),
                    Point("COND", "VALUE", "包邮", "包邮", null),
                ),
                emptyList(),
            ),
        )

        val table = CrossGroupTable(store, groups) { docs[it.materialId] }.build(session)

        val price = table.rows.first { it.dim == "PRICE" }.cells[0]
        assertEquals(CellStatus.PRESENT, price.status)
        // E-01：坐标必须原样带出去，否则证据页没有可画的位置
        assertEquals(listOf(10.0, 20.0, 30.0, 25.0), price.box)
        val shipping = table.rows.first { it.dim == "SHIPPING" }.cells[0]
        assertEquals(CellStatus.PRESENT, shipping.status)
        assertNull(shipping.box)
    }

    @Test
    fun `查证用表只认 VALUE，用户转述不进 known`() {
        val root = tmp.root
        val store = MaterialStore(root) { true }
        val groups = GroupStore(root)
        val session = "ses_value_only"
        val a1 = store.stageText(session, "com.test", "卖家说 100，页面标 6999", "USER_PASTE")
        store.setProductGroups(session, mapOf(a1.materialId to "g_0001"), SOURCE_MANUAL)
        groups.save(session, listOf(GroupRecord("g_0001", "联想 R7000", 0L, "MANUAL")))
        val docs = mapOf(
            a1.materialId to PointsDoc(
                a1.materialId,
                "PRODUCT",
                listOf(
                    Point("MONEY", "UNVERIFIABLE", "100", "卖家说 100", null),
                    Point("MONEY", "VALUE", "6999", "页面标 6999", null),
                ),
                emptyList(),
            ),
        )

        val all = CrossGroupTable(store, groups) { docs[it.materialId] }.build(session)
        assertEquals("100", all.rows.first { it.dim == "PRICE" }.cells[0].value)

        val verified = CrossGroupTable(store, groups) { docs[it.materialId] }
            .build(session, valueOnly = true)
        assertEquals("6999", verified.rows.first { it.dim == "PRICE" }.cells[0].value)
    }
}