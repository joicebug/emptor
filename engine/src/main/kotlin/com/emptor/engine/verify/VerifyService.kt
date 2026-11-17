package com.emptor.engine.verify

import com.emptor.engine.analyze.AnalysisService
import com.emptor.engine.analyze.ModelClient
import com.emptor.engine.analyze.PromptRepository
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
    private val attempts: Int = 2,
) {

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

        for (m in materials) {
            val points = analysis.loadPoints(m)
            if (points == null) {
                skipped += m.materialId
                continue
            }
            val view = viewBuilder.build(m)
            views[m.materialId] = view
            groups += m to points
        }

        if (groups.isEmpty()) {
            // 一件能查的都没有：不调模型、不写文件，免得生成一份「空的 findings」被 ⑤ 当成「查过了没问题」。
            return VerifyResult(emptyList(), emptyList(), 0, skipped)
        }

        val payload = VerifyPayload.build(sessionId, groups, sources).toString()
        val prompt = prompts.verify()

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

            val result = verifier.verify(
                sessionId = sessionId,
                candidates = candidates,
                views = views,
                sources = sources,
                startSeq = seq,
                version = version,
            )
            store.save(sessionId, previous, result.findings)
            return result.copy(skipped = skipped)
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
}