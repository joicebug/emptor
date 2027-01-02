package com.emptor.app

import com.emptor.app.ui.products.*
import com.emptor.engine.api.AiComparedProduct
import com.emptor.engine.api.AiSpecEntry
import com.emptor.engine.api.Anchor
import com.emptor.engine.api.StructuredCompareSnapshot
import org.junit.Assert.*
import org.junit.Test

class ParameterLinkTest {
    @Test fun conversationSharesFocusAndKeepsQuestionsTemporary() {
        val initial = initialInterests("我想买电脑，我关注重量和内存，必须有显卡")
        assertTrue(initial.keys.containsAll(listOf("重量","内存","价格","显卡")))
        assertEquals(setOf("显卡"),initial.required)
        val catalog = initial.keys + "屏幕"
        assertEquals(initial,initial.fromMessage("屏幕怎么样？",catalog))
        val changed = initial.fromMessage("取消关注显卡，想看屏幕",catalog)
        assertTrue("屏幕" in changed.keys)
        assertFalse("显卡" in changed.keys)
        assertTrue(changed.required.isEmpty())
    }

    @Test fun reloadingOneGroupCannotFillAnotherGroupsMissingValue() {
        val a = Anchor("a",null,"RTX 4060")
        val b = Anchor("b",null,"RTX 4050")
        val first = ParameterProduct("one","甲",mapOf("显卡" to a),fromAi = true)
        val second = ParameterProduct("two","乙",emptyMap(),fromAi = true)
        val focus = Interests().requireKey("显卡")
        val data = ParameterData(listOf(first,second))
        assertEquals(listOf("乙 · 显卡 待核实"),data.missing(focus))
        assertEquals(listOf(a),first.sources("显卡"))
        val revised = data.copy(products=listOf(first,second.copy(values = mapOf("显卡" to b))))
        assertTrue(revised.missing(focus).isEmpty())
        assertEquals(listOf(b),revised.products.last().sources("显卡"))
        assertTrue(first.sources("显卡功耗").isEmpty())
    }

    @Test fun aiSnapshotMapsVerifiedSpecsAndNeverRegexScrapesRawNoise() {
        val snap = StructuredCompareSnapshot(
            sessionId = "s_1",
            materialFingerprint = "fp",
            totalMaterials = 5,
            ignoredNoiseCount = 3,
            dimensions = listOf("重量", "内存"),
            products = listOf(
                AiComparedProduct(
                    productId = "ai_prod_1",
                    name = "ThinkBook 14+",
                    priceYuan = 4999.0,
                    priceLabel = "¥4999",
                    priceMaterialId = "mt_0001",
                    specs = mapOf(
                        "重量" to AiSpecEntry("1.3kg", "CAPTURED", "mt_0001", "净重约 1.3 kg"),
                        "内存" to AiSpecEntry(null, "MISSING", null, null),
                    ),
                    materialIds = listOf("mt_0001"),
                ),
            ),
        )
        val data = snapshotToParameterData(snap, null, "轻薄本")
        val prod = data.products.single()
        assertEquals("1.3kg", prod.sources("重量").single().quote)
        assertEquals("mt_0001", prod.sources("重量").single().materialId)
        assertTrue(prod.sources("内存").isEmpty())
        // 即使传入杂乱原始 lines，sources() 也绝不做关键词硬抠
        val noisy = prod.copy(lines = listOf(Anchor("mt_9", null, "【二手95成新】16GB 内存 价格暴涨")))
        assertTrue(noisy.sources("内存").isEmpty())
    }

    @Test fun mergesArbitraryCategoryIntentConditionsIntoFocusPills() {
        val base = Interests()
        val updated = base.mergeIntentConditions(listOf("防蛀", "抗敏感", "含氟", "预算50元以内"))
        assertTrue(updated.initialized)
        assertTrue(updated.keys.containsAll(listOf("防蛀", "抗敏感", "含氟")))
        assertTrue(updated.required.containsAll(listOf("防蛀", "抗敏感", "含氟")))
        // 纯预算短语由滑块承接，不重复堆进关注项胶囊
        assertFalse(updated.keys.contains("预算50元以内"))
    }

    @Test fun mapsAmbiguousSpecsWithRiskNoteAndBox() {
        val snap = StructuredCompareSnapshot(
            sessionId = "ses_20270103_chair",
            materialFingerprint = "fp_chair",
            dimensions = listOf("气压杆", "面料/坐垫"),
            products = listOf(
                AiComparedProduct(
                    productId = "ai_prod_1",
                    name = "轻舟工学椅",
                    priceYuan = 278.0,
                    priceLabel = "¥278",
                    priceMaterialId = "mt_0001",
                    specs = mapOf(
                        "气压杆" to AiSpecEntry(
                            value = "加厚防爆气压杆",
                            status = "AMBIGUOUS",
                            materialId = "mt_0001",
                            quote = "升级加厚防爆气压杆",
                            box = listOf(60.0, 500.0, 520.0, 560.0),
                            riskNote = "未注明SGS等级，建议核实钢印",
                        ),
                    ),
                    materialIds = listOf("mt_0001"),
                ),
            ),
        )
        val prod = snapshotToParameterData(snap, null, "人体工学椅").products.single()
        assertEquals("AMBIGUOUS", prod.specStatuses["气压杆"])
        assertEquals("未注明SGS等级，建议核实钢印", prod.specRiskNotes["气压杆"])
        assertEquals(listOf(60.0, 500.0, 520.0, 560.0), prod.sources("气压杆").single().box)
        assertEquals("加厚防爆气压杆", prod.sources("气压杆").single().quote)
    }
}
