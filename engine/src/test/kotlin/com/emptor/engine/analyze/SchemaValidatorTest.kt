package com.emptor.engine.analyze

import com.emptor.engine.view.Fixtures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 校验器只认 `contracts/schemas/points.schema.json` 这一份真 schema：
 * 用例里的「合法」直接取 golden，「非法」是 golden 上做一次最小变形——
 * 这样 schema 改了、golden 改了，这里的期望跟着一起变，不会维护第二份真相。
 */
class SchemaValidatorTest {

    private val schema: String =
        File(Fixtures.repoRoot, "contracts/schemas/points.schema.json").readText(Charsets.UTF_8)

    private fun golden(materialId: String): String =
        File(Fixtures.repoRoot, "contracts/fixtures/used-camera/points/$materialId.points.json")
            .readText(Charsets.UTF_8)

    @Test
    fun `三份 golden 全部通过`() {
        for (id in listOf("mt_0001", "mt_0002", "mt_0003")) {
            assertEquals("$id 应当通过", emptyList<String>(), SchemaValidator.validate(golden(id), schema))
        }
    }

    @Test
    fun `缺必填字段被拒`() {
        val broken = golden("mt_0003").replace("\"unreadable\": []", "")
        assertRejected(broken, "unreadable")
    }

    @Test
    fun `多出字段被拒`() {
        val broken = golden("mt_0003").replaceFirst(
            "\"dim\": \"COND\"",
            "\"dim\": \"COND\", \"point_id\": \"p1\"",
        )
        assertRejected(broken, "point_id")
    }

    @Test
    fun `material_id 不符合 mt_四位被拒`() {
        val broken = golden("mt_0003").replace("\"mt_0003\"", "\"mt_12\"")
        assertRejected(broken, "不匹配")
    }

    @Test
    fun `维度不在枚举内被拒`() {
        val broken = golden("mt_0003").replaceFirst("\"dim\": \"COND\"", "\"dim\": \"PRICE\"")
        assertRejected(broken, "不在枚举")
    }

    @Test
    fun `MISSING 却带了 quote 被拒`() {
        val broken = """
            {"schema_version":"1.0","material_id":"mt_0003","page_kind":"CHAT",
             "points":[{"dim":"WHO","state":"MISSING","value_raw":null,"quote":"二手","box":null}],
             "unreadable":[]}
        """.trimIndent()
        // if/then：MISSING 要求 quote 为 null，这里非空，应被拒
        assertRejected(broken, "null")
    }

    @Test
    fun `VALUE 却没有 quote 被拒`() {
        val broken = """
            {"schema_version":"1.0","material_id":"mt_0003","page_kind":"CHAT",
             "points":[{"dim":"COND","state":"VALUE","value_raw":"包邮","quote":null,"box":null}],
             "unreadable":[]}
        """.trimIndent()
        assertRejected(broken, "quote")
    }

    @Test
    fun `box 只有三个数被拒`() {
        val broken = golden("mt_0003").replaceFirst("\"box\": null", "\"box\": [1.0, 2.0, 3.0]")
        assertRejected(broken, "至少")
    }

    @Test
    fun `box 超出百分比范围被拒`() {
        val broken = golden("mt_0003").replaceFirst("\"box\": null", "\"box\": [1.0, 2.0, 3.0, 120.0]")
        assertRejected(broken, "应 ≤ 100")
    }

    @Test
    fun `不是合法 JSON 直接报错而不是抛异常`() {
        val errors = SchemaValidator.validate("{不是 json", schema)
        assertTrue(errors.single().contains("不是合法 JSON"))
    }

    private fun assertRejected(broken: String, expectedFragment: String) {
        val errors = SchemaValidator.validate(broken, schema)
        assertTrue("应当被拒，实际通过：$broken", errors.isNotEmpty())
        assertTrue(
            "错误里应提到 $expectedFragment，实际：$errors",
            errors.any { it.contains(expectedFragment, ignoreCase = true) },
        )
    }
}