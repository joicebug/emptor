package com.emptor.engine.api

import com.emptor.engine.store.MaterialStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** 2026-12-23 v3.0 复测 P1-07：异类报价不互比，同目标差异按字段挂对应原文依据。 */
class V3DecisionComparisonTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun <T> ok(result: EngineResult<T>): T = when (result) {
        is EngineResult.Ok -> result.data
        is EngineResult.Err -> throw AssertionError("期望成功，实际 ${result.code}：${result.message}")
    }

    @Test
    fun `网课与充值不互相比较_各自不出现对方差异`() {
        val root = tmp.newFolder("engine-p107-kind")
        val api = EngineApiImpl(root, { null })
        val sid = ok(api.createSession("P1-07 异类"))
        val store = MaterialStore(root) { true }
        val courseMat = store.stageText(sid, "com.emptor.app", "周末写作网课\n基础班 199 元\n回放 90 天", "USER_PASTE").materialId
        val rechargeMat = store.stageText(sid, "com.emptor.app", "星河点券\n600 点券\n支付 60 元", "USER_PASTE").materialId
        val courseGroup = ok(api.createGroup(sid, listOf(courseMat), "周末写作网课"))
        val rechargeGroup = ok(api.createGroup(sid, listOf(rechargeMat), "星河点券"))

        val course = ok(
            api.confirmOffer(
                sid, courseGroup.groupKey,
                OfferDraft(
                    selectedSpec = "基础班", deliveryKind = "COURSE", title = "周末写作网课",
                    merchant = "清溪学堂", validity = "回放 90 天", payableMinor = 19900,
                    currency = "CNY", sources = listOf(Anchor(courseMat, null, "基础班 199 元")),
                ),
            ),
        )
        val recharge = ok(
            api.confirmOffer(
                sid, rechargeGroup.groupKey,
                OfferDraft(
                    selectedSpec = "600 点券", deliveryKind = "RECHARGE", title = "星河点券",
                    merchant = "星河直充", region = "安卓星湾一区", payableMinor = 6000,
                    currency = "CNY", sources = listOf(Anchor(rechargeMat, null, "600 点券")),
                ),
            ),
        )
        assertEquals(2, ok(api.listOffers(sid)).size)

        val courseDecision = ok(api.getDecision(sid, course.offerId, course.version))
        assertEquals("网课不应拿充值当差异来源", 0, courseDecision.items.count { it.kind == "DIFFERENCE" })
        val rechargeDecision = ok(api.getDecision(sid, recharge.offerId, recharge.version))
        assertEquals("充值不应拿网课当差异来源", 0, rechargeDecision.items.count { it.kind == "DIFFERENCE" })
        assertEquals(course.offerId, courseDecision.offerId)
        assertEquals(recharge.offerId, rechargeDecision.offerId)
    }

    @Test
    fun `同目标差异按字段挂对应原文_不把别的字段引文混进来`() {
        val root = tmp.newFolder("engine-p107-evidence")
        val api = EngineApiImpl(root, { null })
        val sid = ok(api.createSession("P1-07 字段依据"))
        val store = MaterialStore(root) { true }
        val advancedQuote = "进阶班 259 元，回放 90 天"
        val basicQuote = "基础班 199 元"
        val advancedText = "进阶班课程页\n清溪学堂\n全国\n$advancedQuote"
        val basicText = "基础班课程页\n松林夜校\n全国\n$basicQuote"
        val advMat = store.stageText(sid, "com.emptor.app", advancedText, "USER_PASTE").materialId
        val baseMat = store.stageText(sid, "com.emptor.app", basicText, "USER_PASTE").materialId
        val advGroup = ok(api.createGroup(sid, listOf(advMat), "周末写作进阶班"))
        val baseGroup = ok(api.createGroup(sid, listOf(baseMat), "周末写作基础班"))

        val advanced = ok(
            api.confirmOffer(
                sid, advGroup.groupKey,
                OfferDraft(
                    selectedSpec = "进阶班", deliveryKind = "COURSE", title = "周末写作进阶班",
                    merchant = "清溪学堂", region = "全国", validity = "回放 90 天",
                    payableMinor = 25900, currency = "CNY",
                    sources = listOf(
                        Anchor(advMat, null, advancedQuote),
                        Anchor(advMat, null, "清溪学堂"),
                        Anchor(advMat, null, "全国"),
                    ),
                ),
            ),
        )
        val basic = ok(
            api.confirmOffer(
                sid, baseGroup.groupKey,
                OfferDraft(
                    selectedSpec = "基础班", deliveryKind = "COURSE", title = "周末写作基础班",
                    merchant = "松林夜校", region = "全国",
                    payableMinor = 19900, currency = "CNY",
                    sources = listOf(Anchor(baseMat, null, basicQuote), Anchor(baseMat, null, "松林夜校")),
                ),
            ),
        )

        val items = ok(api.getDecision(sid, advanced.offerId, advanced.version))
            .items.filter { it.kind == "DIFFERENCE" }.associateBy { it.title }
        assertEquals(setOf("期限", "价格", "档位", "商家"), items.keys)
        assertEquals(
            "期限只挂含期限值的 002 引文，不挂商家/地区",
            listOf(advancedQuote),
            items.getValue("期限").anchors.map { it.quote },
        )
        assertEquals(
            "价格只挂两边各自的价格引文",
            setOf(advancedQuote, basicQuote),
            items.getValue("价格").anchors.map { it.quote }.toSet(),
        )
        assertEquals(
            "档位只挂各自含档位值的引文",
            setOf(advancedQuote, basicQuote),
            items.getValue("档位").anchors.map { it.quote }.toSet(),
        )
        assertEquals(
            "商家只挂各自的商家原文，不把价格引文反复贴过来",
            setOf("清溪学堂", "松林夜校"),
            items.getValue("商家").anchors.map { it.quote }.toSet(),
        )
        val allDiffQuotes = items.values.flatMap { it.anchors }.map { it.quote }.toSet()
        assertFalse("地区相同，不应把地区原文混入差异依据", "全国" in allDiffQuotes)
        assertEquals(1, ok(api.getDecision(sid, basic.offerId, basic.version)).let { d ->
            d.items.count {
                it.kind == "DIFFERENCE" && it.title == "期限" &&
                    it.detail.contains("所选：未写") && it.detail.contains("进阶班：回放 90 天")
            }
        })
    }

    @Test
    fun `字段没有对应原文时明确标注可能手填_不冒充有依据`() {
        val root = tmp.newFolder("engine-p107-missing")
        val api = EngineApiImpl(root, { null })
        val sid = ok(api.createSession("P1-07 缺依据"))
        val store = MaterialStore(root) { true }
        val advQuote = "进阶班 259 元"
        val baseQuote = "基础班 199 元"
        val advMat = store.stageText(sid, "com.emptor.app", "进阶班课程页\n$advQuote", "USER_PASTE").materialId
        val baseMat = store.stageText(sid, "com.emptor.app", "基础班课程页\n$baseQuote", "USER_PASTE").materialId
        val advGroup = ok(api.createGroup(sid, listOf(advMat), "周末写作进阶班"))
        val baseGroup = ok(api.createGroup(sid, listOf(baseMat), "周末写作基础班"))
        val advanced = ok(
            api.confirmOffer(
                sid, advGroup.groupKey,
                OfferDraft(
                    selectedSpec = "进阶班", deliveryKind = "COURSE",
                    validity = "回放 90 天", channel = "客服手工补录",
                    payableMinor = 25900, currency = "CNY",
                    sources = listOf(Anchor(advMat, null, advQuote)),
                ),
            ),
        )
        ok(
            api.confirmOffer(
                sid, baseGroup.groupKey,
                OfferDraft(
                    selectedSpec = "基础班", deliveryKind = "COURSE",
                    payableMinor = 19900, currency = "CNY",
                    sources = listOf(Anchor(baseMat, null, baseQuote)),
                ),
            ),
        )
        val items = ok(api.getDecision(sid, advanced.offerId, advanced.version))
            .items.filter { it.kind == "DIFFERENCE" }.associateBy { it.title }
        val validity = items.getValue("期限")
        assertTrue("期限值没有原文依据时必须标注", validity.detail.contains("未附原文依据，可能为手填"))
        assertEquals(emptyList<Anchor>(), validity.anchors)
        val channel = items.getValue("渠道")
        assertTrue(channel.detail.contains("未附原文依据，可能为手填"))
        assertEquals(emptyList<Anchor>(), channel.anchors)
        assertTrue(items.getValue("价格").detail.contains("259.00 元"))
    }
}
