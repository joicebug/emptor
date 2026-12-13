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
 *
 * 两级口径（2026-12-14 review 后）：结构/出处错进 `errors`；长度与空 UNVERIFIABLE 只进 `notices`。
 */
class PrecautionValidatorTest {

    private val validator = PrecautionValidator()
    private val session = "ses_20261214_a1"

    private fun dim(id: String, name: String = "成分含量", source: PrecautionSource = PrecautionSource("COMMON")) =
        PrecautionDimension(dimId = id, name = name, why = "补剂先看有效成分", ask = "每份含多少？", source = source)

    private fun dims() = listOf(dim("sd_0001"), dim("sd_0002", "保质期"), dim("sd_0003", "储存条件"))

    private fun absent(id: String) = PrecautionCheck(dimId = id, status = "ABSENT", issue = "材料没写")

    private fun group(
        key: String = "g_0001",
        checks: List<PrecautionCheck> = dims().map { absent(it.dimId) },
        extras: List<PrecautionExtraCheck> = emptyList(),
    ) = PrecautionGroup(
        groupKey = key,
        product = PrecautionProduct("FoYes 锌镁肌酸粉 180g"),
        checks = checks,
        extraChecks = extras,
    )

    private fun precaution(
        groups: List<PrecautionGroup> = listOf(group()),
        dimensions: List<PrecautionDimension> = dims(),
    ) = Precaution(sessionId = session, sessionDimensions = dimensions, groups = groups)

    private fun validate(
        p: Precaution = precaution(),
        known: Set<String> = setOf("g_0001"),
        quotes: Map<String, List<String>> = mapOf("mt_0001" to listOf("肌酸 180g", "免运费")),
        kinds: Map<String, String> = mapOf("mt_0001" to "IMAGE"),
    ): PrecautionValidator.Report = validator.validate(p, known, { id -> quotes[id].orEmpty() }, { id -> kinds[id] })

    private fun withFirst(check: PrecautionCheck) =
        precaution(listOf(group(checks = listOf(check) + dims().drop(1).map { absent(it.dimId) })))

    // ---- 通过 ----

    @Test
    fun `结构完整时通过`() {
        val r = validate()
        assertEquals(emptyList<String>(), r.errors)
        assertEquals(emptyList<String>(), r.notices)
    }

    @Test
    fun `PRESENT 引文命中且坐标合法时通过`() {
        val ok = PrecautionCheck(
            dimId = "sd_0001",
            status = "PRESENT",
            materialId = "mt_0001",
            quote = "肌酸 180g",
            box = listOf(10.0, 20.0, 40.0, 30.0),
        )
        assertTrue(validate(withFirst(ok)).ok)
    }

    // ---- errors：组与覆盖 ----

    @Test
    fun `模型编的 group_key 被拒`() {
        assertTrue(validate(precaution(listOf(group(key = "g_9999")))).errors.any { it.contains("未知 group_key") })
    }

    @Test
    fun `少一条 check 就报缺项`() {
        val r = validate(precaution(listOf(group(checks = listOf(absent("sd_0001"), absent("sd_0002"))))))
        assertTrue(r.errors.any { it.contains("缺少") && it.contains("sd_0003") })
    }

    @Test
    fun `groups 为空或超过 8 个都报错`() {
        assertTrue(validate(precaution(groups = emptyList())).errors.any { it.contains("groups 为空") })
        val many = (1..9).map { group(key = "g_%04d".format(it)) }
        assertTrue(
            validate(precaution(groups = many), known = (1..9).map { "g_%04d".format(it) }.toSet())
                .errors.any { it.contains("超过 8 个") },
        )
    }

    @Test
    fun `dim_id 重复与参数重名都报错`() {
        val dupId = listOf(dim("sd_0001"), dim("sd_0001"), dim("sd_0003", "储存"))
        assertTrue(validate(precaution(dimensions = dupId)).errors.any { it.contains("dim_id 有重复") })

        val dupName = listOf(dim("sd_0001", "成分"), dim("sd_0002", "成分"), dim("sd_0003", "储存"))
        assertTrue(validate(precaution(dimensions = dupName)).errors.any { it.contains("重名") })
    }

    // ---- errors：出处 ----

    @Test
    fun `ABSENT 带出处被拒`() {
        val bad = PrecautionCheck(dimId = "sd_0001", status = "ABSENT", materialId = "mt_0001", quote = "肌酸 180g")
        assertTrue(validate(withFirst(bad)).errors.any { it.contains("ABSENT 不许带") })
    }

    @Test
    fun `PRESENT 的引文落不回原文被拒`() {
        val bad = PrecautionCheck(
            dimId = "sd_0001", status = "PRESENT", materialId = "mt_0001",
            quote = "官方宣称每份 5g", box = null,
        )
        assertTrue(validate(withFirst(bad)).errors.any { it.contains("找不到") })
    }

    @Test
    fun `PRESENT 缺 material_id 或 quote 被拒`() {
        val bad = PrecautionCheck(dimId = "sd_0001", status = "PRESENT", materialId = "mt_0001", quote = null)
        assertTrue(validate(withFirst(bad)).errors.any { it.contains("必须带 material_id 与 quote") })
    }

