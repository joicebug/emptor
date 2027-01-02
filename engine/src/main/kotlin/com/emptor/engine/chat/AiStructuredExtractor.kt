package com.emptor.engine.chat

import com.emptor.engine.analyze.ModelClient
import com.emptor.engine.api.AiAskQuestion
import com.emptor.engine.api.AiComparedProduct
import com.emptor.engine.api.AiSpecEntry
import com.emptor.engine.api.BuyerTarget
import com.emptor.engine.api.Intent
import com.emptor.engine.api.MaterialLines
import com.emptor.engine.api.RagChunkType
import com.emptor.engine.api.StructuredCompareSnapshot
import com.emptor.engine.privacy.Redactor
import com.emptor.engine.store.EngineFailure
import com.emptor.engine.store.ErrorCode
import com.emptor.engine.store.Material
import com.emptor.engine.store.MaterialStore
import com.emptor.engine.store.SessionStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.Locale

/**
 * 极简 AI 结构化参数与候选机型提纯器。
 *
 * 设计原则：
 * 1. 不依赖端侧正则硬抠参数或复杂规则分组，直接把本会话已清洗脱敏的材料与用户需求声明一次性交给 AI；
 * 2. AI 负责过滤资讯/跑分文章/URL乱码/二手广告、合并同款机型，输出干净标准数值与待向商家核实的问题；
 * 3. 端侧仅做两件确定性的事：校验每个 `material_id` 真实归属当前会话（防幻觉）+ 按材料指纹落盘缓存（0ms 秒开）。
 */
