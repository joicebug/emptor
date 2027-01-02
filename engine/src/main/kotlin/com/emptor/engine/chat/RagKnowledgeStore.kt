package com.emptor.engine.chat

import com.emptor.engine.api.BuyerTarget
import com.emptor.engine.api.CreatedSessionCard
import com.emptor.engine.api.GlobalChatAnswer
import com.emptor.engine.api.GlobalChatSource
import com.emptor.engine.api.GlobalChatTurn
import com.emptor.engine.api.RagChunkRecord
import com.emptor.engine.api.RagChunkType
import com.emptor.engine.api.ReferenceModelHint
import com.emptor.engine.api.SessionChatMessage
import com.emptor.engine.api.SessionChatRole
import com.emptor.engine.api.SuggestedPlan
import com.emptor.engine.store.EngineFailure
import com.emptor.engine.store.ErrorCode
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlin.math.ln
import kotlin.math.sqrt

internal data class StoredRagChunk(
    val chunkId: String,
    val planId: String,
    val materialId: String?,
    val buyerTarget: String,
    val chunkType: String,
    val title: String,
    val content: String,
    val embedding: List<Float>? = null,
    val authorized: Boolean = true,
    val createdAt: Long,
) {
    fun toApi(): RagChunkRecord = RagChunkRecord(
        chunkId = chunkId,
        planId = planId,
        materialId = materialId,
        buyerTarget = buyerTarget,
        chunkType = chunkType,
        title = title,
        content = content,
        authorized = authorized,
        createdAt = createdAt,
    )
}

internal data class RagSearchHit(
    val chunk: StoredRagChunk,
    val score: Double,
)

internal data class RagTelemetry(
    val chunkCount: Int,
    val totalChunkCount: Int,
    val blockedNoiseCount: Int,
    val lastSearchMs: Double,
    val avgSearchMs: Double,
    val diskBytes: Long,
)

/**
 * 端侧本地个人 RAG 知识库与全局对话持久化存储。
 *
 * 落盘位置：`<rootDir>/rag/knowledge.json`、`<rootDir>/rag/global_chat.json`。
 * 检索策略：先按 `authorized == true` 与 `buyerTarget` 硬过滤，再做「中文双字 + 词元 BM25」
 * 与「向量余弦相似度」的 RRF 融合；断网或无向量时自动退化为纯端侧 BM25，毫秒级响应。
 */
