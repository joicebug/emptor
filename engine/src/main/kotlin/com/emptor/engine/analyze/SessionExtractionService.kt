package com.emptor.engine.analyze

import com.emptor.engine.privacy.OutboundMasker
import com.emptor.engine.store.EngineFailure
import com.emptor.engine.store.Material
import com.emptor.engine.view.ViewDoc
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * ③ 的会话级入口（P84，2026-12-08）：**一次请求送同一会话的多份材料**，一次拿回多份 point 文档。
 *
 * 与 [AnalysisService] 的关系：
 * - [AnalysisService] 仍是单材料入口（老链路、单测、补跑一份材料时用它）；
 * - 这里只做「批量编排」——建好的 View 进来，按预算切批、拼 payload、调 [Analyzer.extractBatch]、
 *   再把每份材料的点写回自己的目录。**落盘仍是单材料一份**，所以 ④⑤ 与 A 不用改。
 *
 * 三条口径：
 * 1. 只送**还没出点**的材料（`force` 除外）。已有旧点的材料不重跑，避免补一页就全量重算；
 *    跨材料的信息在 ④ 的 points 里对齐，不需要在抽取阶段重复送一遍。
 * 2. 预算按字符数切批：一批超 [maxPayloadChars] 或图超 [maxImagesPerBatch] 就换批。
 *    某一批失败只影响这一批，其余批照常落盘；失败原因进 [SessionExtractionResult.failures]。
 * 3. 每次出站写 `payload-manifest.json`：送了谁、多少字/图、没送谁、为什么。A 的 job notices 可读。
 *
 * 出站遮盖沿用 [masker]；测试期把 masker 关掉时，这里也自然按未遮盖的 View 出站。
 */
