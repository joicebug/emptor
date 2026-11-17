package com.emptor.engine.outbound

import com.emptor.engine.verify.Allowlist
import com.emptor.engine.verify.WebSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * 抓到的页面。`text` 是可读正文（HTML 已去标签），`sha256` 是**原始字节**的哈希。
 *
 * 两者的关系要在快照里说清楚：`quote` 校验拿的是 `text`，署名的是 `sha256`——
 * 同一份字节解出来的正文必须一致，所以哈希算在解之前的原始字节上。
 */
data class FetchedPage(
    val url: String,
    val finalUrl: String,
    val status: Int,
    val text: String? = null,
    val sha256: String? = null,
    val rawBytes: Int = 0,
    val fetchedAt: Long = 0,
    val reason: String? = null,
) {

    val ok: Boolean get() = reason == null

    fun toWebSource(): WebSource = WebSource(
        url = url,
        fetchedAt = fetchedAt,
        snapshotSha256 = sha256,
        status = when {
            !ok -> WebSource.FAILED
            text.isNullOrBlank() -> WebSource.EMPTY
            else -> WebSource.OK
        },
        text = text,
    )
}

/**
 * 抓外部网页正文（⑥ 出站）。
 *
 * 只做一件事：把白名单里的一页变成 [WebSource]。**不判断内容对不对**——那是 ④ [com.emptor.engine.verify.Verifier]
 * 的事；这里只保证「抓到的是这份字节、能回原文」。
 */
fun interface PageFetcher {
    suspend fun fetch(url: String): FetchedPage
}

/**
 * 真实现：OkHttp 抓、Jsoup 去标签。
 *
 * 四条硬约束（都写进 P27）：
 * 1. **只走白名单**：每一跳（含重定向）都查 [allowlist]，防止白名单站点被跳转当成跳板；
 * 2. **限体积**：超过 [maxBytes] 直接失败，不抓「一份 8 MB 的官网 PDF」；
 * 3. **只收网页**：`text/html` 与 `text/plain` 之外一律失败（PDF/图片在 ④ 没法回原文）；
 * 4. **不吞异常**：网络错、超时、坏 URL 都变成 `reason` 交给上层，不抛给 A。
 */
class HttpPageFetcher(
    private val allowlist: Allowlist,
    private val client: OkHttpClient = defaultClient(),
    private val maxBytes: Long = 512L * 1024,
    private val maxHops: Int = 3,
    private val clock: () -> Long = System::currentTimeMillis,
) : PageFetcher {

    override suspend fun fetch(url: String): FetchedPage = withContext(Dispatchers.IO) { fetchBlocking(url) }

    private fun fetchBlocking(url: String): FetchedPage {
        val now = clock()
        var current = url.toHttpUrlOrNull()
            ?: return failed(url, url, 0, "不是合法网址", now)
        var hops = 0
        var response: okhttp3.Response
        val request = Request.Builder().url(current).header("User-Agent", USER_AGENT).build()
        while (true) {
            if (current.scheme != "http" && current.scheme != "https") {
                return failed(url, current.toString(), 0, "只支持 http/https", now)
            }
            if (!allowlist.allows(current.host)) {
                return failed(url, current.toString(), 0, "域名不在白名单：${current.host}", now)
            }
            val call = client.newCall(request.newBuilder().url(current).build())
            response = try {
                call.execute()
            } catch (e: Exception) {
                return failed(url, current.toString(), 0, "网络错误：${e.message ?: e::class.simpleName}", now)
            }
            val code = response.code
            if (code in 300..399 && hops < maxHops) {
                val location = response.header("Location")
                response.close()
                if (location.isNullOrBlank()) {
                    return failed(url, current.toString(), code, "重定向没有 Location", now)
                }
                current = current.resolve(location)
                    ?: return failed(url, current.toString(), code, "重定向地址不可解析", now)
                hops++
                continue
            }
            break
        }

        response.use { r ->
            if (r.code !in 200..299) {
                return failed(url, r.request.url.toString(), r.code, "HTTP ${r.code}", now)
            }
            val body = r.body ?: return failed(url, r.request.url.toString(), r.code, "响应没有正文", now)
            val type = body.contentType()
            val mime = type?.type?.lowercase() + "/" + type?.subtype?.lowercase()
            if (mime !in ALLOWED_MIMES) {
                return failed(url, r.request.url.toString(), r.code, "不是网页正文（$mime）", now)
            }
            if (body.contentLength() > maxBytes) {
                return failed(url, r.request.url.toString(), r.code, "页面过大（${body.contentLength()} 字节）", now)
            }
            val bytes = try {
                body.bytes()
            } catch (e: Exception) {
                return failed(url, r.request.url.toString(), r.code, "读取正文失败：${e.message}", now)
            }
            if (bytes.size > maxBytes) {
                return failed(url, r.request.url.toString(), r.code, "页面过大（${bytes.size} 字节）", now)
            }
            val charset = type?.charset(Charsets.UTF_8) ?: Charsets.UTF_8
            val raw = String(bytes, charset)
            val text = if (mime == "text/html" || mime == "application/xhtml+xml") {
                runCatching { Jsoup.parse(raw, r.request.url.toString()).body()?.text() }.getOrNull()
            } else {
                raw
            }?.trim()
            return FetchedPage(
                url = url,
                finalUrl = r.request.url.toString(),
                status = r.code,
                text = text?.takeIf { it.isNotBlank() },
                sha256 = sha256(bytes),
                rawBytes = bytes.size,
                fetchedAt = now,
            )
        }
    }

    private fun failed(url: String, finalUrl: String, status: Int, reason: String, at: Long) =
        FetchedPage(url = url, finalUrl = finalUrl, status = status, fetchedAt = at, reason = reason)

    companion object {

        /** 只收这两类：其余正文没法「回原文」。 */
        val ALLOWED_MIMES = setOf("text/html", "text/plain", "application/xhtml+xml")

        private const val USER_AGENT = "Emptor/0.1 (buy-before-check; +https://github.com/joicebug/emptor)"

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(25, TimeUnit.SECONDS)
            .followRedirects(false) // 每一跳自己查白名单，见类注释
            .followSslRedirects(false)
            .build()

        fun sha256(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }
}