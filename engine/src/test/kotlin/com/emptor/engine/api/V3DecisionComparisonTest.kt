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
                    comparisonKey = "网课|同款",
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
                    comparisonKey = "网课|同款",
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

    @Test
    fun `缺比较键不能把无关实物放一起_同款不同档位照常对照`() {
        val root = tmp.newFolder("engine-p107-target")
        val api = EngineApiImpl(root, { null })
        val store = MaterialStore(root) { true }
        fun material(sid: String, text: String) =
            store.stageText(sid, "com.emptor.app", text, "USER_PASTE").materialId

        // 同款（同标题）不同档位，双方都没写 comparisonKey：同目标证据成立，照常对照。
        val sameSid = ok(api.createSession("同款不同档"))
        val bm = material(sameSid, "周末写作课\n基础班 199 元")
        val am = material(sameSid, "周末写作课\n进阶班 259 元，回放 90 天")
        val bg = ok(api.createGroup(sameSid, listOf(bm), "基础班"))
        val ag = ok(api.createGroup(sameSid, listOf(am), "进阶班"))
        ok(api.confirmOffer(sameSid, bg.groupKey, OfferDraft(
            selectedSpec = "基础班", deliveryKind = "COURSE", title = "周末写作课",
            payableMinor = 19900, currency = "CNY", sources = listOf(Anchor(bm, null, "基础班 199 元")),
        )))
        val advanced = ok(api.confirmOffer(sameSid, ag.groupKey, OfferDraft(
            selectedSpec = "进阶班", deliveryKind = "COURSE", title = "周末写作课",
            validity = "回放 90 天", payableMinor = 25900, currency = "CNY",
            sources = listOf(Anchor(am, null, "进阶班 259 元，回放 90 天")),
        )))
        val sameTargetDiff = ok(api.getDecision(sameSid, advanced.offerId, advanced.version))
            .items.filter { it.kind == "DIFFERENCE" }
        assertTrue("同目标不同档位必须保留价格对照", sameTargetDiff.any { it.title == "价格" })
        assertTrue("同目标不同档位必须保留档位对照", sameTargetDiff.any { it.title == "档位" })

        // 同为 PHYSICAL、都没写比较键，标题也毫无共同词：缺失比较键不是同目标证明。
        val diffSid = ok(api.createSession("无关实物"))
        val powder = material(diffSid, "原味蛋白粉\n39 元")
        val camera = material(diffSid, "远帆 X6 微单\n980 元")
        val pg = ok(api.createGroup(diffSid, listOf(powder), "原味蛋白粉"))
        val cg = ok(api.createGroup(diffSid, listOf(camera), "远帆 X6 微单"))
        ok(api.confirmOffer(diffSid, pg.groupKey, OfferDraft(
            selectedSpec = "原味蛋白粉", deliveryKind = "PHYSICAL", title = "原味蛋白粉",
            payableMinor = 3900, currency = "CNY", sources = listOf(Anchor(powder, null, "39 元")),
        )))
        val cam = ok(api.confirmOffer(diffSid, cg.groupKey, OfferDraft(
            selectedSpec = "远帆 X6 微单", deliveryKind = "PHYSICAL", title = "远帆 X6 微单",
            payableMinor = 98000, currency = "CNY", sources = listOf(Anchor(camera, null, "980 元")),
        )))
        assertTrue(
            "缺失比较键 + 标题不同 = 不能证明同目标",
            ok(api.getDecision(diffSid, cam.offerId, cam.version)).items.none { it.kind == "DIFFERENCE" },
        )

        // 只有一方写了比较键：也不能证明同目标，不比较。
        val oneSid = ok(api.createSession("单边比较键"))
        val om = material(oneSid, "周末写作课\n基础班 199 元\n进阶班 259 元")
        val og = ok(api.createGroup(oneSid, listOf(om), "同一材料双组"))
        // 同一材料不能同时属于两组；再补一份材料拆成两组，复用相同标题。
        val om2 = material(oneSid, "周末写作课\n进阶班 259 元，回放 90 天")
        val og2 = ok(api.createGroup(oneSid, listOf(om2), "第二组"))
        ok(api.confirmOffer(oneSid, og2.groupKey, OfferDraft(
            selectedSpec = "进阶班", deliveryKind = "COURSE", title = "周末写作课",
            payableMinor = 25900, currency = "CNY", comparisonKey = "课|同口径",
            sources = listOf(Anchor(om2, null, "进阶班 259 元，回放 90 天")),
        )))
        val oneKey = ok(api.confirmOffer(oneSid, og.groupKey, OfferDraft(
            selectedSpec = "基础班", deliveryKind = "COURSE", title = "周末写作课",
            payableMinor = 19900, currency = "CNY", sources = listOf(Anchor(om, null, "基础班 199 元")),
        )))
        assertTrue(
            "只有一方有比较键，不能当作同目标",
            ok(api.getDecision(oneSid, oneKey.offerId, oneKey.version)).items.none { it.kind == "DIFFERENCE" },
        )
    }

    @Test
    fun `价格与数量引文要过单位语境与数值边界`() {
        val root = tmp.newFolder("engine-p107-anchor-boundary")
        val api = EngineApiImpl(root, { null })
        val sid = ok(api.createSession("引文边界"))
        val store = MaterialStore(root) { true }
        val aText = "周末写作进阶班\n首充另赠 60 元\n支付 60 元\n共 11 门\n实际 1 门"
        val bText = "周末写作进阶班\n支付 70 元"
        val am = store.stageText(sid, "com.emptor.app", aText, "USER_PASTE").materialId
        val bm = store.stageText(sid, "com.emptor.app", bText, "USER_PASTE").materialId
        val ag = ok(api.createGroup(sid, listOf(am), "A"))
        val bg = ok(api.createGroup(sid, listOf(bm), "B"))
        val a = ok(api.confirmOffer(sid, ag.groupKey, OfferDraft(
            selectedSpec = "进阶班", deliveryKind = "COURSE", title = "周末写作课",
            payableMinor = 6000, currency = "CNY", quantityValue = "1", quantityUnit = "门",
            comparisonKey = "网课|同款",
            sources = listOf(
                Anchor(am, null, "首充另赠 60 元"),
                Anchor(am, null, "支付 60 元"),
                Anchor(am, null, "共 11 门"),
                Anchor(am, null, "实际 1 门"),
            ),
        )))
        ok(api.confirmOffer(sid, bg.groupKey, OfferDraft(
            selectedSpec = "进阶班", deliveryKind = "COURSE", title = "周末写作课",
            payableMinor = 7000, currency = "CNY", quantityValue = "11", quantityUnit = "门",
            comparisonKey = "网课|同款", sources = listOf(Anchor(bm, null, "支付 70 元")),
        )))
        val items = ok(api.getDecision(sid, a.offerId, a.version)).items.filter { it.kind == "DIFFERENCE" }
        val price = items.single { it.title == "价格" }
        assertEquals(
            "价格依据只含真正写应付的两句，不含同数的『另赠 60 元』",
            setOf("支付 60 元", "支付 70 元"),
            price.anchors.map { it.quote }.toSet(),
        )
        assertFalse("另赠 60 元不是应付 60 元的依据", price.anchors.any { it.quote == "首充另赠 60 元" })
        val quantity = items.single { it.title == "数量" }
        assertEquals("1 门只能挂 1 门的原文，不能挂 11 门", listOf("实际 1 门"), quantity.anchors.map { it.quote })
        assertFalse("11 门的数字边界不能被 1 门命中", quantity.anchors.any { it.quote == "共 11 门" })
    }

    @Test
    fun `同品牌前缀不同商品不互比_同课不同档位仍保留`() {
        val root = tmp.newFolder("engine-p107-brand")
        val api = EngineApiImpl(root, { null })
        val store = MaterialStore(root) { true }
        val sid = ok(api.createSession("同品牌异商品"))
        for (name in listOf("青山户外登山鞋", "青山户外帐篷")) {
            val m = store.stageText(sid, "com.test", name, "USER_PASTE").materialId
            val g = ok(api.createGroup(sid, listOf(m), name))
            ok(api.confirmOffer(sid, g.groupKey, OfferDraft(
                selectedSpec = name, title = name, deliveryKind = "PHYSICAL",
                payableMinor = if (name.endsWith("鞋")) 3900 else 300000,
            )))
        }
        assertTrue(
            "同品牌前缀不足以证明同目标",
            ok(api.getDecision(sid)).items.none { it.kind == "DIFFERENCE" },
        )

        // 正例：同一门课的不同档位，没有 comparisonKey 也仍要比较（去掉各自档位词后主体相同）。
        val courseSid = ok(api.createSession("同课不同档"))
        val bm = store.stageText(courseSid, "com.emptor.app", "周末写作基础班 199 元", "USER_PASTE").materialId
        val am = store.stageText(courseSid, "com.emptor.app", "周末写作进阶班 259 元", "USER_PASTE").materialId
        val bg = ok(api.createGroup(courseSid, listOf(bm), "基础班"))
        val ag = ok(api.createGroup(courseSid, listOf(am), "进阶班"))
        ok(api.confirmOffer(courseSid, bg.groupKey, OfferDraft(
            selectedSpec = "基础班", deliveryKind = "COURSE", title = "周末写作基础班",
            payableMinor = 19900, currency = "CNY",
        )))
        val courseAdv = ok(api.confirmOffer(courseSid, ag.groupKey, OfferDraft(
            selectedSpec = "进阶班", deliveryKind = "COURSE", title = "周末写作进阶班",
            payableMinor = 25900, currency = "CNY",
        )))
        assertTrue(
            "同一课程的不同档位仍是正例",
            ok(api.getDecision(courseSid, courseAdv.offerId, courseAdv.version))
                .items.any { it.kind == "DIFFERENCE" && it.title == "价格" },
        )
    }

    @Test
    fun `满减门槛和减免金额不当作应付_应付原句可作价格依据`() {
        val root = tmp.newFolder("engine-p107-coupon")
        val api = EngineApiImpl(root, { null })
        val store = MaterialStore(root) { true }

        // 反例：仅「满300元减60元」，60 是减免、300 是门槛；60/70/300 都不挂价格依据。
        val negSid = ok(api.createSession("满减反例"))
        val promoQuote = "满300元减60元"
        val negOffers = listOf(60L, 70L, 300L).map { price ->
            val m = store.stageText(negSid, "com.test", "商品 $price\n$promoQuote", "USER_PASTE").materialId
            val g = ok(api.createGroup(negSid, listOf(m), "点券"))
            ok(api.confirmOffer(negSid, g.groupKey, OfferDraft(
                selectedSpec = "点券", title = "点券", deliveryKind = "RECHARGE",
                payableMinor = price * 100, sources = listOf(Anchor(m, null, promoQuote)),
            )))
        }
        val negItems = ok(api.getDecision(negSid, negOffers.last().offerId, negOffers.last().version))
            .items.filter { it.kind == "DIFFERENCE" }
        assertTrue("满减句不能当价格依据：$negItems", negItems.isNotEmpty() && negItems.all { it.anchors.isEmpty() })

        // 正例：同句补上「应付240元」后，只有 240 能挂这句；300 是门槛，仍要标未附依据。
        val posSid = ok(api.createSession("满减正例"))
        val fullQuote = "满300元减60元，应付240元"
        val m240 = store.stageText(posSid, "com.test", "商品 240\n$fullQuote", "USER_PASTE").materialId
        val m300 = store.stageText(posSid, "com.test", "商品 300\n$fullQuote", "USER_PASTE").materialId
        val g240 = ok(api.createGroup(posSid, listOf(m240), "240档"))
        val g300 = ok(api.createGroup(posSid, listOf(m300), "300档"))
        val o240 = ok(api.confirmOffer(posSid, g240.groupKey, OfferDraft(
            selectedSpec = "240档", title = "满减课", deliveryKind = "COURSE",
            payableMinor = 24000, currency = "CNY", comparisonKey = "满减|同款",
            sources = listOf(Anchor(m240, null, fullQuote)),
        )))
        val o300 = ok(api.confirmOffer(posSid, g300.groupKey, OfferDraft(
            selectedSpec = "300档", title = "满减课", deliveryKind = "COURSE",
            payableMinor = 30000, currency = "CNY", comparisonKey = "满减|同款",
            sources = listOf(Anchor(m300, null, fullQuote)),
        )))
        val price240 = ok(api.getDecision(posSid, o240.offerId, o240.version))
            .items.single { it.kind == "DIFFERENCE" && it.title == "价格" }
        assertTrue("240 是实际应付，应挂含应付的原句", price240.anchors.any { it.quote == fullQuote })
        assertTrue(price240.detail.contains("所选：240.00 元；"))

        val price300 = ok(api.getDecision(posSid, o300.offerId, o300.version))
            .items.single { it.kind == "DIFFERENCE" && it.title == "价格" }
        assertTrue(
            "300 是满减门槛，不能挂价格依据：${price300.detail}",
            price300.detail.contains("所选：300.00 元（未附原文依据，可能为手填）"),
        )
    }
}
