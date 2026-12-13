package com.emptor.engine.precaution

import com.emptor.engine.api.Precaution
import com.emptor.engine.api.PrecautionCheck
import com.emptor.engine.api.PrecautionDimension
import com.emptor.engine.api.PrecautionExtraCheck
import com.emptor.engine.api.PrecautionGroup
import com.emptor.engine.api.PrecautionProduct
import com.emptor.engine.api.PrecautionRequirement
import com.emptor.engine.api.PrecautionSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 判官的行为用「造出来的 Precaution」直接压，不经过模型与磁盘：
 * 它要防的正是「结构看着对、但组是编的 / 引文是编的 / 缺项被藏起来」。
 */
class PrecautionValidatorTest {

    private val validator = PrecautionValidator()
    private val session = "ses_20261214_a1"

    private fun dim(id: String, name: String = "成分含量") = PrecautionDimension(
        dimId = id,
        name = name,
        why = "补剂先看有效成分",
        ask = "每份含多少？",
        source = PrecautionSource(kind = "COMMON"),
    )

    private fun dims() = listOf(dim("sd_0001"), dim("sd_0002", "保质期"), dim("sd_0003", "储存条件"))

    private fun check(dimId: String, status: String = "ABSENT") = PrecautionCheck(
        dimId = dimId,
        status = status,
        issue = if (status == "ABSENT") "材料没写" else null,
    )

    private fun group(
        key: String = "g_0001",
        checks: List<PrecautionCheck> = dims().map { check(it.dimId) },
        extras: List<PrecautionExtraCheck> = emptyList(),
    ) = PrecautionGroup(
        groupKey = key,
        product = PrecautionProduct("FoYes 锌镁肌酸粉 180g"),
        checks = checks,
        extraChecks = extras,
    )

    private fun precaution(groups: List<PrecautionGroup> = listOf(group())) = Precaution(
        sessionId = session,
        sessionDimensions = dims(),
        groups = groups,
    )

    private fun validate(
        p: Precaution = precaution(),
        known: Set<String> = setOf("g_0001"),
        quotes: Map<String, List<String>> = mapOf("mt_0001" to listOf("肌酸 180g", "免运费")),
        kinds: Map<String, String> = mapOf("mt_0001" to "IMAGE"),
    ): List<String> = validator.validate(
        p,
        known,
        { id -> quotes[id].orEmpty() },
        { id -> kinds[id] },
    )

    @Test
    fun `结构完整时通过`() {
        assertEquals(emptyList<String>(), validate())
    }

    @Test
    fun `模型编的 group_key 被拒`() {
        val errors = validate(precaution(listOf(group(key = "g_9999"))))
        assertTrue(errors.any { it.contains("未知 group_key") })
    }

    @Test
    fun `少一条 check 就报缺项`() {
        val errors = validate(precaution(listOf(group(checks = listOf(check("sd_0001"), check("sd_0002"))))))
        assertTrue(errors.any { it.contains("缺少") && it.contains("sd_0003") })
    }

    @Test
    fun `ABSENT 带出处被拒`() {
        val bad = PrecautionCheck(dimId = "sd_0001", status = "ABSENT", materialId = "mt_0001", quote = "肌酸 180g")
        val errors = validate(precaution(listOf(group(checks = listOf(bad) + dims().drop(1).map { check(it.dimId) }))))
        assertTrue(errors.any { it.contains("ABSENT 不许带") })
    }

    @Test
    fun `PRESENT 的引文落不回原文被拒`() {
        val bad = PrecautionCheck(
            dimId = "sd_0001",
            status = "PRESENT",
            materialId = "mt_0001",
            quote = "官方宣称每份 5g",
            box = null,
        )
        val errors = validate(precaution(listOf(group(checks = listOf(bad) + dims().drop(1).map { check(it.dimId) }))))
        assertTrue(errors.any { it.contains("找不到") })
    }

    @Test
    fun `box 越界被拒`() {
        val bad = PrecautionCheck(
            dimId = "sd_0001",
            status = "PRESENT",
            materialId = "mt_0001",
            quote = "肌酸 180g",
            box = listOf(10.0, 20.0, 120.0, 30.0),
        )
        val errors = validate(precaution(listOf(group(checks = listOf(bad) + dims().drop(1).map { check(it.dimId) }))))
        assertTrue(errors.any { it.contains("超出 0–100") })
    }

    @Test
    fun `TEXT 材料带坐标被拒`() {
        val bad = PrecautionCheck(
            dimId = "sd_0001",
            status = "PRESENT",
            materialId = "mt_0001",
            quote = "肌酸 180g",
            box = listOf(10.0, 20.0, 30.0, 40.0),
        )
        val errors = validate(
            precaution(listOf(group(checks = listOf(bad) + dims().drop(1).map { check(it.dimId) }))),
            kinds = mapOf("mt_0001" to "TEXT"),
        )
        assertTrue(errors.any { it.contains("TEXT 材料的 box 必须为 null") })
    }

    @Test
    fun `维度名超过 10 字被拒`() {
        val long = listOf(dim("sd_0001", "这一条维度名字实在是太长了超过十个字"), dim("sd_0002", "保质期"), dim("sd_0003", "储存条件"))
        val p = Precaution(sessionId = session, sessionDimensions = long, groups = listOf(group()))
        assertTrue(validate(p).any { it.contains("name 超过 10 字") })
    }

    @Test
    fun `SEARCHED 缺 url 与 quote 被拒`() {
        val badSource = PrecautionSource(kind = "SEARCHED", tier = "THIRD_PARTY")
        val dimsWithBad = listOf(
            PrecautionDimension("sd_0001", "成分", "why", null, badSource),
            dim("sd_0002", "保质期"),
            dim("sd_0003", "储存条件"),
        )
        val p = Precaution(sessionId = session, sessionDimensions = dimsWithBad, groups = listOf(group()))
        val errors = validate(p)
        assertTrue(errors.any { it.contains("SEARCHED 必须有 url") })
        assertTrue(errors.any { it.contains("SEARCHED 必须有 quote") })
    }

    @Test
    fun `每组最多两条 extra_check`() {
        val extras = (1..3).map {
            PrecautionExtraCheck(
                name = "额外$it",
                status = "ABSENT",
                issue = "没写",
                source = PrecautionSource(kind = "COMMON"),
            )
        }
        assertTrue(validate(precaution(listOf(group(extras = extras)))).any { it.contains("最多 2 条") })
    }

    @Test
    fun `requirement 判了 MEETS 却没给实际值是错的`() {
        val withReq = PrecautionCheck(
            dimId = "sd_0001",
            status = "ABSENT",
            issue = "没写",
            requirement = PrecautionRequirement(
                metric = "标称续航",
                requiredValue = "12 个月",
                verdict = "MEETS",
            ),
        )
        val errors = validate(precaution(listOf(group(checks = listOf(withReq) + dims().drop(1).map { check(it.dimId) }))))
        assertTrue(errors.any { it.contains("actual_num") })
    }
}
