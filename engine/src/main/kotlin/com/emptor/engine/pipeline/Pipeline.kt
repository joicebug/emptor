package com.emptor.engine.pipeline

import com.emptor.engine.analyze.AnalysisService
import com.emptor.engine.compare.CompareService
import com.emptor.engine.precaution.PrecautionService
import com.emptor.engine.group.MaterialGrouper
import com.emptor.engine.store.EngineFailure
import com.emptor.engine.store.ErrorCode
import com.emptor.engine.store.Material
import com.emptor.engine.verify.VerifyService
import com.emptor.engine.view.ViewBuilder
import com.emptor.engine.view.ViewDoc
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 一次 job 里各步的产出与失败。
 *
 * `DONE` 的定义因此变清楚了：**不是「材料入库了」，而是「能看的都算完了」**——
 * 每一步的计数都在这里，A 只看 `JobStatus.state`，D 排查看 `pipeline_<jobId>.json`。
 */
data class PipelineReport(
    val jobId: String,
    val sessionId: String,
    /**
     * 这一轮的分组是怎么来的：AI / RULE_FALLBACK / RULE_ONLY / NONE。
     *
     * 「规则兜底」是可用的降级，但它不是模型判的——跨商品的结论可能因此不准。
     * 让用户看见这一行，比把降级藏进 failures 或装成模型分组都诚实。
     */
    val groupingSource: String = Pipeline.GROUPING_NONE,
    val viewed: Int = 0,
    val analyzed: Int = 0,
    val findings: Int = 0,
    val points: Int = 0,
    /** 没做成但不算错：例如没配 OCR 的图片。列为 `material_id: 原因`。 */
    val skipped: List<String> = emptyList(),
    /** 真失败了：`material_id: 错误码 消息`。有任何一条，job 就是 FAILED。 */
    val failures: List<String> = emptyList(),
    /** 读屏树被截断过的材料：不影响成败，只提醒「这份可能漏看」。 */
    val truncated: List<String> = emptyList(),
) {

    val ok: Boolean get() = failures.isEmpty()

    fun toJson(): JSONObject = JSONObject().apply {
        put("job_id", jobId)
        put("session_id", sessionId)
        put("grouping_source", groupingSource)
        put("viewed", viewed)
        put("analyzed", analyzed)
        put("findings", findings)
        put("points", points)
        put("skipped", JSONArray(skipped))
        put("failures", JSONArray(failures))
        put("truncated", JSONArray(truncated))
    }
}

/**
 * 六步串成一条链：**落盘之后**依次跑 ② 建 View、③ 出点、④ 查证、⑤ 减法、⑥ 归组。
 *
 * 归组为什么放到最后（2026-12-03 用户要求）：
 * 组名与「哪几页是同一个商品」本质上是看内容得出的结论，先分组再核对等于让模型在没看过页面的
 * 情况下判组，只能靠页面骨架硬猜。现在 ②③ 让模型逐份看完，⑥ 再让它按内容判组；
 * 没配模型时 ②③ 跳过，⑥ 退回 [ProductGrouper] 的纯规则，链路照样能跑完。
 *
 * 设计上有意让每一步都可缺省（[analysis]/[verify]/[compare] 给 null 就跳过）：
 * 本机没配模型 key 时只跑到 ② 也能用；A 拿到真接口后不需要改调用方式。
 *
 * 失败的处理原则：**一份材料没看做不算整条失败**（记 `skipped`），**程序/模型给的结论不合规才算失败**
 * （记 `failures`，job 标 FAILED）。这样「一张图没有 OCR」不会让整个会话报废，
 * 而「模型两次都吐坏 JSON」会被如实报出来。
 */
