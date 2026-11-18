package com.emptor.engine.privacy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 遮盖规则的单元测试：遮住的必须遮住，不该动的字一个都不许动。 */
class RedactorTest {

    @Test
    fun `手机号换成等长方块`() {
        val text = "联系我 13812345678 就行"
        val masked = Redactor.redact(text)
        assertEquals("联系我 ${"█".repeat(11)} 就行", masked)
        assertFalse(Redactor.hasSensitive(masked))
    }

    @Test
    fun `身份证与银行卡都遮`() {
        val masked = Redactor.redact("身份证 110101199003071234，卡号 6222 0212 3456 7890")
        assertFalse(masked.contains("199003071234"))
        assertFalse(masked.contains("6222"))
        assertFalse(Redactor.hasSensitive(masked))
    }

    @Test
    fun `邮箱与座机都遮`() {
        val masked = Redactor.redact("发到 seller@example.com 或打 0755-12345678")
        assertFalse(masked.contains("@"))
        assertFalse(Redactor.hasSensitive(masked))
    }

    @Test
    fun `普通商品文字不动`() {
        val text = "4500包邮的，七天可退，保修剩三个月"
        assertEquals(text, Redactor.redact(text))
        assertFalse(Redactor.hasSensitive(text))
    }

    @Test
    fun `遮完的长度不变 quote 位置还能对上`() {
        val text = "尾号 8888 划走 1234.00"
        assertEquals(text.length, Redactor.redact(text).length)
    }
}