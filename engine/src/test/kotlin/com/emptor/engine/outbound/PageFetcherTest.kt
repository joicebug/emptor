package com.emptor.engine.outbound

import com.emptor.engine.verify.Allowlist
import com.emptor.engine.verify.WebSource
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * ⑥ 抓取的四条硬约束：白名单（含重定向每一跳）、限体积、只收网页、错误不抛。
 *
 * 全部走 [MockWebServer]，不出网；真网络只在 `LiveModelSmokeTest` 那一类用例里碰。
 */
class PageFetcherTest {

    private lateinit var server: MockWebServer
    private lateinit var host: String

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        host = server.url("/").host
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun fetcher(allow: String = host, maxBytes: Long = 512L * 1024) =
        HttpPageFetcher(allowlist = Allowlist.parse(allow), maxBytes = maxBytes)

    @Test
    fun `抓 HTML 会去标签，正文与哈希都留下`() = runBlocking {
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "text/html; charset=utf-8")
                .setBody("<html><body><h1>索尼 A7M3</h1><p>保修 两年</p><script>var x=1</script></body></html>"),
        )

        val page = fetcher().fetch(server.url("/spec").toString())

        assertTrue(page.reason ?: "", page.ok)
        assertEquals(200, page.status)
        assertTrue(page.text!!.contains("保修 两年"))
        assertTrue("脚本内容不该进正文", !page.text!!.contains("var x"))
        assertEquals(64, page.sha256!!.length)
        assertTrue(page.sha256!!.matches(Regex("[0-9a-f]{64}")))
    }

    @Test
    fun `域名不在白名单直接失败，不发请求`() = runBlocking {
        val page = fetcher(allow = "sony.com.cn").fetch(server.url("/x").toString())

        assertTrue(page.reason!!.contains("白名单"))
        assertEquals(0, page.status)
        assertEquals(0, server.requestCount)
        assertEquals(WebSource.FAILED, page.toWebSource().status)
    }

    @Test
    fun `跳转到白名单外的域名会被拦下`() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(302).setHeader("Location", "http://evil.example/steal"),
        )

        val page = fetcher().fetch(server.url("/jump").toString())

        assertTrue(page.reason!!, page.reason!!.contains("白名单"))
        assertTrue(page.finalUrl.contains("evil.example"))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `同域跳转跟到底`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(301).setHeader("Location", "/final"))
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "text/html")
                .setBody("<html><body>最终页</body></html>"),
        )

        val page = fetcher().fetch(server.url("/start").toString())

        assertTrue(page.reason ?: "", page.ok)
        assertTrue(page.text!!.contains("最终页"))
        assertTrue(page.finalUrl.endsWith("/final"))
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `非 2xx 不抛异常，只给失败原因`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(503).setBody("busy"))

        val page = fetcher().fetch(server.url("/down").toString())

        assertEquals(503, page.status)
        assertTrue(page.reason!!.contains("503"))
        assertNull(page.text)
    }

    @Test
    fun `页面超过上限不抓正文`() = runBlocking {
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "text/html")
                .setBody("x".repeat(4096)),
        )

        val page = fetcher(maxBytes = 1024).fetch(server.url("/big").toString())

        assertTrue(page.reason!!, page.reason!!.contains("页面过大"))
        assertNull(page.text)
    }

    @Test
    fun `PDF 之类的不是网页正文，拒收`() = runBlocking {
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "application/pdf")
                .setBody("%PDF-1.7"),
        )

        val page = fetcher().fetch(server.url("/manual.pdf").toString())

        assertTrue(page.reason!!, page.reason!!.contains("不是网页正文"))
    }

    @Test
    fun `纯文本原样保留`() = runBlocking {
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "text/plain; charset=utf-8")
                .setBody("包邮。\n保修两年。"),
        )

        val page = fetcher().fetch(server.url("/readme.txt").toString())

        assertEquals("包邮。\n保修两年。", page.text)
        assertEquals(WebSource.OK, page.toWebSource().status)
    }

    @Test
    fun `空页面记为 EMPTY 而不是 OK`() = runBlocking {
        server.enqueue(MockResponse().setHeader("Content-Type", "text/html").setBody("<html><body> </body></html>"))

        val page = fetcher().fetch(server.url("/empty").toString())

        assertTrue(page.ok)
        assertNull(page.text)
        assertEquals(WebSource.EMPTY, page.toWebSource().status)
        assertNotNull(page.sha256)
    }

    @Test
    fun `坏网址不抛异常`() = runBlocking {
        val page = fetcher().fetch("not a url")

        assertTrue(page.reason!!.contains("合法网址"))
    }
}