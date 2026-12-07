package com.emptor.engine.verify

import com.emptor.engine.view.Fixtures
import com.emptor.engine.view.ViewDoc
import com.emptor.engine.view.ViewItem
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ④ 的判官：拿 golden findings 当「应当全过」的底稿，再逐条构造「应当被丢」的候选。
 *
 * 原则：引用对不上不再整条吞掉（2026-12-07 L 类），而是降级成未核实线索；
 * 结构不合规仍然整条丢弃——那种候选连「值不值得让用户看」都谈不上。
 */
class VerifierTest {

    private val verifier = Verifier(
        allowlist = Allowlist.parse("sony.com.cn\nrule.tmall.com"),
        bannedWords = listOf("假货", "售假", "司法效力", "不可篡改"),
    )

    private val sessionId = "ses_20261111_a1"

    private val views: Map<String, ViewDoc> by lazy {
        listOf("mt_0001", "mt_0002", "mt_0003").associateWith { viewOf(it) }
    }

    // ── golden 全过 ──────────────────────────────────────────────

    @Test
    fun `golden 的四条发现全部通过校验`() {
        val candidates = goldenCandidates()
        val result = verifier.verify(sessionId, candidates, views, emptyList())

        assertEquals(candidates.size, result.kept)
        assertTrue(result.rejections.toString(), result.rejections.isEmpty())
        assertEquals(listOf("fd_0001", "fd_0002", "fd_0003", "fd_0004"), result.findings.map { it.findingId })
    }

    @Test
    fun `id 从给定序号起递增 版本号原样带上`() {
        val result = verifier.verify(sessionId, goldenCandidates(), views, emptyList(), startSeq = 7, version = 3)
        assertEquals("fd_0007", result.findings.first().findingId)
        assertTrue(result.findings.all { it.version == 3 && it.state == Finding.ACTIVE })
    }

    // ── 引用不实 ────────────────────────────────────────────────

    @Test
    fun `编造的引文降级成线索，不再整条吞掉`() {
        val c = candidate(
            "CONTRADICTION", "两处说法对不上",
            MaterialRef("mt_0001", "顺丰包邮", listOf(50.0, 63.5, 70.0, 67.2)),
            MaterialRef("mt_0003", "运费到付", null),
        )
        val result = verifier.verify(sessionId, listOf(c), views, emptyList(), runId = "vr_1")

        assertEquals(0, result.kept)
        assertTrue(result.rejections.toString(), result.rejections.isEmpty())
        val lead = result.leads.single()
        assertEquals("QUOTE_MISS", lead.reason)
        assertEquals(UnverifiedLead.KIND_SPEC, lead.kind)
        assertEquals(UnverifiedLead.SOFT, lead.hard)
        assertEquals("vr_1", lead.verifyRunId)
        assertEquals("ld_0001", lead.leadId)
        assertEquals("两处说法对不上", lead.statement)
        // 未核实单独计数：候选没丢，不能算成「丢弃 2 处出处」
        assertEquals(0, result.rejectedRefs)
        assertEquals(2, result.unverifiedRefs)
        // 线索要带原始引用，用户才能点过去自己看
        assertEquals(listOf("mt_0001", "mt_0003"), lead.refs.map { it.materialId })
    }

    @Test
    fun `结构不合规仍然整条丢弃，不进线索`() {
        val c = candidate(
            "CONTRADICTION", "两处说法对不上",
            MaterialRef("mt_0001", "4500包邮的", listOf(50.0, 63.5, 70.0, 67.2)),
        )
        val result = verifier.verify(sessionId, listOf(c), views, emptyList())

        assertTrue(result.leads.isEmpty())
        assertEquals("CONTRADICTION_NEEDS_TWO_SOURCES", result.rejections.single().reason)
    }

    @Test
    fun `box 落在承载引用的条目之外被丢`() {
        val c = candidate(
            "ABSENCE", "商品页写明无发票",
            MaterialRef("mt_0002", "无发票", listOf(6.0, 10.0, 60.0, 14.0)),
        )
        val result = verifier.verify(sessionId, listOf(c), views, emptyList())
        assertEquals("BOX_NOT_IN_HOST", result.rejections.single().reason)
    }

    @Test
    fun `非 TEXT 材料该给 box 却没给`() {
        val c = candidate("ABSENCE", "商品页写明无发票", MaterialRef("mt_0002", "无发票", null))
        val result = verifier.verify(sessionId, listOf(c), views, emptyList())
        assertEquals("BOX_MISS", result.rejections.single().reason)
    }