class Pipeline(
    private val viewBuilder: ViewBuilder,
    private val materialsOf: (String) -> List<Material>,
    private val reportDir: File,
    private val analysis: AnalysisService? = null,
    private val verify: VerifyService? = null,
    private val compare: CompareService? = null,
    /** 提示层（Precaution）：⑤ 之后生成，只加法，失败不阻塞。 */
    private val precaution: PrecautionService? = null,
    /** 归组主路径（配了模型是 [com.emptor.engine.group.AiGrouper]）；null 时只跑 [fallbackGrouper]。 */
    private val grouper: MaterialGrouper? = null,
    /** 主路径失败时的退路：AI 归组挂了退回纯规则，别让整场会话没有组。 */
    private val fallbackGrouper: MaterialGrouper? = null,
    /**
     * [grouper] 是不是模型归组。
     *
     * 只有模型归组才值得叫「AI 分组」；规则版分组器走同一个入口，但它只是按标题/型号猜的，
     * 报告里必须分开说，否则用户会把「猜的」当成「看过每一页之后判的」。
     */
    private val grouperIsModel: Boolean = false,
    /**
     * ③ 的会话级入口（P84）。给了它就**一次送多份材料**；null 时退回逐份 [AnalysisService.analyze]，
     * 既照顾老调用方，也方便单测只验单材料路径。
     */
    private val sessionExtraction: com.emptor.engine.analyze.SessionExtractionService? = null,
) {

    companion object {
        const val GROUPING_AI = "AI"
        const val GROUPING_RULE_FALLBACK = "RULE_FALLBACK"
        /**
         * 规则兜底跑完了，但**一个组都没分出来**——这不是「有效兜底」，
         * 是「只能给 UNKNOWN」。两者混在一起统计会让 `fallback_rate` 失真：
         * 前者还能用，后者等于没分组，④ 完全失去组内依据。
         */
        const val GROUPING_RULE_UNKNOWN = "RULE_UNKNOWN"
        const val GROUPING_RULE_ONLY = "RULE_ONLY"
        const val GROUPING_NONE = "NONE"
    }

    suspend fun run(sessionId: String, jobId: String, materialIds: List<String>? = null): PipelineReport {
        val failures = ArrayList<String>()
        val targets = materialsOf(sessionId).filter { materialIds == null || it.materialId in materialIds }
        val skipped = ArrayList<String>()
        // 同一份材料可能在 ② 和 ④ 各被跳过一次（没建出 View、于是也没出点）；合成一行，别让 A 看见同一个 id 两遍
        val skipIndex = HashMap<String, Int>()
        fun skip(materialId: String, reason: String) {
            val at = skipIndex[materialId]
            if (at == null) {
                skipIndex[materialId] = skipped.size
                skipped += "$materialId: $reason"
            } else {
                skipped[at] = skipped[at] + "；" + reason
            }
        }
        val truncated = ArrayList<String>()
        var viewed = 0
        var analyzed = 0

        // ② 建 View：先全部建完，再决定 ③ 是「会话级一次送」还是「逐份送」。
        // 分开跑是为了让 P84 的批量入口拿到所有 View，而不是边建边分析、只看到当前那份。
        val built = LinkedHashMap<String, ViewDoc>()
        for (material in targets) {
            try {
                val view = viewBuilder.build(material)
                persistView(material.sessionId, view)
                built[material.materialId] = view
                if (view.truncated) truncated += material.materialId
                viewed++
            } catch (e: EngineFailure) {
                // 一份材料没读成不算整条失败，但**原因必须分开**（审查 E05）：
                // 「这台机器没配 OCR」「图片文件坏了」「识别服务失败」是三件事，
                // 混成一句就把用户引去修一个不存在的配置问题。
                // 下面三句会原样出现在 A 的 JobStatus 里，写人话不写错误码（P38）。
                val reason = when (e.code) {
                    ErrorCode.NO_IMAGE -> "图片暂时读不了（这台机器没配 OCR），可以补一份文字说明"
                    ErrorCode.IMAGE_BROKEN -> "这张图损坏或不是有效图片，换一张或补一份文字说明"
                    ErrorCode.OCR_UNAVAILABLE -> "文字识别服务暂时不可用，可以补一份文字说明"
                    else -> null
                }
                if (reason != null) {
                    skip(material.materialId, reason)
                } else {
                    failures += "${material.materialId}: ${e.code} ${e.message}"
                }
                continue
            }
        }

        // ③ 出点（可选）
        val service = analysis
        if (service != null) {
            val batch = sessionExtraction
            if (batch != null) {
                val input = targets.mapNotNull { material ->
                    built[material.materialId]?.let { material to it }
                }
                try {
                    val result = batch.analyze(input)
                    analyzed += result.analyzed
                    // truncated 已在 ② 记过；这里只补批量入口自己发现的（理论上不会重复）。
                    for (id in result.truncated) if (id !in truncated) truncated += id
                    failures += result.failures
                    result.notices.forEach { skipped += it }
                } catch (e: EngineFailure) {
                    failures += "analyze: ${e.code} ${e.message}"
                } catch (e: Exception) {
                    failures += "analyze: ${e.javaClass.simpleName}: ${e.message}"
                }
            } else {
                for (material in targets) {
                    if (built[material.materialId] == null) continue
                    try {
                        service.analyze(material)
                        analyzed++
                    } catch (e: EngineFailure) {
                        failures += "${material.materialId}: ${e.code} ${e.message}"
                    }
                }
            }
        }

        // ⑥ 归组（2026-12-06 前移到 ④ 之前）。
        // ④ 靠 product_key 判「这两份材料是不是同一个商品」，原先用的是规则过渡分组猜的归属；
        // 猜错了，iPhone 5771 与 iPad 3999 就会被当成同一商品的两处报价（「手机」会话的真实误报）。
        // 归组失败退规则，但「这轮是猜的」必须让用户看见（groupingSource），不能装成模型分组。
        var groupingSource = GROUPING_NONE
        val primary = grouper
        if (primary != null) {
            try {
                primary.reassign(sessionId)
                groupingSource = if (grouperIsModel) GROUPING_AI else GROUPING_RULE_ONLY
            } catch (e: Exception) {
                if (fallbackGrouper != null) {
                    try {
                        val fb = fallbackGrouper.reassign(sessionId)
                        groupingSource = if (fb.groups.isEmpty()) GROUPING_RULE_UNKNOWN else GROUPING_RULE_FALLBACK
                    } catch (inner: Exception) {
                        failures += "group: ${failureLabel(e)}; group-fallback: ${failureLabel(inner)}"
                    }
                } else {
                    failures += "group: ${failureLabel(e)}"
                }
            }
        } else if (fallbackGrouper != null) {
            try {
                val fb = fallbackGrouper.reassign(sessionId)
                groupingSource = if (fb.groups.isEmpty()) GROUPING_RULE_UNKNOWN else GROUPING_RULE_ONLY
            } catch (e: Exception) {
                failures += "group: ${failureLabel(e)}"
            }
        }

        // ④ 查证（可选）
        // 覆盖范围是「本会话所有已经出过点的材料」，不是只有本批（P33）：④ 的 save 会整轮替换
        // ACTIVE 结论，若只看本批，用户补第二份料时第一份算出的矛盾会被静默清空。
        // ②③ 仍然只跑本批，所以这里的范围扩大不会重复调模型出点。
        var findings = 0
        var verifiedComplete = false
        if (verify != null && analysis != null) {
            val allMaterials = materialsOf(sessionId)
            val scope = allMaterials.filter { analysis.loadPoints(it) != null }
            try {
                val result = verify.verifySession(sessionId, allMaterials)
                findings = result.findings.size
                result.skipped.forEach { skip(it, "还没分析出要点，先不查它") }
                result.notices.forEach { skipped += it }
                if (result.unverifiedRefs > 0) {
                    // 未核实 ≠ 丢弃：候选还在，只是出处对不上，用户能自己看原文判断
                    skipped += "另有 ${result.leads.size} 条候选未核实（${result.unverifiedRefs} 处出处对不上原文），没算进丢弃"
                }
                if (result.dropped > 0) {
                    // 丢弃有记录，不改变成功与否
                    skipped += "查证丢弃 ${result.dropped} 条候选（${result.rejectedRefs} 处出处）"
                }
                // A prior truncated read also makes this round incomplete.
                for (material in scope.filter { it.sourceKind == "A11Y_TREE" && it.materialId !in truncated }) {
                    if (viewBuilder.build(material).truncated) truncated += material.materialId
                }
                verifiedComplete = scope.isNotEmpty() && scope.size == allMaterials.size &&
                    skipped.isEmpty() && failures.isEmpty() && truncated.isEmpty() && result.dropped == 0
            } catch (e: EngineFailure) {
                failures += "verify: ${e.code} ${e.message}"
            }
        }

        // ⑤ 减法（可选）
        // E-03：0 findings 也要进 ⑤——六维表里「整组都没写」的维度仍要补缺席点。
        // compare() 自己判断：没有 active findings 也没有缺席草稿时直接返回空，不调模型。
        var points = 0
        if (compare != null) {
            try {
                val result = compare.compare(sessionId, preserveUnmatched = !verifiedComplete)
                points = result.points.size
                if (result.rejections.isNotEmpty()) skipped += "确认点校验丢弃 ${result.rejections.size} 条候选，保留既有待办"
            } catch (e: EngineFailure) {
                failures += "compare: ${e.code} ${e.message}"
            }
        }
        if (compare != null && findings == 0 && verifiedComplete) {
            compare.resolveEmptyRound(sessionId)
        }

        // ⑤.5 提示层（Precaution）：材料之外还该看什么。只加法，失败不阻塞主链路。
        precaution?.let { svc ->
            try {
                svc.generate(sessionId)
                // 结构判官（B 交付）只记问题、不抛错；这里转成全局提示（不含材料号 → JobStatus.notices），
                // 既让人看见「提示层这份内容不能全信」，又不把整条 ⑤ 打成 FAILED。
                if (svc.lastStructureIssues.isNotEmpty()) {
                    skipped += "提示层结构校验：${svc.lastStructureIssues.take(3).joinToString("；")}"
                }
            } catch (e: EngineFailure) {
                failures += "precaution: ${e.code} ${e.message}"
            } catch (e: Exception) {
                failures += "precaution: ${e.javaClass.simpleName}: ${e.message}"
            }
        }

        // ⑥ 归组已前移到 ④ 之前（见上方），这里不再跑第二遍：同一轮里分组只应发生一次。
        val report = PipelineReport(
            jobId = jobId,
            sessionId = sessionId,
            groupingSource = groupingSource,
            viewed = viewed,
            analyzed = analyzed,
            findings = findings,
            points = points,
            skipped = skipped,
            failures = failures,
            truncated = truncated,
        )
        write(report)
        return report
    }

    fun loadReport(jobId: String, sessionId: String): PipelineReport? {
        val file = File(reportDir, "materials/$sessionId/pipeline_$jobId.json")
        if (!file.isFile) return null
        val root = runCatching { JSONObject(file.readText(Charsets.UTF_8)) }.getOrNull() ?: return null
        fun list(key: String) = (0 until (root.optJSONArray(key)?.length() ?: 0))
            .map { root.getJSONArray(key).optString(it) }
        return PipelineReport(
            jobId = root.optString("job_id", jobId),
            sessionId = root.optString("session_id", sessionId),
            groupingSource = root.optString("grouping_source", GROUPING_NONE).ifBlank { GROUPING_NONE },
            viewed = root.optInt("viewed"),
            analyzed = root.optInt("analyzed"),
            findings = root.optInt("findings"),
            points = root.optInt("points"),
            skipped = list("skipped"),
            failures = list("failures"),
            truncated = list("truncated"),
        )
    }

    private fun write(report: PipelineReport) {
        val dir = File(reportDir, "materials/${report.sessionId}")
        dir.mkdirs()
        val target = File(dir, "pipeline_${report.jobId}.json")
        val tmp = File(dir, ".pipeline-${System.nanoTime()}.json")
        tmp.writeText(report.toJson().toString(2), Charsets.UTF_8)
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
    }

    /**
     * 归组失败的 failure 串要保留错误码：否则「模型归组失败且规则兜底也失败」时
     * `EngineApiImpl.codeOf` 找不到 `E_*`，会把模型网络 / 额度错误误报成 `E_INVALID_ACTION`。
     */
    private fun failureLabel(e: Exception): String =
        if (e is EngineFailure) "${e.code} ${e.message.orEmpty()}" else "${e.javaClass.simpleName}: ${e.message.orEmpty()}"

    /** Chat has already sent the picture. Build only the local text/box index, never run analysis. */
    internal suspend fun prepareLocalView(material: Material) {
        persistView(material.sessionId, viewBuilder.build(material))
    }

    /**
     * View 落盘（审查 A05）：A 要看「逐行 + 坐标」时直接读这份，不再跑一次 OCR。
     *
     * 写失败不影响本轮核对——A05 那边会回「还没有识别结果」，但核对结论本身仍然有效。
     * 不在这里抛：为了一张预览图把整条 job 打成 FAILED 不划算。
     */
    private fun persistView(sessionId: String, view: ViewDoc) {
        runCatching {
            val dir = File(reportDir, "views/$sessionId").apply { mkdirs() }
            File(dir, "${view.materialId}.view.json")
                .writeText(view.toJsonString(), Charsets.UTF_8)
            val selectionFile = File(dir, "${view.materialId}.selection.json")
            val visual = view.visualSelection
            if (visual != null) {
                selectionFile.writeText(visual.toJsonString(), Charsets.UTF_8)
            } else if (selectionFile.isFile) {
                selectionFile.delete()
            }
        }
    }
}
