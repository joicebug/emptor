package com.emptor.engine.verify

import com.emptor.engine.analyze.AnalysisService
import com.emptor.engine.analyze.ModelClient
import com.emptor.engine.analyze.PromptRepository
import com.emptor.engine.group.GroupScope
import com.emptor.engine.store.EngineFailure
import com.emptor.engine.store.ErrorCode
import com.emptor.engine.store.Material
import com.emptor.engine.view.ViewBuilder
import com.emptor.engine.view.ViewDoc
import java.io.File

/**
 * ④ 的编排：**一个会话 → 各材料的点 + 白名单正文 → 候选 → 校验 → findings.json**。
 *
 * 与相邻两圈的分工：
 * - ③ 只管单份材料出点（[AnalysisService]），不知道别的材料说了什么；
 * - ④ 才把同一会话的材料放在一起看，跨材料的矛盾在这里才可能出现；
 * - ⑤ 拿 [Finding] 对画像做减法，产出确认点。
 *
 * 模型只出候选，判据全在 [Verifier]——所以这里**不做任何取巧**：解析失败重试一次，仍失败报 `E_SCHEMA_INVALID`。
 */
class VerifyService(
    private val materialsDir: File,
    private val viewBuilder: ViewBuilder,
    private val analysis: AnalysisService,
    private val client: ModelClient,
    private val prompts: PromptRepository,
    private val verifier: Verifier,
    private val store: FindingsStore = FindingsStore(materialsDir),
    /**
     * ⑥ 的抓取器。给了就在拿到候选后**现抓**候选点名的网页（模型不可能自己知道正文与哈希）；
     * 给 null 时只能用调用方传进来的 [WebSource]（单测注入假来源）。
     */
    private val fetcher: com.emptor.engine.outbound.PageFetcher? = null,
    /** 出站遮盖：给了就先遮 View 再拼 payload，并在发请求前做 L3 扫描（A 的 P0）。 */
    private val masker: com.emptor.engine.privacy.OutboundMasker? = null,
    private val attempts: Int = 2,
    /**
     * ④ 的上下文：这单在比几个商品、各自已知什么。
     *
     * 不给也能跑（单测与老调用），只是模型看不到分组——那种情况下跨商品误报挡不住。
     */
    private val tableOf: (String) -> com.emptor.engine.api.GroupTable? = { null },
    private val titleOf: (String) -> String? = { null },
    /** 材料 → 商品组；给 Lead 判组边界用（`IN_GROUP` / `UNGROUPED` / `CROSS_GROUP`）。 */
    private val groupOf: (String) -> String? = { null },
    /** 未核实线索落盘；每轮覆盖，与 findings 分开存。 */
    private val leadStore: LeadStore = LeadStore(materialsDir),
) {

    /**
     * 给 ④ 的提示词补一段「本次范围」。
     *
     * 只在一个会话真的分出了两个以上商品时才拼；单商品时返回空串，提示词与之前完全一致。
     */
    private fun scopeNote(table: com.emptor.engine.api.GroupTable?): String {
        if (table == null || table.titles.size < 2) return ""
        val names = table.titles.mapIndexed { index, title ->
            "${table.groupKeys.getOrNull(index) ?: "?"}「$title」"
        }
        return "\n\n【本次范围】这个会话里有 ${table.titles.size} 个商品：" +
            names.joinToString("、") +
            "。同一组的材料之间才做核对；不同组的材料不是同一个商品，不要互相比较价格、保修、运费，" +
            "也不要把两组的条件拼成一条结论。groups 里每份材料的 product_key 就是它所属的组。"
    }

    /** 给一条线索判组边界：跨组只作背景，不默认展开。 */
    private fun scopeOf(lead: UnverifiedLead): UnverifiedLead {
        val keys = lead.refs
            .mapNotNull { it.materialId.takeIf { id -> id.isNotEmpty() } }
            .mapNotNull { groupOf(it) }
            .distinct()
        return when {
            keys.size >= 2 -> lead.copy(scope = UnverifiedLead.SCOPE_CROSS_GROUP, groupKeys = keys)
            keys.size == 1 -> lead.copy(scope = UnverifiedLead.SCOPE_IN_GROUP, groupKeys = keys)
            else -> lead.copy(scope = UnverifiedLead.SCOPE_UNGROUPED, groupKeys = keys)
        }
    }

    /**
     * 跑一轮查证。
     *
     * @param materials 同一会话里的材料；没有点（③ 还没跑）的材料跳过，记进 [VerifyResult.skipped]，
     *                  不假装它「没有问题」。
     */
    suspend fun verifySession(
        sessionId: String,
        materials: List<Material>,
        sources: List<WebSource> = emptyList(),
    ): VerifyResult {
        val views = LinkedHashMap<String, ViewDoc>()
        val groups = ArrayList<Pair<Material, com.emptor.engine.analyze.PointsDoc?>>()
        val skipped = ArrayList<String>()
        // 材料号 → 商品组。跨组过滤与 payload 里的 product_key 都从这里取。
        val materialGroups = LinkedHashMap<String, String?>()

        for (m in materials) {
            val points = analysis.loadPoints(m)
            if (points == null) {
                skipped += m.materialId
                continue
            }
            val built = viewBuilder.build(m)
            views[m.materialId] = masker?.prepare(built, m) ?: built
            groups += m to points
            materialGroups[m.materialId] = m.productKey
        }

        if (groups.isEmpty()) {
            // 一件能查的都没有：不调模型、不写文件，免得生成一份「空的 findings」被 ⑤ 当成「查过了没问题」。
            return VerifyResult(emptyList(), emptyList(), 0, skipped)
        }

        val table = tableOf(sessionId)
        val runId = "vr_%d".format(System.currentTimeMillis())
        val payload = VerifyPayload.build(sessionId, groups, sources, titleOf(sessionId), table).toString()
        val prompt = prompts.verify() + scopeNote(table)
        masker?.assertClean(payload)

        var lastError: Exception? = null
        repeat(attempts) { attempt ->
            val raw = try {
                // verify.md §2 的输入本来就是「一个 JSON，含 groups 与 sources」，
                // 所以整份 payload 从 pointsJson 这一路进去；sourcesJson 不再重复传。
                client.verify(payload, "", prompt)
            } catch (e: EngineFailure) {
                lastError = e
                return@repeat
            }
            val candidates = try {
                Candidate.parseArray(raw)
            } catch (e: Exception) {
                lastError = e
                return@repeat
            }

            val previous = store.load(sessionId)
            val version = (previous.map { it.version }.maxOrNull() ?: 0) + 1
            val seq = (previous.map { it.findingId.removePrefix("fd_").toIntOrNull() ?: 0 }.maxOrNull() ?: 0) + 1

            val effective = fetchMissing(candidates, sources)
            // 金额这类可复算的矛盾不指望模型主动报（它会以「不是同一字段」沉默），engine 自己扫一遍再合并
            val all = candidates + MoneyScan.candidates(groups)
            val result = verifier.verify(
                sessionId = sessionId,
                candidates = all,
                views = views,
                sources = effective,
                startSeq = seq,
                version = version,
                runId = runId,
            )
            // 一次调用里模型可能跨商品引用；engine 不信它，按材料归属硬过滤并留痕。
            val scoped = GroupScope.keepIntraGroup(result.findings, materialGroups)
            val leads = result.leads.map { scopeOf(it) }
            val merged = result.copy(
                findings = scoped.findings,
                rejections = result.rejections + scoped.rejections,
                rejectedRefs = result.rejectedRefs + scoped.rejectedRefs,
                leads = leads,
            )
            // 先落 findings 再落线索：线索是附带产物，写失败不能连结论一起丢。
            store.save(sessionId, previous, merged.findings)
            val leadNote = if (leads.isEmpty()) {
                null
            } else {
                runCatching { leadStore.save(sessionId, runId, leads) }
                    .exceptionOrNull()
                    ?.let { "未核实线索暂未保存：${it.message ?: it::class.simpleName}" }
            }
            return merged.copy(
                skipped = skipped,
                notices = if (leadNote != null) merged.notices + leadNote else merged.notices,
            )
        }

        throw EngineFailure(
            ErrorCode.SCHEMA_INVALID,
            "查证失败：模型输出已试 $attempts 次仍不可用" +
                (lastError?.message?.let { "（$it）" } ?: ""),
            lastError,
        )
    }

    /** 读已有的 findings（给 ⑤ 与「会话摘要」用）。 */
    fun loadFindings(sessionId: String): List<Finding> = store.load(sessionId)

    /**
     * 候选点名的网页，逐条现抓；已有来源的不重复抓。
     *
     * 抓失败的也留下（`status=FAILED`）——[Verifier] 会把引用它的候选整条丢掉，丢弃有记录可查，
     * 不是悄悄消失。一轮最多抓 [MAX_FETCH_PER_ROUND] 条，防止模型点名一堆网址把出站打爆。
     */
    private suspend fun fetchMissing(candidates: List<Candidate>, given: List<WebSource>): List<WebSource> {
        val fetch = fetcher ?: return given
        val known = given.map { it.url }.toHashSet()
        val urls = candidates.asSequence()
            .flatMap { it.refs.asSequence() }
            .filterIsInstance<WebRef>()
            .map { it.url }
            .filter { it.startsWith("https://") && it !in known }
            .distinct()
            .take(MAX_FETCH_PER_ROUND)
            .toList()
        if (urls.isEmpty()) return given
        val fetched = urls.map { fetch.fetch(it).toWebSource() }
        return given + fetched
    }

    private companion object {
        /** 一轮查证最多抓这么多页：模型完全可能编出一堆域名，出站要有上限。 */
        const val MAX_FETCH_PER_ROUND = 5
    }
}