internal class AiStructuredExtractor(
    private val rootDir: File,
    private val sessions: SessionStore,
    private val materials: MaterialStore,
    private val clientProvider: () -> ModelClient?,
    private val maskingEnabled: Boolean = false,
    private val materialTextOf: (String) -> String? = { null },
    private val materialLinesOf: (String) -> MaterialLines? = { null },
    private val prepareLocalView: suspend (Material) -> Unit = {},
    private val intentOf: (String) -> Intent? = { null },
    private val ragStoreProvider: () -> RagKnowledgeStore? = { null },
    private val buyerTargetOf: (String) -> String = { BuyerTarget.SELF },
    private val clock: () -> Long = System::currentTimeMillis,
) {

    fun loadCached(sessionId: String): StructuredCompareSnapshot? {
        val file = cacheFile(sessionId)
        if (!file.isFile) return null
        val rows = activeMaterials(sessionId)
        val fp = computeFingerprint(sessionId, rows, intentOf(sessionId))
        val parsed = runCatching { decodeSnapshot(JSONObject(file.readText(Charsets.UTF_8))) }.getOrNull()
            ?: return null
        return parsed.copy(
            totalMaterials = rows.size,
            stale = parsed.materialFingerprint != fp,
        )
    }

    suspend fun extract(
        sessionId: String,
        forceRefresh: Boolean = false,
    ): StructuredCompareSnapshot = withContext(Dispatchers.IO) {
        val rows = activeMaterials(sessionId)
        val intent = intentOf(sessionId)
        val fp = computeFingerprint(sessionId, rows, intent)
        val cached = loadCached(sessionId)

        if (!forceRefresh && cached != null && !cached.stale && cached.materialFingerprint == fp) {
            return@withContext cached
        }

        if (rows.isEmpty()) {
            val empty = StructuredCompareSnapshot(
                sessionId = sessionId,
                materialFingerprint = fp,
                totalMaterials = 0,
                ignoredNoiseCount = 0,
                dimensions = emptyList(),
                products = emptyList(),
                askQuestions = emptyList(),
                summaryNote = "当前会话暂无材料，先浏览采集或发图后再提取对比。",
                generatedAt = clock(),
                stale = false,
                processedMaterialIds = emptyList(),
            )
            saveCache(sessionId, empty)
            return@withContext empty
        }

        val validIds = rows.map { it.materialId }.toSet()
        val sessionTitle = sessions.get(sessionId)?.title.orEmpty()
        val buyerTarget = buyerTargetOf(sessionId)

        // 增量合并路径：仅把「已有商品台账 + 本次新增材料」送给 AI，旧商品绝不因截断被挤丢
        val canTryIncremental = !forceRefresh &&
            cached != null &&
            cached.products.isNotEmpty() &&
            cached.processedMaterialIds.isNotEmpty()
        if (canTryIncremental) {
            val prev = cached!!
            val processedSet = prev.processedMaterialIds.toSet()
            val newRows = rows.filter { it.materialId !in processedSet }
            val survivingExisting = filterSurvivingProducts(prev.products, validIds)

            if (newRows.isNotEmpty() && survivingExisting.isNotEmpty()) {
                val (newMaterialsJson, newCleanedPairs, newPreNoise) = buildMaterialsPayload(newRows)
                if (newCleanedPairs.isNotEmpty()) {
                    syncMaterialsToRag(sessionId, sessionTitle, buyerTarget, newCleanedPairs)
                }

                // 新增材料全是壳子噪音：无需调用模型，直接推进指纹与已处理集合
                if (newMaterialsJson.length() == 0) {
                    val updated = prev.copy(
                        materialFingerprint = fp,
                        totalMaterials = rows.size,
                        ignoredNoiseCount = (prev.ignoredNoiseCount + newRows.size).coerceAtMost(rows.size),
                        products = survivingExisting,
                        generatedAt = clock(),
                        stale = false,
                        processedMaterialIds = (prev.processedMaterialIds + newRows.map { it.materialId })
                            .filter { it in validIds }
                            .distinct(),
                    )
                    saveCache(sessionId, updated)
                    return@withContext updated
                }

                val client = clientProvider()
                    ?: throw EngineFailure(ErrorCode.INVALID_ACTION, "尚未配置模型，请先在「我的 → 模型配置」中填写接口参数")

                val requestJson = JSONObject()
                    .put("session_title", sessionTitle)
                    .put("user_intent", encodeIntent(intent))
                    .put("existing_dimensions", JSONArray(prev.dimensions))
                    .put("existing_products", encodeProductsArray(survivingExisting))
                    .put("existing_ask_questions", encodeAskQuestionsArray(prev.askQuestions))
                    .put("new_materials_count", newRows.size)
                    .put("new_materials", newMaterialsJson)

                val rawResponse = client.insight(requestJson.toString(), INCREMENTAL_MERGE_PROMPT)
                val parsed = parseAndValidate(
                    raw = rawResponse,
                    sessionId = sessionId,
                    fingerprint = fp,
                    totalMaterials = rows.size,
                    preFilteredNoise = newPreNoise,
                    validMaterialIds = validIds,
                )

                // 确定性防丢失保底：确保原有 survivingExisting 中每款商品都被完整保留
                val mergedProducts = LinkedHashMap<String, AiComparedProduct>()
                parsed.products.forEach { p ->
                    mergedProducts[normalizeModelKey(p.name)] = p
                }
                survivingExisting.forEach { existing ->
                    val k = normalizeModelKey(existing.name)
                    if (!mergedProducts.containsKey(k)) {
                        mergedProducts[k] = existing
                    }
                }
                val finalProducts = mergedProducts.values.toList()
                    .mapIndexed { idx, p -> p.copy(productId = "ai_prod_${idx + 1}") }

                val newUsedIds = parsed.products.flatMap { it.materialIds }.toSet()
                val newIgnored = newRows.count { it.materialId !in newUsedIds }.coerceAtLeast(newPreNoise)
                val totalIgnored = (prev.ignoredNoiseCount + newIgnored).coerceAtMost(rows.size)
                val processedIds = (prev.processedMaterialIds + newRows.map { it.materialId })
                    .filter { it in validIds }
                    .distinct()

                val finalSummary = parsed.summaryNote.ifBlank {
                    buildString {
                        append("已增量合并 ${finalProducts.size} 款候选商品")
                        if (totalIgnored > 0) append("，累计过滤 $totalIgnored 份噪音")
                    }
                }
                val finalDims = if (parsed.dimensions.isNotEmpty()) parsed.dimensions else prev.dimensions
                val finalAsks = if (parsed.askQuestions.isNotEmpty()) parsed.askQuestions else prev.askQuestions

                val mergedSnapshot = attachBoxes(
                    parsed.copy(
                        dimensions = finalDims,
                        products = finalProducts,
                        askQuestions = finalAsks,
                        ignoredNoiseCount = totalIgnored,
                        summaryNote = finalSummary,
                        processedMaterialIds = processedIds,
                        stale = false,
                    ),
                    rows.associateBy { it.materialId },
                )
                saveCache(sessionId, mergedSnapshot)
                return@withContext mergedSnapshot
            }
        }

        // 全量提纯路径（首次提取 / 手动强制刷新 / 无有效旧台账）
        val client = clientProvider()
            ?: throw EngineFailure(ErrorCode.INVALID_ACTION, "尚未配置模型，请先在「我的 → 模型配置」中填写接口参数")

        val (payloadMaterials, cleanedPairs, preFilteredNoise) = buildMaterialsPayload(rows)
        if (cleanedPairs.isNotEmpty()) {
            syncMaterialsToRag(sessionId, sessionTitle, buyerTarget, cleanedPairs)
        }

        if (payloadMaterials.length() == 0) {
            val empty = StructuredCompareSnapshot(
                sessionId = sessionId,
                materialFingerprint = fp,
                totalMaterials = rows.size,
                ignoredNoiseCount = rows.size,
                dimensions = emptyList(),
                products = emptyList(),
                askQuestions = emptyList(),
                summaryNote = "当前 ${rows.size} 份材料均为系统壳子或无有效商品文本，请补充商品详情页截图或文字。",
                generatedAt = clock(),
                stale = false,
                processedMaterialIds = rows.map { it.materialId },
            )
            saveCache(sessionId, empty)
            return@withContext empty
        }

        val requestJson = JSONObject()
            .put("session_title", sessionTitle)
            .put("user_intent", encodeIntent(intent))
            .put("total_materials_count", rows.size)
            .put("materials", payloadMaterials)

        val rawResponse = client.insight(requestJson.toString(), STRUCTURED_COMPARE_PROMPT)
        val snapshot = attachBoxes(
            parseAndValidate(
                raw = rawResponse,
                sessionId = sessionId,
                fingerprint = fp,
                totalMaterials = rows.size,
                preFilteredNoise = preFilteredNoise,
                validMaterialIds = validIds,
            ).copy(processedMaterialIds = rows.map { it.materialId }),
            rows.associateBy { it.materialId },
        )
        saveCache(sessionId, snapshot)
        snapshot
    }

    /** 为所有带真实 materialId 的价格与参数回查原图像素框 [x1, y1, x2, y2]，支撑原图自动高亮框选。 */
    private suspend fun attachBoxes(
        snapshot: StructuredCompareSnapshot,
        byId: Map<String, Material>,
    ): StructuredCompareSnapshot {
        if (snapshot.products.isEmpty()) return snapshot
        val updatedProducts = snapshot.products.map { prod ->
            val priceMat = prod.priceMaterialId?.let(byId::get)
            val resolvedPriceBox = prod.priceBox ?: priceMat?.let {
                resolveQuoteBox(it, prod.priceQuote, prod.priceLabel)
            }
            val updatedSpecs = LinkedHashMap<String, AiSpecEntry>()
            prod.specs.forEach { (k, entry) ->
                val mat = entry.materialId?.let(byId::get)
                val resolvedBox = if ((entry.status == "CAPTURED" || entry.status == "AMBIGUOUS") && entry.box == null && mat != null) {
                    resolveQuoteBox(mat, entry.quote, entry.value)
                } else {
                    entry.box
                }
                updatedSpecs[k] = if (resolvedBox != entry.box) entry.copy(box = resolvedBox) else entry
            }
            prod.copy(priceBox = resolvedPriceBox, specs = updatedSpecs)
        }
        return snapshot.copy(products = updatedProducts)
    }

    internal suspend fun resolveQuoteBox(
        material: Material,
        quote: String?,
        value: String?,
    ): List<Double>? {
        val targets = buildSearchTokens(quote, value)
        if (targets.isEmpty()) return null
        if (material.sourceKind == MaterialStore.KIND_A11Y_TREE) {
            val rawJson = materialTextOf(material.materialId)
            if (!rawJson.isNullOrBlank()) {
                findBestBoxInA11yJson(rawJson, targets)?.let { return it }
            }
        }
        if (material.sourceKind == MaterialStore.KIND_IMAGE || material.sourceKind == MaterialStore.KIND_A11Y_TREE) {
            val lines = materialLinesOf(material.materialId) ?: run {
                if (material.sourceKind == MaterialStore.KIND_IMAGE) {
                    runCatching { prepareLocalView(material) }
                    materialLinesOf(material.materialId)
                } else null
            }
            if (lines != null) {
                findBestBoxInLines(lines.lines, targets)?.let { return it }
            }
        }
        return null
    }

    private data class PayloadBatch(
        val materialsJson: JSONArray,
        val cleanedPairs: List<Pair<Material, String>>,
        val preFilteredNoise: Int,
    )

    private fun buildMaterialsPayload(targetRows: List<Material>): PayloadBatch {
        val payloadMaterials = JSONArray()
        val cleanedPairs = ArrayList<Pair<Material, String>>()
        var totalChars = 0
        var preFilteredNoise = 0

        // 优先取最新的有效材料，兼顾较早的关键材料，控制总上下文在预算内
        val ordered = targetRows.sortedByDescending { it.seq }
        for (mat in ordered) {
            val readable = buildReadableMaterialBody(mat)
            if (readable.isBlank()) {
                preFilteredNoise++
                continue
            }
            val safeBody = (if (maskingEnabled) Redactor.redact(readable) else readable)
                .take(MAX_CHARS_PER_MATERIAL)
            cleanedPairs.add(mat to safeBody)

            if (payloadMaterials.length() >= MAX_MATERIALS_PER_CALL || totalChars >= MAX_TOTAL_PAYLOAD_CHARS) {
                continue
            }
            totalChars += safeBody.length

            val title = MaterialTextSanitizer.sanitizeContent(materials.titleOf(mat).orEmpty()).take(48)
            payloadMaterials.put(
                JSONObject()
                    .put("material_id", mat.materialId)
                    .put("kind", mat.sourceKind)
                    .put("title", title)
                    .put("content", safeBody),
            )
        }
        return PayloadBatch(payloadMaterials, cleanedPairs, preFilteredNoise)
    }

    private fun syncMaterialsToRag(
        sessionId: String,
        sessionTitle: String,
        buyerTarget: String,
        cleanedMaterials: List<Pair<Material, String>>,
    ) {
        val rag = ragStoreProvider() ?: return
        val chunks = cleanedMaterials.mapNotNull { (mat, safeBody) ->
            if (safeBody.length < 8) return@mapNotNull null
            val rawTitle = materials.titleOf(mat).orEmpty().ifBlank { sessionTitle }
            val cleanTitle = MaterialTextSanitizer.normalizeSessionTitle(rawTitle, safeBody, mat.capturedAt)
            StoredRagChunk(
                chunkId = "mat_${sessionId}_${mat.materialId}",
                planId = sessionId,
                materialId = mat.materialId,
                buyerTarget = buyerTarget,
                chunkType = RagChunkType.MATERIAL_RAW,
                title = cleanTitle,
                content = safeBody.take(500),
                createdAt = mat.capturedAt.takeIf { it > 0L } ?: clock(),
            )
        }
        if (chunks.isEmpty()) return
        runCatching { rag.upsertAll(chunks) }
    }

    private fun filterSurvivingProducts(
        existing: List<AiComparedProduct>,
        validIds: Set<String>,
    ): List<AiComparedProduct> = existing.mapNotNull { prod ->
        val validMids = prod.materialIds.filter { it in validIds }
        if (validMids.isEmpty()) return@mapNotNull null
        val priceValid = prod.priceMaterialId != null && prod.priceMaterialId in validIds
        val survivingSpecs = LinkedHashMap<String, AiSpecEntry>()
        prod.specs.forEach { (k, v) ->
            val midOk = v.materialId == null || v.materialId in validIds
            if (midOk) {
                survivingSpecs[k] = v
            } else {
                survivingSpecs[k] = AiSpecEntry(null, "MISSING")
            }
        }
        prod.copy(
            priceYuan = if (priceValid) prod.priceYuan else null,
            priceLabel = if (priceValid) prod.priceLabel else null,
            priceMaterialId = if (priceValid) prod.priceMaterialId else null,
            priceQuote = if (priceValid) prod.priceQuote else null,
            specs = survivingSpecs,
            materialIds = validMids,
        )
    }

    private fun encodeIntent(intent: Intent?): JSONObject = JSONObject().apply {
        put("purpose", intent?.purpose.orEmpty())
        put("budget_yuan", intent?.budgetMinor?.let { it / 100.0 } ?: JSONObject.NULL)
        put("required_conditions", JSONArray(intent?.requiredConditions.orEmpty()))
    }

    private fun activeMaterials(sessionId: String): List<Material> =
        materials.bySession(sessionId)
            .filter { it.state != MaterialStore.STATE_DELETED }
            .sortedBy { it.seq }

    private fun buildReadableMaterialBody(mat: Material): String {
        val rawText = materialTextOf(mat.materialId)
        val expanded = if (!rawText.isNullOrBlank()) {
            extractReadableText(rawText)
        } else {
            materialLinesOf(mat.materialId)?.lines.orEmpty()
                .map { it.text.trim() }
                .filter { it.isNotBlank() }
                .joinToString("\n")
        }
        val cleaned = MaterialTextSanitizer.sanitizeContent(expanded)
        if (cleaned.length < 4) return ""
        return cleaned
    }

    private fun computeFingerprint(sessionId: String, rows: List<Material>, intent: Intent?): String {
        val sb = StringBuilder()
        sb.append("v1|").append(sessionId).append('|')
        sb.append(sessions.get(sessionId)?.title.orEmpty()).append('|')
        sb.append(intent?.purpose.orEmpty()).append('|')
        sb.append(intent?.budgetMinor?.toString().orEmpty()).append('|')
        sb.append(intent?.requiredConditions.orEmpty().joinToString(",")).append('|')
        rows.forEach { m ->
            sb.append(m.materialId).append(':').append(m.seq).append(':').append(m.state).append(';')
        }
        val digest = MessageDigest.getInstance("SHA-256").digest(sb.toString().toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(24)
    }

    internal fun parseAndValidate(
        raw: String,
        sessionId: String,
        fingerprint: String,
        totalMaterials: Int,
        preFilteredNoise: Int,
        validMaterialIds: Set<String>,
    ): StructuredCompareSnapshot {
        val json = extractJsonObject(raw)
            ?: throw EngineFailure(ErrorCode.SCHEMA_INVALID, "AI 返回的结构化对比内容格式无效，请重试")

        val rawDims = json.optJSONArray("dimensions")
        val dims = LinkedHashSet<String>()
        if (rawDims != null) {
            for (i in 0 until rawDims.length()) {
                val d = cleanShortLabel(rawDims.optString(i), 10)
                if (d.isNotBlank() && d != "价格" && d != "售价" && d != "到手价") {
                    dims.add(d)
                }
            }
        }

        val productsByKey = LinkedHashMap<String, AiComparedProduct>()
        val usedMaterialIds = LinkedHashSet<String>()
        val rawProducts = json.optJSONArray("products")
        if (rawProducts != null) {
            for (i in 0 until rawProducts.length()) {
                val item = rawProducts.optJSONObject(i) ?: continue
                val cleanName = cleanProductName(item.optString("name")) ?: continue
                val normKey = normalizeModelKey(cleanName)

                // 价格强类型校验：绝不接受非数字废话
                val rawPrice = item.opt("price_yuan")
                val priceYuan = parsePositiveDouble(rawPrice)?.takeIf { it in 0.01..999_999.0 }
                val rawPriceMid = item.optString("price_material_id").trim().takeIf { it in validMaterialIds }
                val validPrice = if (priceYuan != null && rawPriceMid != null) priceYuan else null
                val priceLabel = validPrice?.let { formatYuan(it) }
                val priceQuote = if (validPrice != null) {
                    cleanShortLabel(item.optString("price_quote"), 48).ifBlank { priceLabel }
                } else null

                val unitQty = parsePositiveDouble(item.opt("unit_basis_qty"))?.takeIf { it > 0.0 && it < 1_000_000.0 }
                val unitLabel = cleanShortLabel(item.optString("unit_basis_unit"), 6).takeIf { it.isNotBlank() }

                val matIds = LinkedHashSet<String>()
                if (rawPriceMid != null) matIds.add(rawPriceMid)
                val rawMatIds = item.optJSONArray("material_ids")
                if (rawMatIds != null) {
                    for (j in 0 until rawMatIds.length()) {
                        val mid = rawMatIds.optString(j).trim()
                        if (mid in validMaterialIds) matIds.add(mid)
                    }
                }

                val specs = LinkedHashMap<String, AiSpecEntry>()
                val rawSpecs = item.optJSONObject("specs")
                if (rawSpecs != null) {
                    val keys = rawSpecs.keys()
                    while (keys.hasNext()) {
                        val k = cleanShortLabel(keys.next(), 10)
                        if (k.isBlank() || k == "价格") continue
                        val specObj = rawSpecs.optJSONObject(k)
                        val entry = parseSpecEntry(specObj, rawSpecs.optString(k), validMaterialIds)
                        if (entry != null) {
                            specs[k] = entry
                            entry.materialId?.let { matIds.add(it) }
                            if (dims.size < 6) dims.add(k)
                        }
                    }
                }

                // 必须至少关联 1 份当前会话真实材料，彻底杜绝 AI 凭空捏造商品
                if (matIds.isEmpty()) continue
                usedMaterialIds.addAll(matIds)

                val candidate = AiComparedProduct(
                    productId = "ai_prod_${productsByKey.size + 1}",
                    name = cleanName,
                    priceYuan = validPrice,
                    priceLabel = priceLabel,
                    priceMaterialId = if (validPrice != null) rawPriceMid else null,
                    priceQuote = priceQuote,
                    unitBasisQty = if (unitQty != null && unitLabel != null) unitQty else null,
                    unitBasisUnit = if (unitQty != null && unitLabel != null) unitLabel else null,
                    specs = specs,
                    materialIds = matIds.toList(),
                )

                val existing = productsByKey[normKey]
                if (existing == null) {
                    productsByKey[normKey] = candidate
                } else {
                    // 同款二次归并：优先级 CAPTURED > AMBIGUOUS > MISSING
                    val mergedSpecs = LinkedHashMap(existing.specs)
                    candidate.specs.forEach { (k, v) ->
                        val cur = mergedSpecs[k]
                        val curRank = specStatusRank(cur)
                        val newRank = specStatusRank(v)
                        if (cur == null || newRank > curRank || (newRank == curRank && cur.riskNote.isNullOrBlank() && !v.riskNote.isNullOrBlank())) {
                            mergedSpecs[k] = v
                        }
                    }
                    productsByKey[normKey] = existing.copy(
                        priceYuan = existing.priceYuan ?: candidate.priceYuan,
                        priceLabel = existing.priceLabel ?: candidate.priceLabel,
                        priceMaterialId = existing.priceMaterialId ?: candidate.priceMaterialId,
                        priceQuote = existing.priceQuote ?: candidate.priceQuote,
                        unitBasisQty = existing.unitBasisQty ?: candidate.unitBasisQty,
                        unitBasisUnit = existing.unitBasisUnit ?: candidate.unitBasisUnit,
                        specs = mergedSpecs,
                        materialIds = (existing.materialIds + candidate.materialIds).distinct(),
                    )
                }
            }
        }

        val finalDims = dims.take(5)
        val questions = ArrayList<AiAskQuestion>()
        val seenQuestions = HashSet<String>()
        val rawAsks = json.optJSONArray("ask_questions")
        if (rawAsks != null) {
            for (i in 0 until rawAsks.length()) {
                val obj = rawAsks.optJSONObject(i) ?: continue
                val q = cleanShortLabel(obj.optString("question"), 80)
                if (q.length < 4) continue
                val dedupKey = q.lowercase(Locale.ROOT).replace(Regex("""[\s？?。！!]"""), "")
                if (!seenQuestions.add(dedupKey)) continue
                val prodName = cleanShortLabel(obj.optString("product_name"), 24)
                val why = cleanShortLabel(obj.optString("why"), 48)
                val mid = obj.optString("material_id").trim().takeIf { it in validMaterialIds }
                questions.add(AiAskQuestion(prodName, q, why, mid))
                if (questions.size >= 8) break
            }
        }

        val aiIgnored = json.optInt("ignored_noise_count", 0).coerceAtLeast(0)
        val computedIgnored = (totalMaterials - usedMaterialIds.size).coerceAtLeast(preFilteredNoise)
        val ignoredCount = maxOf(aiIgnored, computedIgnored).coerceAtMost(totalMaterials)

        val rawSummary = cleanShortLabel(json.optString("summary_note"), 80)
        val summaryNote = rawSummary.ifBlank {
            if (productsByKey.isEmpty()) {
                "已筛查 $totalMaterials 份材料，暂未识别出明确的商品报价页，建议补充商品详情页截图。"
            } else {
                buildString {
                    append("已由 AI 提纯 ${productsByKey.size} 款候选商品")
                    if (ignoredCount > 0) append("，自动过滤 $ignoredCount 份资讯与推荐噪音")
                }
            }
        }

        return StructuredCompareSnapshot(
            sessionId = sessionId,
            materialFingerprint = fingerprint,
            totalMaterials = totalMaterials,
            ignoredNoiseCount = ignoredCount,
            dimensions = finalDims,
            products = productsByKey.values.toList(),
            askQuestions = questions,
            summaryNote = summaryNote,
            generatedAt = clock(),
            stale = false,
        )
    }

    private fun parseSpecEntry(
        obj: JSONObject?,
        fallbackText: String?,
        validMaterialIds: Set<String>,
    ): AiSpecEntry? {
        if (obj == null) {
            // 纯字符串没有 material_id 引用时，绝不标为已采集（防幻觉）
            val t = cleanSpecValue(fallbackText)
            return if (t == null) AiSpecEntry(null, "MISSING") else null
        }
        val rawValue = cleanSpecValue(obj.optString("value"))
        val mid = obj.optString("material_id").trim().takeIf { it in validMaterialIds }
        val quote = cleanShortLabel(obj.optString("quote"), 64).takeIf { it.isNotBlank() }
        val statusRaw = obj.optString("status").trim().uppercase(Locale.ROOT)
        val riskNote = cleanShortLabel(obj.optString("risk_note"), 56).takeIf { it.isNotBlank() }
        // 强约束：CAPTURED / AMBIGUOUS 必须绑定真实 material_id，否则降级为 MISSING
        return when {
            !rawValue.isNullOrBlank() && mid != null && statusRaw == "AMBIGUOUS" -> AiSpecEntry(
                value = rawValue,
                status = "AMBIGUOUS",
                materialId = mid,
                quote = quote ?: rawValue,
                riskNote = riskNote,
            )
            !rawValue.isNullOrBlank() && mid != null && statusRaw != "MISSING" -> AiSpecEntry(
                value = rawValue,
                status = "CAPTURED",
                materialId = mid,
                quote = quote ?: rawValue,
                riskNote = null,
            )
            else -> AiSpecEntry(
                value = null,
                status = "MISSING",
                materialId = mid,
                quote = null,
                riskNote = riskNote,
            )
        }
    }

    private fun specStatusRank(entry: AiSpecEntry?): Int = when {
        entry == null -> -1
        entry.status == "CAPTURED" && !entry.value.isNullOrBlank() -> 2
        entry.status == "AMBIGUOUS" && !entry.value.isNullOrBlank() -> 1
        else -> 0
    }

    private fun saveCache(sessionId: String, snapshot: StructuredCompareSnapshot) {
        val file = cacheFile(sessionId)
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeText(encodeSnapshot(snapshot).toString(2), Charsets.UTF_8)
        if (file.exists()) file.delete()
        if (!tmp.renameTo(file)) {
            file.writeText(tmp.readText(Charsets.UTF_8), Charsets.UTF_8)
            tmp.delete()
        }
    }

    private fun cacheFile(sessionId: String): File =
        File(File(File(rootDir, "sessions"), sessionId), "ai_compare_specs.json")

    private fun encodeProductsArray(products: List<AiComparedProduct>): JSONArray = JSONArray().apply {
        products.forEach { p ->
            put(
                JSONObject().apply {
                    put("product_id", p.productId)
                    put("name", p.name)
                    put("price_yuan", p.priceYuan ?: JSONObject.NULL)
                    put("price_label", p.priceLabel ?: JSONObject.NULL)
                    put("price_material_id", p.priceMaterialId ?: JSONObject.NULL)
                    put("price_quote", p.priceQuote ?: JSONObject.NULL)
                    put("price_box", encodeBox(p.priceBox))
                    put("unit_basis_qty", p.unitBasisQty ?: JSONObject.NULL)
                    put("unit_basis_unit", p.unitBasisUnit ?: JSONObject.NULL)
                    put("material_ids", JSONArray(p.materialIds))
                    put(
                        "specs",
                        JSONObject().apply {
                            p.specs.forEach { (k, v) ->
                                put(
                                    k,
                                    JSONObject().apply {
                                        put("value", v.value ?: JSONObject.NULL)
                                        put("status", v.status)
                                        put("material_id", v.materialId ?: JSONObject.NULL)
                                        put("quote", v.quote ?: JSONObject.NULL)
                                        put("box", encodeBox(v.box))
                                        put("source_url", v.sourceUrl ?: JSONObject.NULL)
                                        put("source_title", v.sourceTitle ?: JSONObject.NULL)
                                        put("risk_note", v.riskNote ?: JSONObject.NULL)
                                    },
                                )
                            }
                        },
                    )
                },
            )
        }
    }

    private fun encodeAskQuestionsArray(questions: List<AiAskQuestion>): JSONArray = JSONArray().apply {
        questions.forEach { q ->
            put(
                JSONObject().apply {
                    put("product_name", q.productName)
                    put("question", q.question)
                    put("why", q.why)
                    put("material_id", q.materialId ?: JSONObject.NULL)
                },
            )
        }
    }

    private fun encodeSnapshot(s: StructuredCompareSnapshot): JSONObject = JSONObject().apply {
        put("schema_version", 2)
        put("session_id", s.sessionId)
        put("material_fingerprint", s.materialFingerprint)
        put("total_materials", s.totalMaterials)
        put("ignored_noise_count", s.ignoredNoiseCount)
        put("dimensions", JSONArray(s.dimensions))
        put("summary_note", s.summaryNote)
        put("generated_at", s.generatedAt)
        put("processed_material_ids", JSONArray(s.processedMaterialIds))
        put("products", encodeProductsArray(s.products))
        put("ask_questions", encodeAskQuestionsArray(s.askQuestions))
    }

    private fun decodeSnapshot(o: JSONObject): StructuredCompareSnapshot {
        val dims = ArrayList<String>()
        o.optJSONArray("dimensions")?.let { arr ->
            for (i in 0 until arr.length()) dims.add(arr.optString(i))
        }
        val products = ArrayList<AiComparedProduct>()
        o.optJSONArray("products")?.let { arr ->
            for (i in 0 until arr.length()) {
                val p = arr.optJSONObject(i) ?: continue
                val specs = LinkedHashMap<String, AiSpecEntry>()
                p.optJSONObject("specs")?.let { sp ->
                    val keys = sp.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val v = sp.optJSONObject(k) ?: continue
                        specs[k] = AiSpecEntry(
                            value = v.optString("value").takeIf { it.isNotBlank() && it != "null" },
                            status = v.optString("status", "MISSING"),
                            materialId = v.optString("material_id").takeIf { it.isNotBlank() && it != "null" },
                            quote = v.optString("quote").takeIf { it.isNotBlank() && it != "null" },
                            box = decodeBox(v.optJSONArray("box")),
                            sourceUrl = v.optString("source_url").takeIf { it.isNotBlank() && it != "null" },
                            sourceTitle = v.optString("source_title").takeIf { it.isNotBlank() && it != "null" },
                            riskNote = v.optString("risk_note").takeIf { it.isNotBlank() && it != "null" },
                        )
                    }
                }
                val mids = ArrayList<String>()
                p.optJSONArray("material_ids")?.let { ma ->
                    for (j in 0 until ma.length()) mids.add(ma.optString(j))
                }
                products.add(
                    AiComparedProduct(
                        productId = p.optString("product_id", "ai_prod_${i + 1}"),
                        name = p.optString("name"),
                        priceYuan = if (p.isNull("price_yuan")) null else p.optDouble("price_yuan").takeIf { !it.isNaN() },
                        priceLabel = p.optString("price_label").takeIf { it.isNotBlank() && it != "null" },
                        priceMaterialId = p.optString("price_material_id").takeIf { it.isNotBlank() && it != "null" },
                        priceQuote = p.optString("price_quote").takeIf { it.isNotBlank() && it != "null" },
                        priceBox = decodeBox(p.optJSONArray("price_box")),
                        unitBasisQty = if (p.isNull("unit_basis_qty")) null else p.optDouble("unit_basis_qty").takeIf { !it.isNaN() },
                        unitBasisUnit = p.optString("unit_basis_unit").takeIf { it.isNotBlank() && it != "null" },
                        specs = specs,
                        materialIds = mids,
                    ),
                )
            }
        }
        val asks = ArrayList<AiAskQuestion>()
        o.optJSONArray("ask_questions")?.let { arr ->
            for (i in 0 until arr.length()) {
                val q = arr.optJSONObject(i) ?: continue
                asks.add(
                    AiAskQuestion(
                        productName = q.optString("product_name"),
                        question = q.optString("question"),
                        why = q.optString("why"),
                        materialId = q.optString("material_id").takeIf { it.isNotBlank() && it != "null" },
                    ),
                )
            }
        }
        val processedIds = ArrayList<String>()
        o.optJSONArray("processed_material_ids")?.let { arr ->
            for (i in 0 until arr.length()) {
                val id = arr.optString(i).trim()
                if (id.isNotBlank()) processedIds.add(id)
            }
        }
        return StructuredCompareSnapshot(
            sessionId = o.optString("session_id"),
            materialFingerprint = o.optString("material_fingerprint"),
            totalMaterials = o.optInt("total_materials", 0),
            ignoredNoiseCount = o.optInt("ignored_noise_count", 0),
            dimensions = dims,
            products = products,
            askQuestions = asks,
            summaryNote = o.optString("summary_note"),
            generatedAt = o.optLong("generated_at", 0L),
            stale = false,
            processedMaterialIds = processedIds,
        )
    }

    companion object {
        private const val MAX_MATERIALS_PER_CALL = 60
        private const val MAX_CHARS_PER_MATERIAL = 650
        private const val MAX_TOTAL_PAYLOAD_CHARS = 32_000

        private val JSON_BLOCK_REGEX = Regex("""```(?:json)?\s*(\{[\s\S]*\})\s*```""")
        private val RANDOM_TOKEN_REGEX = Regex("""^(?=[A-Za-z0-9_-]{8,}$)(?=.*[a-z])(?=.*[A-Z])(?=.*\d)[A-Za-z0-9_-]+$""")
        private val HEX_HASH_REGEX = Regex("""(?i)^[0-9a-f]{10,}(?:\.\w+)?$""")
        private val NOISE_VALUE_REGEX = Regex("""(?i)(?:二手|95成新|99成新|9成新|价格暴涨|跑分成绩|爆料|曝光|渲染图|塞进了|"cls"|"box"|android\.widget)""")

        internal fun extractReadableText(raw: String): String {
            val trimmed = raw.trim()
            if (!trimmed.startsWith("{")) return trimmed
            val out = ArrayList<String>()
            val seen = LinkedHashSet<String>()
            runCatching {
                val root = JSONObject(trimmed)
                fun walk(node: Any?) {
                    when (node) {
                        is JSONObject -> {
                            listOf("title", "text", "desc", "contentDescription").forEach { key ->
                                val v = node.optString(key).trim()
                                if (v.length >= 2 && !v.startsWith("android.") && seen.add(v)) {
                                    out.add(v)
                                }
                            }
                            node.optJSONObject("root")?.let { walk(it) }
                            node.optJSONArray("children")?.let { walk(it) }
                            node.optJSONArray("nodes")?.let { walk(it) }
                            node.optJSONArray("lines")?.let { walk(it) }
                        }
                        is JSONArray -> {
                            for (i in 0 until node.length()) walk(node.opt(i))
                        }
                    }
                }
                walk(root)
            }
            return if (out.isNotEmpty()) out.joinToString("\n") else ""
        }

        internal fun extractJsonObject(raw: String): JSONObject? {
            val trimmed = raw.trim()
            runCatching { return JSONObject(trimmed) }
            JSON_BLOCK_REGEX.find(trimmed)?.groupValues?.getOrNull(1)?.let { body ->
                runCatching { return JSONObject(body) }
            }
            val start = trimmed.indexOf('{')
            val end = trimmed.lastIndexOf('}')
            if (start >= 0 && end > start) {
                runCatching { return JSONObject(trimmed.substring(start, end + 1)) }
            }
            return null
        }

        internal fun cleanProductName(raw: String?): String? {
            val s = MaterialTextSanitizer.sanitizeContent(raw.orEmpty())
                .replace(Regex("""【[^】]*】"""), " ")
                .replace(Regex("""\s+"""), " ")
                .trim(' ', '-', '·', '|', '"', '\'')
                .take(28)
            if (s.length < 2) return null
            if (RANDOM_TOKEN_REGEX.matches(s) || HEX_HASH_REGEX.matches(s)) return null
            if (MaterialTextSanitizer.isPlaceholderTitle(s)) return null
            if (NOISE_VALUE_REGEX.containsMatchIn(s)) return null
            return s
        }

        internal fun cleanSpecValue(raw: String?): String? {
            if (raw.isNullOrBlank()) return null
            val t = raw.trim()
            if (t.equals("null", true) || t in setOf("待确认", "未知", "未提及", "暂无", "-", "—", "N/A")) return null
            // 先在原始文本上拦截二手/新闻/乱码/JSON 噪声，避免剥离【】后残留残词
            if (NOISE_VALUE_REGEX.containsMatchIn(t)) return null
            val cleaned = MaterialTextSanitizer.sanitizeContent(t)
                .replace(Regex("""【[^】]*】"""), " ")
                .replace(Regex("""\s+"""), " ")
                .trim()
                .take(28)
            if (cleaned.isBlank() || NOISE_VALUE_REGEX.containsMatchIn(cleaned)) return null
            return cleaned
        }

        private fun cleanShortLabel(raw: String?, maxLen: Int): String =
            MaterialTextSanitizer.sanitizeContent(raw.orEmpty())
                .replace(Regex("""\s+"""), " ")
                .trim()
                .take(maxLen)

        private fun normalizeModelKey(name: String): String =
            name.lowercase(Locale.ROOT)
                .replace("红米", "redmi")
                .replace("小米", "xiaomi")
                .replace(Regex("""[\s\-_·/（）()]+"""), "")

        private fun parsePositiveDouble(raw: Any?): Double? = when (raw) {
            is Number -> raw.toDouble().takeIf { !it.isNaN() && !it.isInfinite() && it > 0.0 }
            is String -> raw.trim().removePrefix("¥").removePrefix("￥").removeSuffix("元").trim()
                .toDoubleOrNull()?.takeIf { !it.isNaN() && !it.isInfinite() && it > 0.0 }
            else -> null
        }

        private fun encodeBox(box: List<Double>?): Any =
            if (box != null && box.size == 4 && box.all { it.isFinite() } && box[2] > box[0] && box[3] > box[1]) {
                JSONArray(box)
            } else {
                JSONObject.NULL
            }

        private fun decodeBox(arr: JSONArray?): List<Double>? {
            if (arr == null || arr.length() != 4) return null
            val vals = List(4) { i -> arr.optDouble(i, Double.NaN) }
            return if (vals.all { it.isFinite() } && vals[2] > vals[0] && vals[3] > vals[1] && vals[0] >= 0.0 && vals[1] >= 0.0) {
                vals
            } else {
                null
            }
        }

        private fun normalizeForMatch(raw: String): String =
            raw.lowercase(Locale.ROOT)
                .replace("￥", "¥")
                .replace(Regex("""[\s·.,，。；;:：/|丨()（）\[\]【】!！?？"'`]+"""), "")

        private fun buildSearchTokens(quote: String?, value: String?): List<String> {
            val out = LinkedHashSet<String>()
            listOfNotNull(value, quote).forEach { raw ->
                val cleaned = raw.trim()
                val norm = normalizeForMatch(cleaned)
                if (norm.length >= 2) out.add(norm)
                // 提取核心数字/规格词作为次级精确锚点（如 207.4 / 170° / 8GB+512GB / 9000mAh）
                Regex("""(?i)(?:\d+(?:\.\d+)?\s*(?:gb|tb|mah|w|hz|英寸|°|度|天|年|元)|¥\d+(?:\.\d+)?|\d+(?:\.\d+))""")
                    .findAll(cleaned)
                    .forEach { m ->
                        val t = normalizeForMatch(m.value)
                        if (t.length >= 2) out.add(t)
                    }
            }
            return out.toList()
        }

        internal fun findBestBoxInA11yJson(rawJson: String, targets: List<String>): List<Double>? {
            val normTargets = targets.map(::normalizeForMatch).filter { it.length >= 2 }
            if (normTargets.isEmpty()) return null
            val root = runCatching { JSONObject(rawJson.trim()) }.getOrNull() ?: return null
            var bestBox: List<Double>? = null
            var bestScore = -1
            var bestArea = Double.MAX_VALUE

            fun evaluate(text: String, desc: String, box: List<Double>?) {
                if (box == null) return
                val combined = normalizeForMatch("$text $desc")
                if (combined.length < 2) return
                var score = 0
                normTargets.forEachIndexed { idx, tok ->
                    if (combined.contains(tok)) {
                        score = maxOf(score, (100 - idx * 10).coerceAtLeast(10) + tok.length)
                    }
                }
                if (score <= 0) return
                val area = (box[2] - box[0]) * (box[3] - box[1])
                if (score > bestScore || (score == bestScore && area < bestArea)) {
                    bestScore = score
                    bestArea = area
                    bestBox = box
                }
            }

            fun walk(node: Any?) {
                when (node) {
                    is JSONObject -> {
                        val text = node.optString("text")
                        val desc = node.optString("desc").ifBlank { node.optString("contentDescription") }
                        val box = decodeBox(node.optJSONArray("box"))
                        if (text.isNotBlank() || desc.isNotBlank()) evaluate(text, desc, box)
                        node.optJSONObject("root")?.let(::walk)
                        node.optJSONArray("children")?.let(::walk)
                        node.optJSONArray("nodes")?.let(::walk)
                    }
                    is JSONArray -> {
                        for (i in 0 until node.length()) walk(node.opt(i))
                    }
                }
            }
            walk(root)
            return bestBox
        }

        internal fun findBestBoxInLines(
            lines: List<com.emptor.engine.api.MaterialLine>,
            targets: List<String>,
        ): List<Double>? {
            val normTargets = targets.map(::normalizeForMatch).filter { it.length >= 2 }
            if (normTargets.isEmpty()) return null
            var bestBox: List<Double>? = null
            var bestScore = -1
            var bestArea = Double.MAX_VALUE
            for (line in lines) {
                val box = line.box ?: continue
                if (box.size != 4 || !box.all { it.isFinite() } || box[2] <= box[0] || box[3] <= box[1]) continue
                val norm = normalizeForMatch(line.text)
                if (norm.length < 2) continue
                var score = 0
                normTargets.forEachIndexed { idx, tok ->
                    if (norm.contains(tok)) {
                        score = maxOf(score, (100 - idx * 10).coerceAtLeast(10) + tok.length)
                    }
                }
                if (score <= 0) continue
                val area = (box[2] - box[0]) * (box[3] - box[1])
                if (score > bestScore || (score == bestScore && area < bestArea)) {
                    bestScore = score
                    bestArea = area
                    bestBox = box
                }
            }
            return bestBox
        }

        private fun formatYuan(value: Double): String {
            val rounded = kotlin.math.round(value * 100.0) / 100.0
            return if (rounded % 1.0 == 0.0) "¥${rounded.toLong()}" else "¥${String.format(Locale.US, "%.2f", rounded)}"
        }

        private const val STRUCTURED_COMPARE_PROMPT = """你是「交易有据」的结构化商品参数提纯引擎。
你的唯一任务：阅读用户本会话采集到的全部材料，按用户关注的需求，提纯出干净、准确、可溯源的商品对比表和待向商家核实的问题。

【硬性纪律——必须 100% 遵守】
1. 严格去噪：彻底忽略资讯新闻、跑分爆料、标题党文章（如“XX价格暴涨”“XX跑分成绩曝光”）、乱码短链/随机字母数字串（如 A1nMGss8SdGe）、二手闲置推荐流（如“二手95成新”）、与用户目标品类无关的推荐广告。不要把它们建成商品，也不要从它们里抠参数！
2. 同款合并：把同一款机型的不同写法（例如 “Note17Pro” 与 “红米 Note 17 Pro”）合并为一个标准、简洁的商品名称（不超过 22 字），通常保留 1～6 款真正有对比价值的候选商品。
3. 参数值必须干净精炼：只写标准数值或简短规格词（如 “8GB+256GB”、“9000mAh”、“6.78英寸 OLED”、“5年质保”），绝不照抄一整句评测口水话（如“塞进了9000mAh”）。材料里没写清楚的参数，value 填 null，status 填 "MISSING"，绝不瞎猜！
4. 真实引用防幻觉：每一条价格和每一个 status="CAPTURED"/"AMBIGUOUS" 的参数，都必须填写真实出现在输入 materials 里的 material_id 和对应的简短原文依据 quote。找不到真实 material_id 就必须填 null + "MISSING"。
5. 表述模糊与价位带风险体检（极其关键）：
   - 当商详只写了宽泛营销形容词、缺少可验证硬指标时（例如：椅子的“加厚防爆气压杆”未写 SGS/TUV 等级、“高弹透气网布/高密度海绵”未写尼龙/涤纶或原生定型棉、“精钢脚”未写厚度；日化未写核心成分浓度；数码未写全新国行/质保年限），**严禁标为 "CAPTURED"**，必须标为 `"status": "AMBIGUOUS"`，`value` 保留简短原文词（≤14字），并在 `"risk_note"` 中写 1 句 ≤36 字的客观核查提醒（结合当前实付价位与品类常识，说明原文缺了什么指标及建议核实什么）。
   - **措辞红线**：`risk_note` 和 `ask_questions` 严禁对商家或商品定性为“劣质/假货/骗局/偷工减料/有质量缺陷”，只用客观句式（如“未注明SGS气压杆等级，该价位常见二级或无标杆，建议核实钢印”）。
   - 明确写清了具体数值、材质成分或认证等级的参数（如“1450ppm高氟”、“8GB+256GB”、“SGS四级气杆”）正常标为 `"CAPTURED"`，`risk_note` 填 null。
6. price_yuan 必须是纯数字（人民币元），仅认明确的商品售价/到手价/券后价，绝不把型号数字或新闻里的涨幅当成价格。
7. dimensions 给出 2～4 个最贴合用户需求与品类的核心对比维度（不包含“价格”，例如手机用 ["容量","电池","屏幕"]，椅子用 ["气压杆","面料/坐垫","腰托/承重"]）。
8. ask_questions 汇总 1～5 条最值得直接发给商家客服核实的问题，**优先把 AMBIGUOUS 高风险项和关键安全/售后 MISSING 项排在最前**，写成只能回答“有/无”或具体数值的是非/数字题，封死模糊敷衍空间。
9. 只输出一个合法 JSON 对象，不要包含任何多余说明文字。

【输出 JSON 格式】
{
  "dimensions": ["气压杆", "面料/坐垫", "质保"],
  "ignored_noise_count": 3,
  "summary_note": "已提纯 1 款候选商品，识别 2 项表述偏泛待核实",
  "products": [
    {
      "name": "示例人体工学椅",
      "price_yuan": 278,
      "price_material_id": "mt_0003",
      "price_quote": "到手价 ¥278",
      "unit_basis_qty": null,
      "unit_basis_unit": null,
      "material_ids": ["mt_0003", "mt_0005"],
      "specs": {
        "气压杆": {"value": "加厚防爆气压杆", "status": "AMBIGUOUS", "material_id": "mt_0003", "quote": "升级加厚防爆气压杆", "risk_note": "未注明SGS/TUV等级，该价位常见二级或无标杆，建议核实钢印"},
        "面料/坐垫": {"value": "高弹透气网布", "status": "AMBIGUOUS", "material_id": "mt_0005", "quote": "高弹透气网布坐垫", "risk_note": "未写明尼龙或涤纶材质及海绵类型，久坐回弹存在不确定性"},
        "质保": {"value": null, "status": "MISSING", "material_id": null, "quote": null, "risk_note": "未写明整椅与配件质保年限"}
      }
    }
  ],
  "ask_questions": [
    {
      "product_name": "示例人体工学椅",
      "question": "气压杆是否有 SGS 三级或四级钢印认证？",
      "why": "商详仅写加厚防爆未注明认证等级",
      "material_id": "mt_0003"
    }
  ]
}"""

        private const val INCREMENTAL_MERGE_PROMPT = """你是「交易有据」的结构化商品台账增量合并引擎。
输入 JSON 中：
- `existing_products`：当前会话**已经核实并提纯好的全部既有候选商品**（绝对不能无故丢弃！）；
- `existing_dimensions`：已有核心对比维度；
- `existing_ask_questions`：已有待问清单；
- `new_materials`：用户刚刚补充的**新材料**。

【硬性合并纪律——必须 100% 遵守】
1. 完整保留既有商品：必须保留 `existing_products` 中的每一款既有商品及其已有有效参数和原始 `material_id`。
2. 增量识别与合并：
   - 如果 `new_materials` 里出现某款既有商品的新信息（不同写法如 Redmi / 红米 视作同款），则并入该商品：补全它原本为 null/"MISSING" 的参数，或在新材料明确回答了原 `"AMBIGUOUS"` 项的具体等级/材质/数值时将其升级为 `"CAPTURED"` 并清空 `risk_note`，或在有更明确最新报价时更新价格；
   - 如果 `new_materials` 里是全新型号（且确为目标品类商品），则在 `products` 中追加为新商品；
   - 如果 `new_materials` 里是资讯新闻、跑分爆料、乱码短链、二手闲置推荐流或无关广告，彻底忽略并计入 `ignored_noise_count`。
3. 真实引用与风险体检：所有新增或修改的字段必须填写 `new_materials` 中真实存在的 `material_id` 和简短依据 `quote`；原有字段必须原样保留其原来的 `material_id`。宽泛营销词（如“防爆气压杆”未注明等级、“高弹网布”未注明材质）继续标 `"AMBIGUOUS"` 并附客观 `risk_note`（不对商家定性为劣质/假货）。绝不编造 `material_id`。
4. 参数值保持干净精炼（如 "8GB+256GB"、"9000mAh"），不写口水话；`ask_questions` 优先保留尚未核实的 `AMBIGUOUS` 和安全/售后 `MISSING` 项，在既有基础上更新去重，最多 5 条。
5. 只输出一个合法 JSON 对象（不要 Markdown 代码块或任何多余解释），格式与全量提取完全一致：`{"dimensions":[...],"ignored_noise_count":0,"summary_note":"...","products":[...],"ask_questions":[...]}`。"""
    }
}
