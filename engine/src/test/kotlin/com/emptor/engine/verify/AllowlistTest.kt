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

    @Test
    fun `每条都是合法主机名 不会粘成一行`() {
        // P32：末行少一个换行，`samr.gov.cn` 和 `ccca.org.cn` 粘成了 `samr.gov.cnccca.org.cn`
        val file = File(com.emptor.engine.view.Fixtures.repoRoot, "tools/allowlist.txt")
        val list = Allowlist.load(file)
        val bad = list.entries.filterNot { it.matches(Regex("""[a-z0-9]([a-z0-9-]*[a-z0-9])?(\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+""")) }
        assertEquals("白名单里有不合法的条目：$bad", emptyList<String>(), bad)
        assertEquals(false, list.isEmpty)
    }

    @Test
    fun `官方查询的三家都在白名单里`() {
        // 12315 / 市场监管总局 / 消协——④ 抓官方页面的三条线，缺一条就等于少一条证据来源
        val list = Allowlist.load(File(com.emptor.engine.view.Fixtures.repoRoot, "tools/allowlist.txt"))
        listOf("www.12315.cn", "samr.gov.cn", "www.samr.gov.cn", "ccca.org.cn").forEach {
            assertTrue("$it 不在白名单里", list.allows(it))
        }
    }

    @Test
    fun `白名单没打包进来时一律拒 不是一律放行`() {
        // P38：漏打包成 assets 时，`load` 曾经静默退化成 ALLOW_ALL，等于把请求发给任意站点
        val missing = Allowlist.load(File(com.emptor.engine.view.Fixtures.repoRoot, "tools/不存在.txt"))
        assertTrue(missing.isEmpty)
        assertFalse(missing.allows("weibo.com"))
        assertFalse(Allowlist.parseOrDeny("").allows("weibo.com"))
        assertTrue(Allowlist.parseOrDeny(" ").isEmpty)
    }
}