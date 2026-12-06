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
        var seq = startSeq
        var leadSeq = 1
        val seen = HashSet<String>()
        val sourceByUrl = sources.associateBy { it.url }
        val now = System.currentTimeMillis()

        for (c in candidates) {
            val outcome = check(c, views, sourceByUrl)
            when (outcome) {
                is Rejection -> {
                    rejections += outcome
                    rejectedRefs += c.refs.size
                    continue
                }
                is UnverifiedLead -> {
                    leads += outcome.copy(
                        leadId = UnverifiedLead.id(leadSeq++),
                        sessionId = sessionId,
                        verifyRunId = runId,
                        createdAt = now,
                    )
                    rejectedRefs += c.refs.size
                    continue
                }
                null -> {}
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
        return VerifyResult(findings, rejections, rejectedRefs, leads = leads)
    }

    /**
     * 返回 null 表示通过；[Rejection] 是硬失败；[UnverifiedLead] 是软失败（要留线索）。
     */
    private fun check(
        c: Candidate,
        views: Map<String, ViewDoc>,
        sourceByUrl: Map<String, WebSource>,
    ): Any? {
        val stmt = c.statement.trim()
        if (stmt.isEmpty()) return reject("EMPTY_STATEMENT", stmt, "statement 为空")
        val cp = stmt.codePointCount(0, stmt.length)
        if (cp > maxStatementChars) {
            return reject("STATEMENT_TOO_LONG", stmt, "$cp 字，超过 $maxStatementChars")
        }
        validator.firstBannedWord(stmt, bannedWords)?.let {
            return reject("BANNED_WORD", stmt, "命中违禁词「$it」")
        }
        if (stmt.contains("建议")) return reject("ADVICE", stmt, "结论里不许给建议")

        if (c.type !in TYPES) return reject("BAD_TYPE", stmt, "type=${c.type}")
        if (c.impact !in IMPACTS) return reject("BAD_IMPACT", stmt, "impact=${c.impact}")
        if (c.refs.isEmpty()) return reject("NO_REF", stmt, "没有出处")

        for (ref in c.refs) {
            val err = when (ref) {
                is MaterialRef -> checkMaterialRef(ref, views)
                is WebRef -> checkWebRef(ref, sourceByUrl)
            }
            if (err != null) {
                // 引文对不上原文：材料是本地字节，对不上就是可疑；网页会变，只能算软。
                return if (err.first == "QUOTE_MISS" || err.first == "WEB_QUOTE_MISS") {
                    lead(
                        kind = if (err.first == "WEB_QUOTE_MISS") UnverifiedLead.KIND_WEB else UnverifiedLead.KIND_SPEC,
                        hard = if (err.first == "WEB_QUOTE_MISS") UnverifiedLead.SOFT else UnverifiedLead.HARD,
                        reason = err.first,
                        c = c,
                        detail = err.second,
                    )
                } else {
                    reject(err.first, stmt, err.second)
                }
            }
        }

        // 结构规则：不同类型对出处条数/来源的要求不同，判据见 prompts/verify.md §4.1。
        when (c.type) {
            "ABSENCE" -> if (c.refs.none { it is MaterialRef }) {
                return reject("ABSENCE_NEEDS_MATERIAL_REF", stmt, "缺席必须有材料内的对照物")
            }

            "CONTRADICTION" -> {
                val distinct = c.refs.map {
                    if (it is MaterialRef) "m:${it.materialId}" else "w:${(it as WebRef).url}"
                }.toSet()
                if (distinct.size < 2) {
                    return reject("CONTRADICTION_NEEDS_TWO_SOURCES", stmt, "同一处不能自己跟自己矛盾")
                }
            }

            "DEVIATION", "MISMATCH" -> if (c.refs.size < 2) {
                return reject("${c.type}_NEEDS_TWO_REFS", stmt, "需要两条出处（宣称 + 对照）")
            }
        }
        return null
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

    private fun reject(reason: String, statement: String, detail: String) =
        Rejection(reason, statement, detail)

    /** 软失败：整条候选不丢，但降级成线索，明确标注「未核实」。 */
    private fun lead(kind: String, hard: String, reason: String, c: Candidate, detail: String) =
        UnverifiedLead(
            leadId = "",
            sessionId = "",
            verifyRunId = "",
            kind = kind,
            hard = hard,
            reason = reason,
            claimedType = c.type,
            statement = c.statement.trim(),
            impact = c.impact,
            refs = c.refs.map { ref ->
                when (ref) {
                    is MaterialRef -> LeadRef(materialId = ref.materialId, quote = ref.quote)
                    is WebRef -> LeadRef(url = ref.url, quote = ref.quote)
                }
            },
            detail = detail,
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