internal class RagKnowledgeStore(
    private val rootDir: File,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val ragDir = File(rootDir, "rag")
    private val chunksFile = File(ragDir, "knowledge.json")
    private val historyFile = File(ragDir, "global_chat.json")
    private val sessionChatsDir = File(ragDir, "session_chats")
    private val lock = Any()
    private var legacySanitized = false
    @Volatile private var blockedNoiseTotal: Int = 0
    @Volatile private var lastSearchMs: Double = 0.0
    @Volatile private var totalSearchMs: Double = 0.0
    @Volatile private var searchCount: Int = 0

    fun upsert(chunk: StoredRagChunk) = upsertAll(listOf(chunk))

    fun upsertAll(chunks: List<StoredRagChunk>) = synchronized(lock) {
        if (chunks.isEmpty()) return@synchronized
        val current = loadChunksUnlocked().associateBy { it.chunkId }.toMutableMap()
        var changed = false
        for (rawIncoming in chunks) {
            // L3 准入门禁：先清洗再检验信息密度，纯噪声/导航垃圾片段直接拒写。
            if (!MaterialTextSanitizer.isWorthIndexing(rawIncoming.content, rawIncoming.chunkType)) {
                blockedNoiseTotal++
                if (current.remove(rawIncoming.chunkId) != null) changed = true
                continue
            }
            val cleanBody = MaterialTextSanitizer.sanitizeContent(rawIncoming.content)
            val cleanTitle = MaterialTextSanitizer.normalizeSessionTitle(rawIncoming.title, cleanBody, rawIncoming.createdAt)
            val incoming = rawIncoming.copy(title = cleanTitle, content = cleanBody)
            val prev = current[incoming.chunkId]
            // 若用户先前已主动撤销该条目的授权，同步刷新正文时不擅自恢复授权。
            val keepAuth = if (prev != null && !prev.authorized) false else incoming.authorized
            val mergedEmbedding = incoming.embedding ?: prev?.embedding
            current[incoming.chunkId] = incoming.copy(authorized = keepAuth, embedding = mergedEmbedding)
            changed = true
        }
        if (changed) saveChunksUnlocked(current.values.sortedByDescending { it.createdAt })
    }

    /** 端侧 RAG 运行态遥测（真实测量，无伪造数据）。 */
    fun telemetry(): RagTelemetry = synchronized(lock) {
        val loaded = loadChunksUnlocked()
        val diskBytes = dirSizeBytes(ragDir)
        val avg = if (searchCount > 0) totalSearchMs / searchCount else lastSearchMs
        RagTelemetry(
            chunkCount = loaded.count { it.authorized },
            totalChunkCount = loaded.size,
            blockedNoiseCount = blockedNoiseTotal,
            lastSearchMs = lastSearchMs,
            avgSearchMs = avg,
            diskBytes = diskBytes,
        )
    }

    private fun dirSizeBytes(dir: File): Long {
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    fun list(buyerTarget: String? = null, includeRevoked: Boolean = true): List<RagChunkRecord> = synchronized(lock) {
        loadChunksUnlocked()
            .asSequence()
            .filter { includeRevoked || it.authorized }
            .filter { buyerTarget == null || it.buyerTarget == BuyerTarget.ALL || it.buyerTarget == buyerTarget }
            .sortedByDescending { it.createdAt }
            .map { it.toApi() }
            .toList()
    }

    fun setAuthorized(chunkId: String, authorized: Boolean): RagChunkRecord = synchronized(lock) {
        val all = loadChunksUnlocked().toMutableList()
        val idx = all.indexOfFirst { it.chunkId == chunkId }
        if (idx < 0) throw EngineFailure(ErrorCode.NOT_FOUND, "未找到记忆条目：$chunkId")
        val updated = all[idx].copy(authorized = authorized)
        all[idx] = updated
        saveChunksUnlocked(all)
        updated.toApi()
    }

    fun deleteChunk(chunkId: String): Boolean = synchronized(lock) {
        val all = loadChunksUnlocked()
        val kept = all.filterNot { it.chunkId == chunkId }
        if (kept.size == all.size) return@synchronized false
        saveChunksUnlocked(kept)
        true
    }

    fun deleteByPlan(planId: String) = synchronized(lock) {
        val all = loadChunksUnlocked()
        val kept = all.filterNot { it.planId == planId }
        if (kept.size != all.size) saveChunksUnlocked(kept)
    }

    fun deleteByMaterial(materialId: String) = synchronized(lock) {
        val all = loadChunksUnlocked()
        val kept = all.filterNot { it.materialId == materialId }
        if (kept.size != all.size) saveChunksUnlocked(kept)
    }

    /**
     * 统一 RAG 双路 Meta 检索：
     * - Meta 路由 A（跨会话个性化）：传 `excludePlanId = sessionId`，严格按 `authorized` 与 `buyerTarget` 隔离，防跨会话串价；
     * - Meta 路由 B（当前会话细节回查）：传 `onlyPlanId = sessionId`，只检索当前会话的原文/摘要切片，不受本人/替他人隔离影响。
     */
    fun search(
        query: String,
        buyerTarget: String = BuyerTarget.SELF,
        excludePlanId: String? = null,
        topK: Int = 5,
        queryEmbedding: List<Float>? = null,
        onlyPlanId: String? = null,
        allowedChunkTypes: Set<String>? = null,
    ): List<RagSearchHit> = synchronized(lock) {
        if (topK <= 0) return@synchronized emptyList()
        val startNs = System.nanoTime()
        val eligible = loadChunksUnlocked().filter { chunk ->
            val planOk = if (onlyPlanId != null) {
                chunk.planId == onlyPlanId
            } else {
                chunk.authorized &&
                    (chunk.buyerTarget == BuyerTarget.ALL || chunk.buyerTarget == buyerTarget) &&
                    (excludePlanId == null || chunk.planId != excludePlanId)
            }
            val typeOk = allowedChunkTypes == null || chunk.chunkType in allowedChunkTypes
            planOk && typeOk
        }
        if (eligible.isEmpty()) {
            recordSearchLatency(startNs)
            return@synchronized emptyList()
        }

        val qTokens = tokenize(query)
        if (qTokens.isEmpty() && queryEmbedding == null) {
            recordSearchLatency(startNs)
            return@synchronized eligible
                .sortedWith(compareByDescending<StoredRagChunk> { typePriority(it.chunkType) }.thenByDescending { it.createdAt })
                .take(topK)
                .map { RagSearchHit(it, typePriority(it.chunkType)) }
        }

        // 1. 端侧 BM25 打分（含中文双字 + 英文/数字词元，标题加权）
        val docTokenMaps = eligible.map { chunk ->
            val titleTokens = tokenize(chunk.title)
            val bodyTokens = tokenize(chunk.content)
            val tf = HashMap<String, Double>()
            titleTokens.forEach { tf[it] = (tf[it] ?: 0.0) + 2.5 }
            bodyTokens.forEach { tf[it] = (tf[it] ?: 0.0) + 1.0 }
            val len = (titleTokens.size * 2.5 + bodyTokens.size).coerceAtLeast(1.0)
            tf to len
        }
        val avgLen = docTokenMaps.map { it.second }.average().coerceAtLeast(1.0)
        val nDocs = eligible.size.toDouble()
        val df = HashMap<String, Int>()
        qTokens.distinct().forEach { term ->
            df[term] = docTokenMaps.count { it.first.containsKey(term) }
        }

        val bm25Scores = eligible.indices.map { i ->
            val (tf, docLen) = docTokenMaps[i]
            var score = 0.0
            val k1 = 1.5
            val b = 0.75
            for (term in qTokens.distinct()) {
                val freq = tf[term] ?: continue
                val docFreq = df[term] ?: 0
                val idf = ln((nDocs - docFreq + 0.5) / (docFreq + 0.5) + 1.0)
                score += idf * (freq * (k1 + 1.0)) / (freq + k1 * (1.0 - b + b * docLen / avgLen))
            }
            score * typePriority(eligible[i].chunkType)
        }

        // 2. 可选向量余弦相似度
        val vecScores: List<Double>? = if (queryEmbedding != null && queryEmbedding.isNotEmpty()) {
            val scores = eligible.map { chunk ->
                val emb = chunk.embedding
                if (emb != null && emb.size == queryEmbedding.size) cosine(queryEmbedding, emb) else 0.0
            }
            if (scores.any { it > 0.0 }) scores else null
        } else {
            null
        }

        // 3. 融合排序：同时有向量与文本时用 RRF，否则直接按 BM25 分数排序
        val scored = if (vecScores != null) {
            val bm25Rank = rankIndices(bm25Scores)
            val vecRank = rankIndices(vecScores)
            eligible.indices.map { i ->
                val hasSignal = bm25Scores[i] > 0.0 || vecScores[i] > 0.15
                val rrf = if (hasSignal) {
                    val r1 = bm25Rank[i]?.let { 1.0 / (60.0 + it) } ?: 0.0
                    val r2 = vecRank[i]?.let { 1.0 / (60.0 + it) } ?: 0.0
                    (r1 + r2) * typePriority(eligible[i].chunkType)
                } else {
                    0.0
                }
                RagSearchHit(eligible[i], rrf)
            }
        } else {
            eligible.indices.map { i -> RagSearchHit(eligible[i], bm25Scores[i]) }
        }

        val result = scored
            .filter { it.score > 0.0 }
            .sortedWith(compareByDescending<RagSearchHit> { it.score }.thenByDescending { it.chunk.createdAt })
            .take(topK)
        recordSearchLatency(startNs)
        result
    }

    private fun recordSearchLatency(startNs: Long) {
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0
        lastSearchMs = elapsedMs
        totalSearchMs += elapsedMs
        searchCount++
    }

    // ---- 全局聊天记录持久化 ----

    fun loadGlobalHistory(): List<GlobalChatTurn> = synchronized(lock) {
        if (!historyFile.isFile) return@synchronized emptyList()
        val raw = runCatching { historyFile.readText(Charsets.UTF_8) }.getOrNull().orEmpty()
        if (raw.isBlank()) return@synchronized emptyList()
        runCatching {
            val root = JSONObject(raw)
            val arr = root.optJSONArray("turns") ?: return@runCatching emptyList()
            List(arr.length()) { i ->
                val obj = arr.getJSONObject(i)
                val ansObj = obj.getJSONObject("answer")
                val srcArr = ansObj.optJSONArray("sources") ?: JSONArray()
                val sources = (0 until srcArr.length()).mapNotNull { j ->
                    val s = srcArr.getJSONObject(j)
                    val cleanDetail = MaterialTextSanitizer.sanitizeContent(s.optString("detail", ""))
                    if (!MaterialTextSanitizer.isWorthIndexing(cleanDetail, s.optString("chunk_type", "MATERIAL_RAW"))) {
                        return@mapNotNull null
                    }
                    val cleanTitle = MaterialTextSanitizer.normalizeSessionTitle(
                        rawTitle = s.optString("title", ""),
                        cleanedBody = cleanDetail,
                        createdAt = obj.optLong("created_at", 0L),
                    )
                    GlobalChatSource(
                        sessionId = s.getString("session_id"),
                        title = cleanTitle,
                        detail = cleanDetail.take(360),
                        chunkId = s.optString("chunk_id").ifBlank { null },
                        chunkType = s.optString("chunk_type").ifBlank { null },
                    )
                }.distinctBy { it.sessionId.ifBlank { it.chunkId ?: it.title } }
                val planObj = ansObj.optJSONObject("suggested_plan")
                val suggestedPlan = planObj?.let { p ->
                    val condArr = p.optJSONArray("required_conditions")
                    val stepArr = p.optJSONArray("next_steps")
                    SuggestedPlan(
                        title = p.optString("title", ""),
                        purpose = p.optString("purpose", ""),
                        budgetMinor = if (p.has("budget_minor") && !p.isNull("budget_minor")) p.optLong("budget_minor") else null,
                        currency = p.optString("currency", "CNY"),
                        requiredConditions = if (condArr != null) List(condArr.length()) { k -> condArr.optString(k) }.filter { it.isNotBlank() } else emptyList(),
                        nextSteps = if (stepArr != null) List(stepArr.length()) { k -> stepArr.optString(k) }.filter { it.isNotBlank() } else emptyList(),
                    ).takeIf { it.title.isNotBlank() }
                }
                val createdObj = ansObj.optJSONObject("created_session")
                val createdSession = createdObj?.let { c ->
                    CreatedSessionCard(
                        sessionId = c.optString("session_id", ""),
                        title = c.optString("title", ""),
                        preview = c.optString("preview", ""),
                    ).takeIf { it.sessionId.isNotBlank() && it.title.isNotBlank() }
                }
                GlobalChatTurn(
                    turnId = obj.getString("turn_id"),
                    question = obj.getString("question"),
                    answer = GlobalChatAnswer(
                        text = ansObj.getString("text"),
                        sources = sources,
                        usedModel = ansObj.optBoolean("used_model", false),
                        suggestedPlan = suggestedPlan,
                        createdSession = createdSession,
                    ),
                    buyerTarget = obj.optString("buyer_target", BuyerTarget.SELF),
                    createdAt = obj.optLong("created_at", 0L),
                )
            }
        }.getOrDefault(emptyList())
    }

    fun appendGlobalTurn(turn: GlobalChatTurn) = synchronized(lock) {
        val list = loadGlobalHistory().toMutableList()
        list.add(turn.copy(createdAt = if (turn.createdAt > 0L) turn.createdAt else clock()))
        val trimmed = if (list.size > MAX_GLOBAL_TURNS) list.takeLast(MAX_GLOBAL_TURNS) else list
        val arr = JSONArray()
        for (t in trimmed) {
            val srcArr = JSONArray()
            for (s in t.answer.sources) {
                srcArr.put(
                    JSONObject()
                        .put("session_id", s.sessionId)
                        .put("title", s.title)
                        .put("detail", s.detail)
                        .put("chunk_id", s.chunkId ?: "")
                        .put("chunk_type", s.chunkType ?: ""),
                )
            }
            val ansJson = JSONObject()
                .put("text", t.answer.text)
                .put("used_model", t.answer.usedModel)
                .put("sources", srcArr)
            t.answer.suggestedPlan?.let { p ->
                ansJson.put(
                    "suggested_plan",
                    JSONObject()
                        .put("title", p.title)
                        .put("purpose", p.purpose)
                        .put("budget_minor", p.budgetMinor ?: JSONObject.NULL)
                        .put("currency", p.currency)
                        .put("required_conditions", JSONArray(p.requiredConditions))
                        .put("next_steps", JSONArray(p.nextSteps)),
                )
            }
            t.answer.createdSession?.let { c ->
                ansJson.put(
                    "created_session",
                    JSONObject()
                        .put("session_id", c.sessionId)
                        .put("title", c.title)
                        .put("preview", c.preview),
                )
            }
            arr.put(
                JSONObject()
                    .put("turn_id", t.turnId)
                    .put("question", t.question)
                    .put("buyer_target", t.buyerTarget)
                    .put("created_at", t.createdAt)
                    .put("answer", ansJson),
            )
        }
        atomicWrite(historyFile, JSONObject().put("schema_version", 1).put("turns", arr).toString())
    }

    fun clearGlobalHistory() = synchronized(lock) {
        if (historyFile.isFile) historyFile.delete()
    }

    // ---- 单会话多轮聊天记录持久化（`<rootDir>/rag/session_chats/<sessionId>.json`） ----

    fun loadSessionChat(sessionId: String): List<SessionChatMessage> = synchronized(lock) {
        val file = sessionChatFile(sessionId)
        if (!file.exists()) return@synchronized emptyList()
        try {
            val arr = JSONObject(file.readText(Charsets.UTF_8)).getJSONArray("messages")
            List(arr.length()) { i ->
                val obj = arr.getJSONObject(i)
                val kwArr = obj.optJSONArray("search_keywords")
                val keywords = if (kwArr != null) {
                    List(kwArr.length()) { idx -> kwArr.optString(idx).trim() }.filter { it.isNotBlank() }
                } else emptyList()
                val refArr = obj.optJSONArray("reference_models")
                val refs = if (refArr != null) {
                    buildList {
                        for (idx in 0 until refArr.length()) {
                            val r = refArr.optJSONObject(idx) ?: continue
                            val name = r.optString("name").trim()
                            val drawbacks = r.optString("drawbacks").trim()
                            if (name.isBlank() || drawbacks.isBlank()) continue
                            add(
                                ReferenceModelHint(
                                    name = name,
                                    priceHint = r.optString("price_hint").trim(),
                                    highlights = r.optString("highlights").trim(),
                                    drawbacks = drawbacks,
                                    verifyPoints = r.optString("verify_points").trim(),
                                    sourceTitle = r.optString("source_title").trim().ifBlank { "公开资料参考" },
                                    sourceUrl = r.optString("source_url").trim().takeIf { it.isNotBlank() },
                                    unverifiedLabel = r.optString("unverified_label").trim().ifBlank { "待核验 · 非购买建议" },
                                ),
                            )
                        }
                    }
                } else emptyList()
                SessionChatMessage(
                    msgId = obj.getString("msg_id"),
                    sessionId = obj.optString("session_id", sessionId).also { require(it == sessionId) },
                    role = obj.optString("role", SessionChatRole.ASSISTANT),
                    text = obj.optString("text", ""),
                    createdAt = obj.optLong("created_at", 0L),
                    searchKeywords = keywords,
                    referenceModels = refs,
                )
            }
        } catch (e: Exception) {
            throw EngineFailure(ErrorCode.SCHEMA_INVALID, "无法读取会话记录，已保留原文件，请重试", e)
        }
    }

    fun appendSessionMessages(sessionId: String, incoming: List<SessionChatMessage>) = synchronized(lock) {
        if (incoming.isEmpty()) return@synchronized
        val current = loadSessionChat(sessionId).toMutableList()
        val now = clock()
        incoming.forEach { msg ->
            current.add(msg.copy(sessionId = sessionId, createdAt = if (msg.createdAt > 0L) msg.createdAt else now))
        }
        val trimmed = if (current.size > MAX_SESSION_MESSAGES) current.takeLast(MAX_SESSION_MESSAGES) else current
        val arr = JSONArray()
        trimmed.forEach { m ->
            val item = JSONObject()
                .put("msg_id", m.msgId)
                .put("session_id", m.sessionId)
                .put("role", m.role)
                .put("text", m.text)
                .put("created_at", m.createdAt)
            if (m.searchKeywords.isNotEmpty()) {
                item.put("search_keywords", JSONArray(m.searchKeywords))
            }
            if (m.referenceModels.isNotEmpty()) {
                val refs = JSONArray()
                m.referenceModels.forEach { r ->
                    refs.put(
                        JSONObject()
                            .put("name", r.name)
                            .put("price_hint", r.priceHint)
                            .put("highlights", r.highlights)
                            .put("drawbacks", r.drawbacks)
                            .put("verify_points", r.verifyPoints)
                            .put("source_title", r.sourceTitle)
                            .put("source_url", r.sourceUrl.orEmpty())
                            .put("unverified_label", r.unverifiedLabel),
                    )
                }
                item.put("reference_models", refs)
            }
            arr.put(item)
        }
        sessionChatsDir.mkdirs()
        atomicWrite(sessionChatFile(sessionId), JSONObject().put("schema_version", 1).put("messages", arr).toString())
    }

    fun deleteSessionChat(sessionId: String) = synchronized(lock) {
        val file = sessionChatFile(sessionId)
        if (file.isFile) file.delete()
    }

    private fun sessionChatFile(sessionId: String): File {
        val safe = sessionId.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        return File(sessionChatsDir, "$safe.json")
    }

    private fun loadChunksUnlocked(): List<StoredRagChunk> {
        if (!chunksFile.isFile) return emptyList()
        val raw = runCatching { chunksFile.readText(Charsets.UTF_8) }.getOrNull().orEmpty()
        if (raw.isBlank()) return emptyList()
        val loaded = runCatching {
            val root = JSONObject(raw)
            val arr = root.optJSONArray("chunks") ?: return@runCatching emptyList()
            List(arr.length()) { i ->
                val obj = arr.getJSONObject(i)
                val embArr = obj.optJSONArray("embedding")
                val embedding = if (embArr != null && embArr.length() > 0) {
                    List(embArr.length()) { j -> embArr.getDouble(j).toFloat() }
                } else {
                    null
                }
                StoredRagChunk(
                    chunkId = obj.getString("chunk_id"),
                    planId = obj.getString("plan_id"),
                    materialId = obj.optString("material_id").ifBlank { null },
                    buyerTarget = obj.optString("buyer_target", BuyerTarget.SELF),
                    chunkType = obj.optString("chunk_type", RagChunkType.MATERIAL_RAW),
                    title = obj.optString("title", ""),
                    content = obj.optString("content", ""),
                    embedding = embedding,
                    authorized = obj.optBoolean("authorized", true),
                    createdAt = obj.optLong("created_at", 0L),
                )
            }
        }.getOrDefault(emptyList())
        if (legacySanitized) return loaded
        legacySanitized = true
        var mutated = false
        val cleaned = ArrayList<StoredRagChunk>(loaded.size)
        for (c in loaded) {
            if (!MaterialTextSanitizer.isWorthIndexing(c.content, c.chunkType)) {
                blockedNoiseTotal++
                mutated = true
                continue
            }
            val newBody = MaterialTextSanitizer.sanitizeContent(c.content)
            val newTitle = MaterialTextSanitizer.normalizeSessionTitle(c.title, newBody, c.createdAt)
            if (newBody != c.content || newTitle != c.title) {
                mutated = true
                cleaned.add(c.copy(title = newTitle, content = newBody))
            } else {
                cleaned.add(c)
            }
        }
        if (mutated) saveChunksUnlocked(cleaned)
        return cleaned
    }

    private fun saveChunksUnlocked(chunks: List<StoredRagChunk>) {
        val arr = JSONArray()
        for (c in chunks) {
            val obj = JSONObject()
                .put("chunk_id", c.chunkId)
                .put("plan_id", c.planId)
                .put("material_id", c.materialId ?: "")
                .put("buyer_target", c.buyerTarget)
                .put("chunk_type", c.chunkType)
                .put("title", c.title)
                .put("content", c.content)
                .put("authorized", c.authorized)
                .put("created_at", c.createdAt)
            if (c.embedding != null) {
                val embArr = JSONArray()
                c.embedding.forEach { embArr.put(it.toDouble()) }
                obj.put("embedding", embArr)
            }
            arr.put(obj)
        }
        atomicWrite(chunksFile, JSONObject().put("schema_version", 1).put("chunks", arr).toString())
    }

    private fun atomicWrite(target: File, content: String) {
        val parent = target.parentFile ?: ragDir
        parent.mkdirs()
        val tmp = File(parent, "${target.name}.tmp")
        FileOutputStream(tmp).use { out ->
            out.write(content.toByteArray(Charsets.UTF_8))
            out.flush()
            out.fd.sync()
        }
        try {
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: Exception) {
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    companion object {
        private const val MAX_GLOBAL_TURNS = 50
        private const val MAX_SESSION_MESSAGES = 100

        internal fun typePriority(chunkType: String): Double = when (chunkType) {
            RagChunkType.USER_MEMORY -> 1.35
            RagChunkType.DELIVERY_OUTCOME -> 1.25
            RagChunkType.PURCHASE_FACT -> 1.15
            RagChunkType.TURN_SUMMARY -> 1.1
            else -> 1.0
        }

        internal fun tokenize(text: String): List<String> {
            val lower = text.lowercase()
            val tokens = ArrayList<String>()
            val ascii = StringBuilder()
            val cjk = StringBuilder()

            fun flushAscii() {
                if (ascii.isNotEmpty()) {
                    tokens.add(ascii.toString())
                    ascii.clear()
                }
            }

            fun flushCjk() {
                if (cjk.isEmpty()) return
                val s = cjk.toString()
                if (s.length == 1) {
                    tokens.add(s)
                } else {
                    for (i in 0 until s.length - 1) {
                        tokens.add(s.substring(i, i + 2))
                    }
                }
                cjk.clear()
            }

            for (ch in lower) {
                when {
                    ch in 'a'..'z' || ch in '0'..'9' -> {
                        flushCjk()
                        ascii.append(ch)
                    }
                    Character.UnicodeScript.of(ch.code) == Character.UnicodeScript.HAN -> {
                        flushAscii()
                        cjk.append(ch)
                    }
                    else -> {
                        flushAscii()
                        flushCjk()
                    }
                }
            }
            flushAscii()
            flushCjk()
            return tokens
        }

        internal fun cosine(a: List<Float>, b: List<Float>): Double {
            var dot = 0.0
            var na = 0.0
            var nb = 0.0
            for (i in a.indices) {
                val x = a[i].toDouble()
                val y = b[i].toDouble()
                dot += x * y
                na += x * x
                nb += y * y
            }
            val denom = sqrt(na) * sqrt(nb)
            return if (denom <= 1e-9) 0.0 else (dot / denom).coerceIn(-1.0, 1.0)
        }

        private fun rankIndices(scores: List<Double>): Map<Int, Int> {
            val sorted = scores.indices.filter { scores[it] > 0.0 }.sortedByDescending { scores[it] }
            val map = HashMap<Int, Int>(sorted.size)
            sorted.forEachIndexed { rank, idx -> map[idx] = rank + 1 }
            return map
        }
    }
}
