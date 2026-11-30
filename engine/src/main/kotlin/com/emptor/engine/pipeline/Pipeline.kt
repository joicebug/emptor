package com.emptor.engine.pipeline

import com.emptor.engine.analyze.AnalysisService
import com.emptor.engine.compare.CompareService
import com.emptor.engine.group.ProductGrouper
import com.emptor.engine.store.EngineFailure
import com.emptor.engine.store.Material
import com.emptor.engine.verify.VerifyService
import com.emptor.engine.view.ViewBuilder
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
 * 六步串成一条链：**落盘之后**依次跑 ② 建 View、③ 出点、④ 查证、⑤ 减法。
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
    /** 落盘后先归组；null 时不动归属（老测试与不关心分组的场景）。 */
    private val grouper: ProductGrouper? = null,
) {

    suspend fun run(sessionId: String, jobId: String, materialIds: List<String>? = null): PipelineReport {
        // 落盘后先归组：④ 的跨组过滤与跨组表都靠 product_key。
        // 归组失败不静默——进 failures，job 会被标 FAILED。
        val failures = ArrayList<String>()
        if (grouper != null) {
            try {
                grouper.assign(sessionId)
            } catch (e: Exception) {
                failures += "group: ${e.message}"
            }
        }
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

        for (material in targets) {
            // ② 建 View
            try {
                val view = viewBuilder.build(material)
                if (view.truncated) truncated += material.materialId
                viewed++
            } catch (e: EngineFailure) {
                // 没配 OCR 的图片：这不算错，但 A 看到的会是「这份料没分析」
                if (e.code == com.emptor.engine.store.ErrorCode.NO_IMAGE) {
                    // 这句会原样出现在 A 的 JobStatus 里，写人话不写错误码（P38）
                    skip(material.materialId, "图片暂时读不了（这台机器没配 OCR），可以补一份文字说明")
                    continue
                }
                failures += "${material.materialId}: ${e.code} ${e.message}"
                continue
            }

            // ③ 出点（可选）
            val service = analysis ?: continue
            try {
                service.analyze(material)
                analyzed++
            } catch (e: EngineFailure) {
                failures += "${material.materialId}: ${e.code} ${e.message}"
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
        var points = 0
        if (compare != null && findings > 0) {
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

        val report = PipelineReport(
            jobId = jobId,
            sessionId = sessionId,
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
}