    @Test
    fun `box 越界、元素数不对、面积为零都被拒`() {
        fun present(box: List<Double>) = PrecautionCheck(
            dimId = "sd_0001", status = "PRESENT", materialId = "mt_0001", quote = "肌酸 180g", box = box,
        )
        assertTrue(validate(withFirst(present(listOf(10.0, 20.0, 120.0, 30.0)))).errors.any { it.contains("超出 0–100") })
        assertTrue(validate(withFirst(present(listOf(10.0, 20.0, 30.0)))).errors.any { it.contains("必须是 4 个数") })
        assertTrue(validate(withFirst(present(listOf(10.0, 20.0, 10.0, 30.0)))).errors.any { it.contains("面积") })
    }

    @Test
    fun `TEXT 材料带坐标被拒`() {
        val bad = PrecautionCheck(
            dimId = "sd_0001", status = "PRESENT", materialId = "mt_0001",
            quote = "肌酸 180g", box = listOf(10.0, 20.0, 30.0, 40.0),
        )
        assertTrue(validate(withFirst(bad), kinds = mapOf("mt_0001" to "TEXT")).errors.any { it.contains("TEXT 材料") })
    }

    // ---- notices：长度与 UNVERIFIABLE 不判错 ----

    @Test
    fun `name 超 10 字但未过 schema 上限只记提示`() {
        val longName = listOf(dim("sd_0001", "这一条名字超过十个字了"), dim("sd_0002", "保质期"), dim("sd_0003", "储存"))
        val r = validate(precaution(dimensions = longName))
        assertEquals(emptyList<String>(), r.errors)
        assertTrue(r.notices.any { it.contains("超过 10 字") })
    }

    @Test
    fun `name 超过 schema 上限才是错误、空 name 也报错`() {
        val tooLong = "超".repeat(31) // schema 上限 30
        assertTrue(validate(precaution(dimensions = listOf(dim("sd_0001", tooLong), dim("sd_0002", "b"), dim("sd_0003", "c"))))
            .errors.any { it.contains("schema 上限") })

        val blank = listOf(dim("sd_0001", ""), dim("sd_0002", "b"), dim("sd_0003", "c"))
        assertTrue(validate(precaution(dimensions = blank)).errors.any { it.contains("name 为空") })
    }

    @Test
    fun `UNVERIFIABLE 没写原因只记提示`() {
        val vague = PrecautionCheck(dimId = "sd_0001", status = "UNVERIFIABLE")
        val r = validate(withFirst(vague))
        assertEquals(emptyList<String>(), r.errors)
        assertTrue(r.notices.any { it.contains("UNVERIFIABLE 没写原因") })
    }

    // ---- errors：来源与门槛 ----

    @Test
    fun `SEARCHED 缺 url 与 quote、UNVERIFIED 缺 url 都报错`() {
        val badSearched = PrecautionSource(kind = "SEARCHED", tier = "THIRD_PARTY")
        val r1 = validate(precaution(dimensions = listOf(dim("sd_0001", "成分", badSearched), dim("sd_0002", "b"), dim("sd_0003", "c"))))
        assertTrue(r1.errors.any { it.contains("SEARCHED 必须有 url") })
        assertTrue(r1.errors.any { it.contains("SEARCHED 必须有 quote") })

        val badUnverified = PrecautionSource(kind = "UNVERIFIED")
        val r2 = validate(precaution(dimensions = listOf(dim("sd_0001", "成分", badUnverified), dim("sd_0002", "b"), dim("sd_0003", "c"))))
        assertTrue(r2.errors.any { it.contains("UNVERIFIED 必须有 url") })
    }

    @Test
    fun `requirement 缺 metric 或判了 MEETS 没实际值都报错`() {
        val noMetric = PrecautionRequirement(metric = "", requiredValue = "12 个月", verdict = "UNKNOWN")
        assertTrue(validate(withFirst(PrecautionCheck("sd_0001", "ABSENT", issue = "没写", requirement = noMetric)))
            .errors.any { it.contains("metric / required_value") })

        val meetsWithoutActual = PrecautionRequirement(metric = "续航", requiredValue = "12 个月", verdict = "MEETS")
        assertTrue(validate(withFirst(PrecautionCheck("sd_0001", "ABSENT", issue = "没写", requirement = meetsWithoutActual)))
            .errors.any { it.contains("actual_num") })
    }

    // ---- errors：额外项 ----

    @Test
    fun `extra_check 超过两条或与会话级维度重名都报错`() {
        fun extra(name: String) = PrecautionExtraCheck(name = name, status = "ABSENT", issue = "没写", source = PrecautionSource("COMMON"))

        assertTrue(validate(precaution(listOf(group(extras = (1..3).map { extra("额外$it") }))))
            .errors.any { it.contains("最多 2 条") })
        assertTrue(validate(precaution(listOf(group(extras = listOf(extra("成分含量"))))))
            .errors.any { it.contains("与会话级维度重名") })
    }
}
