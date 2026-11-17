package com.emptor.engine.verify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AllowlistTest {

    @Test
    fun `注释与空行被忽略 主机名转小写`() {
        val list = Allowlist.parse(
            """
            # 品牌官网
            Sony.COM.CN
            rule.tmall.com   # 行尾注释也算注释
            """.trimIndent(),
        )
        assertTrue(list.allows("sony.com.cn"))
        assertTrue(list.allows("rule.tmall.com"))
        assertFalse(list.allows("taobao.com"))
    }

    @Test
    fun `条目覆盖子域名但不覆盖伪装后缀`() {
        val list = Allowlist.parse("sony.com.cn")
        assertTrue(list.allows("www.sony.com.cn"))
        assertTrue(list.allows("api.www.sony.com.cn"))
        assertFalse(list.allows("sony.com.cn.evil.com"))
        assertFalse(list.allows("notsony.com.cn"))
    }

    @Test
    fun `空表表示不限制 只在单测里用`() {
        assertTrue(Allowlist.ALLOW_ALL.isEmpty)
        assertTrue(Allowlist.ALLOW_ALL.allows("anything.example"))
    }

    @Test
    fun `从仓库的 tools allowlist txt 能读出来`() {
        val list = Allowlist.load(File(com.emptor.engine.view.Fixtures.repoRoot, "tools/allowlist.txt"))
        assertEquals(false, list.isEmpty)
        assertTrue(list.allows("www.sony.com.cn"))
        assertTrue(list.allows("rule.tmall.com"))
        assertFalse(list.allows("weibo.com"))
    }
}