class SessionExtractionService(
    private val materialsDir: File,
    private val analyzer: Analyzer,
    private val masker: OutboundMasker? = null,
    private val visionEnabled: Boolean = true,
    /** 单批字符预算。中文约 1 字 1 token，留出提示词与输出空间后取 6 万。 */
    private val maxPayloadChars: Int = 60_000,
    /** 单批最多带几张图；超出就换批，避免单请求无限膨胀。 */
    private val maxImagesPerBatch: Int = 4,
    /** 单批图片原始 JPEG 字节上限；base64 后约 ×1.33，留出传输余量。 */
    private val maxImageBytesPerBatch: Int = 2_000_000,
    /** 单批最多几份材料；输出 token 预算按这个上限估（6 份 × 多点的回包会撞 16k）。 */
    private val maxMaterialsPerBatch: Int = 4,
    /** 遮盖未实现时是否仍允许发原图。测试期 masker 关闭为 true；正式期传 false。 */
    private val allowRawImages: Boolean = true,
    /** manifest 落盘目录；默认与材料同目录。 */
    private val manifestDir: File = materialsDir,
) {

    data class Batch(
        val materials: List<Material>,
        val views: List<ViewDoc>,
        val images: List<ByteArray>,
        val entries: List<JSONObject>,
        val chars: Int,
        val imageBytes: Int,
    )

    data class Result(
        val analyzed: Int,
        val reused: Int,
        val batches: Int,
        val truncated: List<String> = emptyList(),
        /** 真失败：这一批没出点。Pipeline 会并进 job failures。 */
        val failures: List<String> = emptyList(),
        /** 不算失败、但要让人看见的降级：超预算、缺图、批失败后剩余材料。 */
        val notices: List<String> = emptyList(),
    )

    /**
     * @param items 已建好 View 的材料；调用方负责把 View 的 `truncated` 一起带进来。
     */
    suspend fun analyze(items: List<Pair<Material, ViewDoc>>, force: Boolean = false): Result {
        if (items.isEmpty()) return Result(analyzed = 0, reused = 0, batches = 0)
        val sessionId = items.first().first.sessionId
        val pending = items.filter { force || loadPoints(it.first) == null }
        val reused = items.size - pending.size
        if (pending.isEmpty()) {
            return Result(
                analyzed = 0,
                reused = reused,
                batches = 0,
                truncated = items.filter { it.second.truncated }.map { it.first.materialId },
                notices = listOf("材料都已出过点，本次跳过模型抽取"),
            )
        }

        // masker 真的开着时，原图一律不发（图片遮盖还没实现）；visionEnabled 关掉时也不发。
        val imagesAllowed = visionEnabled && allowRawImages && masker?.isEnabled != true
        val prepared = pending.map { (material, view) ->
            val safe = masker?.prepare(view, material) ?: view
            val policy = if (visionEnabled) {
                ImagePrep.plan(material, imagesAllowed)
            } else {
                ImagePrep.ImagePlan.NONE
            }
            val image = if (policy == ImagePrep.ImagePlan.SEND) {
                ImagePrep.sourceOf(materialsDir, material, imagesAllowed)
                    ?.let { ImagePrep.encodeForBatch(it) }
            } else {
                null
            }
            // 允许发但文件读不到 / 解码失败：plan 落 MISSING，manifest 与 notice 才能区分「策略停发」。
            val plan = if (policy == ImagePrep.ImagePlan.SEND && image == null) {
                ImagePrep.ImagePlan.MISSING
            } else {
                policy
            }
            Prepared(material, safe, image, plan)
        }

        val notices = ArrayList<String>()
        val failures = ArrayList<String>()
        val batches = split(prepared, notices)
        var analyzed = 0
        val failedIds = LinkedHashSet<String>()

        batches.forEachIndexed { index, batch ->
            val payload = payloadOf(sessionId, batch)
            // 传输层失败（读超时 / 连接被掐）不该让这 4 份材料白丢：整批重试一次再记账。
            // 2026-12-17 实测：第 5/10 批 `InterruptedIOException: timeout`，4 份材料没有点，
            // 归组和核对都拿不到它们的证据。解析不合规的重试在 [Analyzer.extractBatch] 里，这里只管网络。
            var attempt = 1
            var docs: List<PointsDoc>? = null
            var lastError: Exception? = null
            while (docs == null) {
                try {
                    docs = analyzer.extractBatch(
                        payload = payload,
                        views = batch.views.associateBy { it.materialId },
                        images = batch.images,
                    )
                } catch (e: kotlinx.coroutines.CancellationException) {
                    // 任务被取消（用户退出会话、切走页面）不是「这批坏了」：不重试、不记账，直接上抛。
                    throw e
                } catch (e: Exception) {
                    if (attempt < MAX_BATCH_ATTEMPTS) {
                        attempt++
                        continue
                    }
                    lastError = e
                    break
                }
            }
            if (docs == null) {
                failedIds += batch.materials.map { it.materialId }
                val error = requireNotNull(lastError)
                val reason = if (error is EngineFailure) {
                    "${error.code} ${error.message}"
                } else {
                    "${error.javaClass.simpleName}: ${error.message}"
                }
                failures += "batch ${index + 1}/${batches.size}: $reason（已重试 ${attempt - 1} 次）"
                return@forEachIndexed
            }
            for (doc in docs) {
                val material = batch.materials.firstOrNull { it.materialId == doc.materialId }
                    ?: continue
                writePoints(material, doc)
                analyzed++
                if (doc.unreadable.isNotEmpty()) {
                    notices += "材料 ${doc.materialId.take(8)} 有 ${doc.unreadable.size} 处看不清，已记在点文件里"
                }
            }
        }

        val suppressedIds = prepared
            .filter { it.plan == ImagePrep.ImagePlan.SUPPRESSED }
            .map { it.material.materialId }
        val missingIds = prepared
            .filter { it.plan == ImagePrep.ImagePlan.MISSING }
            .map { it.material.materialId }
        writeManifest(
            sessionId = sessionId,
            allMaterialIds = items.map { it.first.materialId },
            reused = reused,
            batches = batches,
            failedIds = failedIds,
            suppressedIds = suppressedIds,
            missingImageIds = missingIds,
            notices = notices,
        )
        return Result(
            analyzed = analyzed,
            reused = reused,
            batches = batches.size,
            truncated = items.filter { it.second.truncated }.map { it.first.materialId },
            failures = failures,
            notices = notices,
        )
    }

    private data class Prepared(
        val material: Material,
        val view: ViewDoc,
        val image: ByteArray?,
        val plan: ImagePrep.ImagePlan,
    )

    /** 按字符/图数/图字节/材料数切批；单份材料本身超预算时仍单独成批，并在 notices 里说明。 */
    private fun split(prepared: List<Prepared>, notices: MutableList<String>): List<Batch> {
        val batches = ArrayList<Batch>()
        var current = ArrayList<Prepared>()
        var currentChars = 0
        var currentImages = 0
        var currentImageBytes = 0

        fun flush() {
            if (current.isEmpty()) return
            var imageIndex = 0
            val entries = current.map { item ->
                entryOf(item, if (item.image != null) imageIndex++ else null)
            }
            batches += Batch(
                materials = current.map { it.material },
                views = current.map { it.view },
                images = current.mapNotNull { it.image },
                entries = entries,
                chars = currentChars,
                imageBytes = currentImageBytes,
            )
            current = ArrayList()
            currentChars = 0
            currentImages = 0
            currentImageBytes = 0
        }

        for (item in prepared) {
            val entry = entryOf(item, 0)
            val chars = entry.toString().length
            val images = if (item.image != null) 1 else 0
            val imageBytes = item.image?.size ?: 0
            val overChars = currentChars + chars > maxPayloadChars
            val overImages = currentImages + images > maxImagesPerBatch
            val overBytes = currentImageBytes + imageBytes > maxImageBytesPerBatch
            val overMaterials = current.size + 1 > maxMaterialsPerBatch
            if (current.isNotEmpty() && (overChars || overImages || overBytes || overMaterials)) flush()
            if (chars > maxPayloadChars) {
                notices += "材料 ${item.material.materialId.take(8)} 单份超预算（$chars 字），仍单独送"
            }
            current += item
            currentChars += chars
            currentImages += images
            currentImageBytes += imageBytes
        }
        flush()

        val suppressed = prepared.filter { it.plan == ImagePrep.ImagePlan.SUPPRESSED }
        if (suppressed.isNotEmpty()) {
            notices += "${suppressed.size} 份材料有原图，但遮盖未实现，本轮只送文本（未发图）"
        }
        val missingImages = prepared.filter { it.plan == ImagePrep.ImagePlan.MISSING }
        if (missingImages.isNotEmpty()) {
            notices += "${missingImages.size} 份材料该带图但没读到图（缺截图或压缩失败），已按纯文本送"
        }
        return batches
    }

    private fun entryOf(item: Prepared, imageIndex: Int?): JSONObject = JSONObject().apply {
        put("material_id", item.material.materialId)
        put("page_kind", item.view.pageKind ?: JSONObject.NULL)
        put("provenance", item.view.provenance)
        put("truncated", item.view.truncated)
        // 图片顺序必须与 Batch.images 的顺序一致；没有图的材料不写。
        if (imageIndex != null) put("image_index", imageIndex)
        put("view", item.view.toJson())
    }

    private fun payloadOf(sessionId: String, batch: Batch): JSONObject = JSONObject().apply {
        put("session_id", sessionId)
        put("materials", JSONArray(batch.entries))
    }

    private fun writeManifest(
        sessionId: String,
        allMaterialIds: List<String>,
        reused: Int,
        batches: List<Batch>,
        failedIds: Set<String>,
        suppressedIds: List<String>,
        missingImageIds: List<String>,
        notices: List<String>,
    ) {
        runCatching {
            val dir = File(manifestDir, "materials/$sessionId").apply { mkdirs() }
            val sentIds = batches.flatMap { batch -> batch.materials.map { it.materialId } }.toSet()
            val root = JSONObject()
                .put("session_id", sessionId)
                .put("all_material_ids", JSONArray(allMaterialIds))
                .put("reused_count", reused)
                .put("sent_material_ids", JSONArray(sentIds.toList()))
                .put("failed_material_ids", JSONArray(failedIds.toList()))
                // 有图但被策略拦下（遮盖未实现）——不是缺图，别混进 missing。
                .put("suppressed_material_ids", JSONArray(suppressedIds))
                // 允许发、但采集侧没给图或压缩失败——这才是真缺图。
                .put("missing_image_material_ids", JSONArray(missingImageIds))
                .put("batches", JSONArray(batches.mapIndexed { index, batch ->
                    JSONObject()
                        .put("index", index + 1)
                        .put("material_ids", JSONArray(batch.materials.map { it.materialId }))
                        .put("chars", batch.chars)
                        // 量级估算：中文约 1 字 1 token；图片按 1500 token/张折进去，
                        // 否则 manifest 会把「六张图」报成和纯文本一样。
                        .put("token_estimate", batch.chars / 2 + batch.images.size * 1500)
                        .put("images", batch.images.size)
                        .put("image_bytes", batch.imageBytes)
                }))
                .put("notices", JSONArray(notices))
            File(dir, "payload-manifest.json").writeText(root.toString(2), Charsets.UTF_8)
        }
    }

    private fun loadPoints(material: Material): PointsDoc? {
        val file = pointsFile(material)
        if (!file.isFile) return null
        return PointsDoc.parse(file.readText(Charsets.UTF_8))
    }

    private fun writePoints(material: Material, doc: PointsDoc) {
        val file = pointsFile(material)
        file.parentFile?.mkdirs()
        file.writeText(doc.toJsonString(), Charsets.UTF_8)
    }

    private fun pointsFile(material: Material): File {
        val raw = File(materialsDir, material.rawPath)
        val dir = raw.parentFile ?: materialsDir
        return File(dir, "${material.materialId}.points.json")
    }

    private companion object {
        /** 一批最多试几次：第一次超时后整批再要一次，仍失败才记 failure。 */
        const val MAX_BATCH_ATTEMPTS = 2
    }
}