    @Test
    fun `TEXT 材料的 ref 带 box 被丢`() {
        val c = candidate(
            "CONTRADICTION", "两处说法对不上",
            MaterialRef("mt_0001", "4500包邮的", listOf(50.0, 63.5, 70.0, 67.2)),
            MaterialRef("mt_0003", "运费到付", listOf(1.0, 1.0, 2.0, 2.0)),
        )
        val result = verifier.verify(sessionId, listOf(c), views, emptyList())
        assertEquals("TEXT_BOX_NOT_NULL", result.rejections.single().reason)
    }

    @Test
    fun `引用不存在的材料被丢`() {
        val c = candidate("ABSENCE", "某处缺席", MaterialRef("mt_9999", "无发票", null))
        val result = verifier.verify(sessionId, listOf(c), views, emptyList())
        assertEquals("MATERIAL_UNKNOWN", result.rejections.single().reason)
    }

    // ── 结构与措辞 ──────────────────────────────────────────────

    @Test
    fun `超过六十字被丢`() {
        val long = "这是一句非常长的结论".repeat(8)
        val c = candidate("ABSENCE", long, MaterialRef("mt_0001", "4500包邮的，七天可退", listOf(50.0, 63.5, 96.0, 67.2)))
        val result = verifier.verify(sessionId, listOf(c), views, emptyList())
        assertEquals("STATEMENT_TOO_LONG", result.rejections.single().reason)
    }

    @Test
    fun `命中违禁词被丢`() {
        val c = candidate("ABSENCE", "这家店卖假货", MaterialRef("mt_0002", "无发票", listOf(30.0, 56.0, 50.0, 60.0)))
        val result = verifier.verify(sessionId, listOf(c), views, emptyList())
        assertEquals("BANNED_WORD", result.rejections.single().reason)
    }

    @Test
    fun `结论里带建议被丢`() {
        val c = candidate("ABSENCE", "建议用户先问清楚发货时间", MaterialRef("mt_0001", "4500包邮的，七天可退", listOf(50.0, 63.5, 96.0, 67.2)))
        val result = verifier.verify(sessionId, listOf(c), views, emptyList())
        assertEquals("ADVICE", result.rejections.single().reason)
    }

    @Test
    fun `没有出处的候选被丢`() {
        val result = verifier.verify(sessionId, listOf(candidate("ABSENCE", "凭空一条")), views, emptyList())
        assertEquals("NO_REF", result.rejections.single().reason)
    }

    @Test
    fun `未知 type 与 impact 被丢`() {
        val bad = candidate("SUSPICION", "对不上", MaterialRef("mt_0002", "无发票", listOf(30.0, 56.0, 50.0, 60.0)))
        assertEquals("BAD_TYPE", verifier.verify(sessionId, listOf(bad), views, emptyList()).rejections.single().reason)

        val badImpact = candidate("ABSENCE", "对不上", MaterialRef("mt_0002", "无发票", listOf(30.0, 56.0, 50.0, 60.0)))
            .copy(impact = "SAFETY")
        assertEquals("BAD_IMPACT", verifier.verify(sessionId, listOf(badImpact), views, emptyList()).rejections.single().reason)
    }

    // ── 类型判据 ────────────────────────────────────────────────

    @Test
    fun `CONTRADICTION 只指一处不算矛盾`() {
        val c = candidate("CONTRADICTION", "自己跟自己矛盾", MaterialRef("mt_0003", "运费到付", null))
        val result = verifier.verify(sessionId, listOf(c), views, emptyList())
        assertEquals("CONTRADICTION_NEEDS_TWO_SOURCES", result.rejections.single().reason)
    }

    @Test
    fun `CONTRADICTION 两条 ref 指同一份材料也不算`() {
        val c = candidate(
            "CONTRADICTION", "同一份里对不上",
            MaterialRef("mt_0001", "4500包邮的", listOf(50.0, 63.5, 70.0, 67.2)),
            MaterialRef("mt_0001", "七天可退", listOf(50.0, 63.5, 96.0, 67.2)),
        )
        val result = verifier.verify(sessionId, listOf(c), views, emptyList())
        assertEquals("CONTRADICTION_NEEDS_TWO_SOURCES", result.rejections.single().reason)
    }

