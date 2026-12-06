package com.emptor.engine.verify

import com.emptor.engine.view.ViewDoc
import com.emptor.engine.view.ViewItem

/**
 * ④ 的判官：模型给候选，这里逐条复核，能判的全用代码判。
 *
 * 三条不可让渡的规矩（`AGENTS.md` §4.3 / §4.5）：
 * 1. `CONTRADICTION` 只能由程序产出——所以这里要求它至少指向两处不同来源。
 * 2. 每条出处必须是原文的严格子串（`CitationValidator`），不能用相似度蒙混。
 * 3. `box` 只能落在承载该引用的那一块里；模型不许凭空给坐标。
 *
 * 判不过的候选分两种去处（L 类，2026-12-07 起）：
 * - **硬失败**（结构不合规、出处根本不存在、网页没抓到）→ 整条丢弃，进 [Rejection] 计数；
 * - **软失败**（引文对不上原文）→ 降级成 [UnverifiedLead]，附原文线索交给用户自己看，
 *   不再整条吞掉。这不是放松标准——Lead 不进 findings、不计入「已核实」，
 *   只是把「我们判不准」和「材料里没这句」分开。
 */
class Verifier(
    private val validator: CitationValidator = CitationValidator(),
    private val allowlist: Allowlist = Allowlist.ALLOW_ALL,
    private val bannedWords: List<String> = emptyList(),
    private val maxStatementChars: Int = 60,
) {

    private val snapshotPattern = Regex("^[0-9a-f]{64}$")

    fun verify(
        sessionId: String,
        candidates: List<Candidate>,
        views: Map<String, ViewDoc>,
        sources: List<WebSource>,
        startSeq: Int = 1,
        version: Int = 1,
        /** 本轮查证的标识；Lead 会记住它，便于回看「是哪一轮判不过」。 */
        runId: String = "",
    ): VerifyResult {
        val findings = ArrayList<Finding>()
        val rejections = ArrayList<Rejection>()
        val leads = ArrayList<UnverifiedLead>()
        var rejectedRefs = 0
        var unverifiedRefs = 0
        var seq = startSeq
        var leadSeq = 1
        val seen = HashSet<String>()
        val sourceByUrl = sources.associateBy { it.url }
        val now = System.currentTimeMillis()

        for (c in candidates) {
            val outcome = check(c, views, sourceByUrl)
            when (outcome) {
                is CheckOutcome.Reject -> {
                    rejections += Rejection(outcome.reason, outcome.stmt, outcome.detail)
                    rejectedRefs += c.refs.size
                    continue
                }
                is CheckOutcome.ToLead -> {
                    leads += leadOf(outcome, c, sessionId, runId, now, leadSeq++)
                    // 软失败单独计数：候选没丢、只是没核实，算进「丢弃」就是在骗用户
                    unverifiedRefs += c.refs.size
                    continue
                }
                CheckOutcome.Pass -> {}
            }
            val dedupKey = c.type + "\u0000" + validator.normalize(c.statement)
            if (!seen.add(dedupKey)) {
                rejections += Rejection("DUPLICATE", c.statement, "同类型同措辞已收过一条")
                rejectedRefs += c.refs.size
                continue
            }
            findings += Finding(
                findingId = Finding.id(seq++),
                sessionId = sessionId,
                version = version,
                type = c.type,
                statement = c.statement.trim(),
                impact = c.impact,
                refs = stamp(c.refs, sourceByUrl),
            )
        }
        return VerifyResult(findings, rejections, rejectedRefs, leads = leads, unverifiedRefs = unverifiedRefs)
    }

    /**
     * 查证结论。用 sealed 而不是 `Any?`：以后多一种分支时编译期就会报错，
     * 不会像 `null` 那样静默当成「通过」。
     *
     * 顺序是硬性的（P82 评审）：**先结构、后证据**。`CONTRADICTION` 只给一处引用时，
     * 哪怕引文也查不到，也必须按「矛盾要两处来源」判硬失败——不能让软失败先逃逸。
     */
    private sealed interface CheckOutcome {
        data object Pass : CheckOutcome
        data class Reject(val reason: String, val stmt: String, val detail: String) : CheckOutcome
        data class ToLead(val kind: String, val reason: String, val detail: String) : CheckOutcome
    }

    private fun check(
        c: Candidate,
        views: Map<String, ViewDoc>,
        sourceByUrl: Map<String, WebSource>,
    ): CheckOutcome {
        val stmt = c.statement.trim()
        if (stmt.isEmpty()) return CheckOutcome.Reject("EMPTY_STATEMENT", stmt, "statement 为空")
        val cp = stmt.codePointCount(0, stmt.length)
        if (cp > maxStatementChars) {
            return CheckOutcome.Reject("STATEMENT_TOO_LONG", stmt, "$cp 字，超过 $maxStatementChars")
        }
        validator.firstBannedWord(stmt, bannedWords)?.let {
            return CheckOutcome.Reject("BANNED_WORD", stmt, "命中违禁词「$it」")
        }
        if (stmt.contains("建议")) return CheckOutcome.Reject("ADVICE", stmt, "结论里不许给建议")

        if (c.type !in TYPES) return CheckOutcome.Reject("BAD_TYPE", stmt, "type=${c.type}")
        if (c.impact !in IMPACTS) return CheckOutcome.Reject("BAD_IMPACT", stmt, "impact=${c.impact}")
        if (c.refs.isEmpty()) return CheckOutcome.Reject("NO_REF", stmt, "没有出处")

        // ① 结构规则：不同类型对出处条数/来源的要求不同，判据见 prompts/verify.md §4.1。
        //    必须在证据检查之前——否则「矛盾只给一处」会被 QUOTE_MISS 降级成线索而绕过。
        when (c.type) {
            "ABSENCE" -> if (c.refs.none { it is MaterialRef }) {
                return CheckOutcome.Reject("ABSENCE_NEEDS_MATERIAL_REF", stmt, "缺席必须有材料内的对照物")
            }

            "CONTRADICTION" -> {
                val distinct = c.refs.map {
                    if (it is MaterialRef) "m:${it.materialId}" else "w:${(it as WebRef).url}"
                }.toSet()
                if (distinct.size < 2) {
                    return CheckOutcome.Reject(
                        "CONTRADICTION_NEEDS_TWO_SOURCES",
                        stmt,
                        "同一处不能自己跟自己矛盾",
                    )
                }
            }

            "DEVIATION", "MISMATCH" -> if (c.refs.size < 2) {
                return CheckOutcome.Reject("${c.type}_NEEDS_TWO_REFS", stmt, "需要两条出处（宣称 + 对照）")
            }
        }

        // ② 证据：硬失败优先。任一引用「材料不存在 / 坐标越界 / 结构不对」就整条丢；
        //    只有引文对不上原文才降级成线索（材料本地字节、网页会变，两类都是软）。
        var soft: Pair<String, String>? = null
        for (ref in c.refs) {
            val err = when (ref) {
                is MaterialRef -> checkMaterialRef(ref, views)
                is WebRef -> checkWebRef(ref, sourceByUrl)
            } ?: continue
            if (err.first == "QUOTE_MISS" || err.first == "WEB_QUOTE_MISS") {
                if (soft == null) soft = err
            } else {
                return CheckOutcome.Reject(err.first, stmt, err.second)
            }
        }
        return if (soft == null) {
            CheckOutcome.Pass
        } else {
            CheckOutcome.ToLead(
                kind = if (soft.first == "WEB_QUOTE_MISS") UnverifiedLead.KIND_WEB else UnverifiedLead.KIND_SPEC,
                reason = soft.first,
                detail = soft.second,
            )
        }
    }

    private fun checkMaterialRef(ref: MaterialRef, views: Map<String, ViewDoc>): Pair<String, String>? {
        val view = views[ref.materialId]
            ?: return "MATERIAL_UNKNOWN" to "会话里没有 ${ref.materialId}"
        if (ref.quote.isBlank()) return "QUOTE_EMPTY" to "quote 为空"

        val texts = view.items.map { it.text }
        val idx = validator.indexOfQuote(ref.quote, texts)
        if (idx < 0) return "QUOTE_MISS" to "「${ref.quote}」不在 ${ref.materialId} 的原文里"

        val host: ViewItem = view.items[idx]
        if (view.kind == com.emptor.engine.view.Kind.TEXT) {
            return if (ref.box != null) "TEXT_BOX_NOT_NULL" to "TEXT 材料的 ref 不许带 box" else null
        }
        if (ref.box == null) {
            // 宿主本身没有坐标（A11Y 节点缺 box）时允许不带；否则要求给出位置。
            return if (host.box == null) null else "BOX_MISS" to "缺少 box"
        }
        if (!validator.boxValid(ref.box)) return "BOX_INVALID" to "box 越界或退化"
        val hostBox = host.box
            ?: return "BOX_NOT_IN_HOST" to "宿主条目没有坐标，不能给 box"
        val contained = hostBox[0] - EPS <= ref.box[0] &&
            hostBox[1] - EPS <= ref.box[1] &&
            ref.box[2] <= hostBox[2] + EPS &&
            ref.box[3] <= hostBox[3] + EPS
        return if (contained) null else "BOX_NOT_IN_HOST" to "box 不在承载该引用的条目里"
    }

    private fun checkWebRef(ref: WebRef, sourceByUrl: Map<String, WebSource>): Pair<String, String>? {
        if (!ref.url.startsWith("https://")) return "WEB_URL_INVALID" to "只收 https"
        if (!allowlist.allows(hostOf(ref.url))) {
            return "WEB_URL_NOT_ALLOWED" to "域名不在白名单：${hostOf(ref.url)}"
        }

        // 快照哈希与抓取时间**以 D 的抓取记录为准**：模型不可能知道这份字节的哈希，
        // 让它填等于逼它编。模型只负责指出「哪一页、哪句话」。
        val src = sourceByUrl[ref.url]
            ?: return "WEB_SOURCE_MISSING" to "没有这条抓取记录"
        if (src.status != WebSource.OK) return "WEB_SOURCE_NOT_OK" to "status=${src.status}"
        if (src.fetchedAt <= 0) return "WEB_FETCHED_AT_INVALID" to "抓取记录没有时间"
        val sha = src.snapshotSha256
        if (sha == null || !snapshotPattern.matches(sha)) {
            return "WEB_SNAPSHOT_MISSING" to "抓取记录没有 64 位快照哈希"
        }
        val text = src.text
            ?: return "WEB_SOURCE_NOT_OK" to "抓取结果没有正文"
        if (validator.normalize(ref.quote).isEmpty()) return "QUOTE_EMPTY" to "quote 为空"
        return if (validator.normalize(text).contains(validator.normalize(ref.quote))) null
        else "WEB_QUOTE_MISS" to "「${ref.quote}」不在该快照正文里"
    }

    /** 把模型给的网页 ref 换成带 D 的快照信息的版本；材料 ref 原样保留。 */
    private fun stamp(refs: List<Ref>, sourceByUrl: Map<String, WebSource>): List<Ref> =
        refs.map { ref ->
            if (ref !is WebRef) {
                ref
            } else {
                val src = sourceByUrl[ref.url]
                WebRef(
                    url = ref.url,
                    fetchedAt = src?.fetchedAt ?: ref.fetchedAt,
                    snapshotSha256 = src?.snapshotSha256 ?: ref.snapshotSha256,
                    quote = ref.quote,
                )
            }
        }

    private fun hostOf(url: String): String =
        url.removePrefix("https://").substringBefore('/').substringBefore(':').lowercase()

    /**
     * 软失败：整条候选不丢，但降级成线索，明确标注「未核实」。
     *
     * 两类引文缺失都是 SOFT：材料字节虽是本地的，但抽取会截断/改标点，直接判「编造」
     * 会误伤真实候选；网页更不用说，快照随时会变。
     */
    private fun leadOf(
        outcome: CheckOutcome.ToLead,
        c: Candidate,
        sessionId: String,
        runId: String,
        now: Long,
        seq: Int,
    ) = UnverifiedLead(
        leadId = UnverifiedLead.id(seq),
        sessionId = sessionId,
        verifyRunId = runId,
        kind = outcome.kind,
        hard = UnverifiedLead.SOFT,
        reason = outcome.reason,
        claimedType = c.type,
        statement = c.statement.trim(),
        impact = c.impact,
        refs = c.refs.map { ref ->
            when (ref) {
                is MaterialRef -> LeadRef(materialId = ref.materialId, quote = ref.quote)
                is WebRef -> LeadRef(url = ref.url, quote = ref.quote)
            }
        },
        detail = outcome.detail,
        createdAt = now,
    )

    companion object {
        private const val EPS = 0.01
        val TYPES = setOf("CONTRADICTION", "ABSENCE", "DEVIATION", "MISMATCH")
        val IMPACTS = setOf("USAGE", "MONEY", "REFUND", "PRIVACY")

        /** 模型给的 `grade` 不采信：分级由 D 按出处反推（`verify.md` §4.3）。 */
        fun gradeOf(refs: List<Ref>): String =
            if (refs.any { it is WebRef }) "STRONG" else "IN_MATERIAL"
    }
}