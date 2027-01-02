package com.emptor.engine.chat

import com.emptor.engine.analyze.ModelClient
import com.emptor.engine.api.AiAskQuestion
import com.emptor.engine.api.AiComparedProduct
import com.emptor.engine.api.AiSpecEntry
import com.emptor.engine.api.Intent
import com.emptor.engine.api.MaterialLines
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
    private val intentOf: (String) -> Intent? = { null },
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

        if (!forceRefresh) {
            val cached = loadCached(sessionId)
            if (cached != null && !cached.stale && cached.materialFingerprint == fp) {
                return@withContext cached
            }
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
            )
            saveCache(sessionId, empty)
            return@withContext empty
        }

        val client = clientProvider()
            ?: throw EngineFailure(ErrorCode.INVALID_ACTION, "尚未配置模型，请先在「我的 → 模型配置」中填写接口参数")

        val validIds = rows.map { it.materialId }.toSet()
        val payloadMaterials = JSONArray()
        var totalChars = 0
        var preFilteredNoise = 0

        // 优先取最新的有效材料，兼顾较早的关键材料，控制总上下文在预算内
        val ordered = rows.sortedByDescending { it.seq }
        for (mat in ordered) {
            if (payloadMaterials.length() >= MAX_MATERIALS_PER_CALL) break
            if (totalChars >= MAX_TOTAL_PAYLOAD_CHARS) break

            val readable = buildReadableMaterialBody(mat)
            if (readable.isBlank()) {
                preFilteredNoise++
                continue
            }
            val safeBody = (if (maskingEnabled) Redactor.redact(readable) else readable)
                .take(MAX_CHARS_PER_MATERIAL)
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
            )
            saveCache(sessionId, empty)
            return@withContext empty
        }

        val sessionTitle = sessions.get(sessionId)?.title.orEmpty()
        val requestJson = JSONObject()
            .put("session_title", sessionTitle)
            .put(
                "user_intent",
                JSONObject().apply {
                    put("purpose", intent?.purpose.orEmpty())
                    put("budget_yuan", intent?.budgetMinor?.let { it / 100.0 } ?: JSONObject.NULL)
                    put("required_conditions", JSONArray(intent?.requiredConditions.orEmpty()))
                },
            )
            .put("total_materials_count", rows.size)
            .put("materials", payloadMaterials)

        val rawResponse = client.insight(requestJson.toString(), STRUCTURED_COMPARE_PROMPT)
        val snapshot = parseAndValidate(
            raw = rawResponse,
            sessionId = sessionId,
            fingerprint = fp,
            totalMaterials = rows.size,
            preFilteredNoise = preFilteredNoise,
            validMaterialIds = validIds,
        )
        saveCache(sessionId, snapshot)
        snapshot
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
                    // 同款二次归并：保留有价格与更多已核对规格的版本
                    val mergedSpecs = LinkedHashMap(existing.specs)
                    candidate.specs.forEach { (k, v) ->
                        val cur = mergedSpecs[k]
                        if (cur == null || (cur.value.isNullOrBlank() && !v.value.isNullOrBlank())) {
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
        // 强约束：CAPTURED 必须绑定真实 material_id，否则降级为 MISSING
        return if (!rawValue.isNullOrBlank() && mid != null && statusRaw != "MISSING") {
            AiSpecEntry(
                value = rawValue,
                status = "CAPTURED",
                materialId = mid,
                quote = quote ?: rawValue,
            )
        } else {
            AiSpecEntry(
                value = null,
                status = "MISSING",
                materialId = mid,
                quote = null,
            )
        }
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

    private fun encodeSnapshot(s: StructuredCompareSnapshot): JSONObject = JSONObject().apply {
        put("schema_version", 1)
        put("session_id", s.sessionId)
        put("material_fingerprint", s.materialFingerprint)
        put("total_materials", s.totalMaterials)
        put("ignored_noise_count", s.ignoredNoiseCount)
        put("dimensions", JSONArray(s.dimensions))
        put("summary_note", s.summaryNote)
        put("generated_at", s.generatedAt)
        put(
            "products",
            JSONArray().apply {
                s.products.forEach { p ->
                    put(
                        JSONObject().apply {
                            put("product_id", p.productId)
                            put("name", p.name)
                            put("price_yuan", p.priceYuan ?: JSONObject.NULL)
                            put("price_label", p.priceLabel ?: JSONObject.NULL)
                            put("price_material_id", p.priceMaterialId ?: JSONObject.NULL)
                            put("price_quote", p.priceQuote ?: JSONObject.NULL)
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
                                                put("source_url", v.sourceUrl ?: JSONObject.NULL)
                                                put("source_title", v.sourceTitle ?: JSONObject.NULL)
                                            },
                                        )
                                    }
                                },
                            )
                        },
                    )
                }
            },
        )
        put(
            "ask_questions",
            JSONArray().apply {
                s.askQuestions.forEach { q ->
                    put(
                        JSONObject().apply {
                            put("product_name", q.productName)
                            put("question", q.question)
                            put("why", q.why)
                            put("material_id", q.materialId ?: JSONObject.NULL)
                        },
                    )
                }
            },
        )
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
                            sourceUrl = v.optString("source_url").takeIf { it.isNotBlank() && it != "null" },
                            sourceTitle = v.optString("source_title").takeIf { it.isNotBlank() && it != "null" },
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
4. 真实引用防幻觉：每一条价格和每一个 status="CAPTURED" 的参数，都必须填写真实出现在输入 materials 里的 material_id 和对应的简短原文依据 quote。找不到真实 material_id 就必须填 null + "MISSING"。
5. price_yuan 必须是纯数字（人民币元），仅认明确的商品售价/到手价/券后价，绝不把型号数字或新闻里的涨幅当成价格。
6. dimensions 给出 2～4 个最贴合用户需求与品类的核心对比维度（不包含“价格”，例如手机用 ["容量","电池","屏幕"]，椅子用 ["腰托","坐深","承重"]）。
7. ask_questions 汇总 1～5 条最值得直接发给商家客服核实的问题（如价格/保修/发货/退换/缺失的关键承诺），语句简短自然、可直接复制发送。
8. 只输出一个合法 JSON 对象，不要包含任何多余说明文字。

【输出 JSON 格式】
{
  "dimensions": ["容量", "电池", "屏幕"],
  "ignored_noise_count": 12,
  "summary_note": "已提纯 2 款候选商品，自动过滤 12 份资讯与推荐噪音",
  "products": [
    {
      "name": "Redmi Note 17 Pro",
      "price_yuan": 1599,
      "price_material_id": "mt_0003",
      "price_quote": "到手价 ¥1599",
      "unit_basis_qty": 256,
      "unit_basis_unit": "GB",
      "material_ids": ["mt_0003", "mt_0005"],
      "specs": {
        "容量": {"value": "8GB+256GB", "status": "CAPTURED", "material_id": "mt_0003", "quote": "8GB+256GB"},
        "电池": {"value": "9000mAh", "status": "CAPTURED", "material_id": "mt_0005", "quote": "电池容量 9000mAh"},
        "屏幕": {"value": null, "status": "MISSING", "material_id": null, "quote": null}
      }
    }
  ],
  "ask_questions": [
    {
      "product_name": "Redmi Note 17 Pro",
      "question": "请问这款是否全新未拆封国行、支持7天无理由退换且含1年官方质保？",
      "why": "当前材料未明确售后与全新保障",
      "material_id": "mt_0003"
    }
  ]
}"""
    }
}