    @Test
    fun `ABSENCE 必须指到材料内的对照物`() {
        val src = WebSource("https://rule.tmall.com/x", 1L, HASH, WebSource.OK, "平台规则正文")
        val c = candidate("ABSENCE", "材料里没有约定发货时间", WebRef("https://rule.tmall.com/x", 1L, HASH, "平台规则正文"))
        val result = verifier.verify(sessionId, listOf(c), views, listOf(src))
        assertEquals("ABSENCE_NEEDS_MATERIAL_REF", result.rejections.single().reason)
    }

    @Test
    fun `DEVIATION 与 MISMATCH 要两条出处`() {
        val dev = candidate("DEVIATION", "参数对不上", MaterialRef("mt_0002", "无发票", listOf(30.0, 56.0, 50.0, 60.0)))
        assertEquals("DEVIATION_NEEDS_TWO_REFS", verifier.verify(sessionId, listOf(dev), views, emptyList()).rejections.single().reason)

        val mis = candidate("MISMATCH", "型号对不上", MaterialRef("mt_0002", "无发票", listOf(30.0, 56.0, 50.0, 60.0)))
        assertEquals("MISMATCH_NEEDS_TWO_REFS", verifier.verify(sessionId, listOf(mis), views, emptyList()).rejections.single().reason)
    }

    // ── 外部出处 ────────────────────────────────────────────────

    @Test
    fun `白名单外的域名被丢`() {
        val src = WebSource("https://evil.example.com/x", 1L, HASH, WebSource.OK, "官方授权名单")
        val c = candidate(
            "DEVIATION", "参数对不上",
            MaterialRef("mt_0002", "无发票", listOf(30.0, 56.0, 50.0, 60.0)),
            WebRef("https://evil.example.com/x", 1L, HASH, "官方授权名单"),
        )
        val result = verifier.verify(sessionId, listOf(c), views, listOf(src))
        assertEquals("WEB_URL_NOT_ALLOWED", result.rejections.single().reason)
    }

    @Test
    fun `快照哈希不是六十四位十六进制被丢`() {
        val src = WebSource("https://sony.com.cn/dealer", 1L, "3f8a", WebSource.OK, "授权店铺：北京店")
        val c = candidate(
            "DEVIATION", "参数对不上",
            MaterialRef("mt_0002", "无发票", listOf(30.0, 56.0, 50.0, 60.0)),
            WebRef("https://sony.com.cn/dealer", 1L, "3f8a", "授权店铺：北京店"),
        )
        val result = verifier.verify(sessionId, listOf(c), views, listOf(src))
        assertEquals("WEB_SNAPSHOT_MISSING", result.rejections.single().reason)
    }

    @Test
    fun `抓取失败或没正文的来源不能当强出处`() {
        val src = WebSource("https://sony.com.cn/dealer", 1L, HASH, WebSource.EMPTY, null)
        val c = candidate(
            "DEVIATION", "参数对不上",
            MaterialRef("mt_0002", "无发票", listOf(30.0, 56.0, 50.0, 60.0)),
            WebRef("https://sony.com.cn/dealer", 1L, HASH, "授权店铺"),
        )
        val result = verifier.verify(sessionId, listOf(c), views, listOf(src))
        assertEquals("WEB_SOURCE_NOT_OK", result.rejections.single().reason)
    }

    @Test
    fun `网页引用没在该快照里出现，降级成软线索`() {
        val src = WebSource("https://sony.com.cn/dealer", 1L, HASH, WebSource.OK, "授权店铺：北京店、上海店")
        val c = candidate(
            "DEVIATION", "参数对不上",
            MaterialRef("mt_0002", "无发票", listOf(30.0, 56.0, 50.0, 60.0)),
            WebRef("https://sony.com.cn/dealer", 1L, HASH, "授权店铺：广州店"),
        )
        val result = verifier.verify(sessionId, listOf(c), views, listOf(src))
        // 网页会变：对不上只算软线索，不整条丢
        val lead = result.leads.single()
        assertEquals("WEB_QUOTE_MISS", lead.reason)
        assertEquals(UnverifiedLead.KIND_WEB, lead.kind)
        assertEquals(UnverifiedLead.SOFT, lead.hard)
    }

    @Test
    fun `合法的网页出处在白名单内可以通过`() {
        val src = WebSource("https://sony.com.cn/dealer", 1L, HASH, WebSource.OK, "授权店铺：北京店、上海店")
        val c = candidate(
            "DEVIATION", "官方名单只有两家店，与本条说法对不上",
            MaterialRef("mt_0002", "无发票", listOf(30.0, 56.0, 50.0, 60.0)),
            WebRef("https://sony.com.cn/dealer", 1L, HASH, "授权店铺：北京店"),
        )
        val result = verifier.verify(sessionId, listOf(c), views, listOf(src))
        assertEquals(1, result.kept)
        assertEquals("STRONG", Verifier.gradeOf(c.refs))
    }

    // ── 去重 ────────────────────────────────────────────────────

    @Test
    fun `同类型同措辞只留一条`() {
        val a = candidate("ABSENCE", "三份材料都没有约定发货时间", MaterialRef("mt_0001", "4500包邮的，七天可退", listOf(50.0, 63.5, 96.0, 67.2)))
        val b = a.copy(statement = "三份材料都没有约定发货时间 ") // 只多一个空格
        val result = verifier.verify(sessionId, listOf(a, b), views, emptyList())

        assertEquals(1, result.kept)
        assertEquals("DUPLICATE", result.rejections.single().reason)
    }

    // ── 工具 ────────────────────────────────────────────────────

    private fun candidate(type: String, statement: String, vararg refs: Ref) =
        Candidate(type = type, statement = statement, impact = "USAGE", grade = "IN_MATERIAL", refs = refs.toList())

    private fun viewOf(materialId: String): ViewDoc {
        val json: JSONObject = Fixtures.goldenView(materialId)
        val itemsJson = json.getJSONArray("items")
        val items = (0 until itemsJson.length()).map { i ->
            val o = itemsJson.getJSONObject(i)
            ViewItem(
                text = o.getString("text"),
                box = o.optJSONArray("box")?.let { a -> (0 until a.length()).map { a.getDouble(it) } },
                align = o.optString("align", "LEFT"),
                depth = o.optInt("depth", 0),
                vid = o.optString("vid", ""),
            )
        }
        return ViewDoc(
            materialId = json.getString("material_id"),
            kind = json.getString("kind"),
            width = json.getInt("width"),
            height = json.getInt("height"),
            extractorVersion = json.getString("extractor_version"),
            pageKind = json.optString("page_kind", "").takeIf { it.isNotBlank() },
            items = items,
        )
    }

    private fun goldenCandidates(): List<Candidate> {
        val root = JSONObject(Fixtures.usedCamera("findings.json").readText(Charsets.UTF_8))
        val arr = root.getJSONArray("findings")
        return (0 until arr.length()).map { i ->
            val f = arr.getJSONObject(i)
            val refsJson = f.getJSONArray("refs")
            val refs = (0 until refsJson.length()).map { j ->
                val r = refsJson.getJSONObject(j)
                if (r.getString("kind") == "web") {
                    WebRef(r.getString("url"), r.getLong("fetched_at"), r.getString("snapshot_sha256"), r.getString("quote"))
                } else {
                    MaterialRef(
                        r.getString("material_id"),
                        r.getString("quote"),
                        r.optJSONArray("box")?.let { a -> (0 until a.length()).map { a.getDouble(it) } },
                    )
                }
            }
            Candidate(f.getString("type"), f.getString("statement"), f.getString("impact"), "IN_MATERIAL", refs)
        }
    }

    @Test
    fun `矛盾只给一处引用时，即使引文也查不到也判硬失败`() {
        val c = candidate(
            "CONTRADICTION", "两处说法对不上",
            MaterialRef("mt_0001", "不存在的句子", null),
        )
        val result = verifier.verify(sessionId, listOf(c), views, emptyList())

        assertEquals(0, result.kept)
        // 结构规则先于证据：不能因为引文对不上就降级成线索，绕过「矛盾要两处来源」
        assertTrue(result.leads.toString(), result.leads.isEmpty())
        assertEquals("CONTRADICTION_NEEDS_TWO_SOURCES", result.rejections.single().reason)
    }

    @Test
    fun `一条引文对不上、另一条材料不存在时判硬失败而不是留线索`() {
        val c = candidate(
            "MISMATCH", "页面写 5771，聊天里说 5999",
            MaterialRef("mt_0001", "不存在的句子", null),
            MaterialRef("mt_9999", "随便一句", null),
        )
        val result = verifier.verify(sessionId, listOf(c), views, emptyList())

        assertTrue(result.leads.toString(), result.leads.isEmpty())
        assertEquals("MATERIAL_UNKNOWN", result.rejections.single().reason)
    }

    private companion object {
        const val HASH = "3f8a1b2c3d4e5f60718293a4b5c6d7e8f90123456789abcdef0123456789abcd"
    }
}