package com.emptor.engine.precaution

import com.emptor.engine.analyze.ModelClient
import com.emptor.engine.analyze.ModelOutput
import com.emptor.engine.analyze.PromptRepository
import com.emptor.engine.api.Precaution
import com.emptor.engine.api.PrecautionCheck
import com.emptor.engine.api.PrecautionDimension
import com.emptor.engine.api.PrecautionExtraCheck
import com.emptor.engine.api.PrecautionExternal
import com.emptor.engine.api.PrecautionGroup
import com.emptor.engine.api.PrecautionProduct
import com.emptor.engine.api.PrecautionRequirement
import com.emptor.engine.api.PrecautionSource
import com.emptor.engine.api.PrecautionUseCase
import com.emptor.engine.group.GroupRecord
import com.emptor.engine.group.GroupStore
import com.emptor.engine.journey.JourneyStore
import com.emptor.engine.outbound.PageFetcher
import com.emptor.engine.store.EngineFailure
import com.emptor.engine.store.ErrorCode
import com.emptor.engine.store.Material
import com.emptor.engine.store.MaterialStore
import com.emptor.engine.verify.CitationValidator
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 提示层（Precaution）的生成与落盘。
 *
 * 与 ⑤ [com.emptor.engine.compare.CompareService] 的三条区别：
 * 1. **只在材料之外做加法**：不从材料里推「缺了什么」，不产生 findings / ABSENCE / 待办；
 * 2. **两级结构**：会话级维度（3–5 条）是同类商品共用的「该看什么」，商品级 checks 逐项展开；
 * 3. **失败不阻塞**：调模型、抓正文任何一步挂了，都只跳过提示层，主链路照常出确认点。
 *
 * 纪律（与 `prompts/insight.md` v0.6 一致）：
 * - dim_id 由 D 发号（`sd_0001`），模型只给 `dim_name`；`dim_id ↔ dim_name` 的映射是 D 的唯一权威。
 * - PRESENT 的 `quote` 必须能在该组材料的 View 里严格命中，否则降 `UNVERIFIABLE`。
 * - `actual_value` 只从 covered 的 `value_raw` 抄；box 只从 points 的坐标回查，D 不猜。
 * - `SEARCHED` 必须由 D 抓正文复核；抓不到或引文不在正文里 → 降 `UNVERIFIED`（保留网址，删引文）。
 */
class PrecautionService(
    private val rootDir: File,
    private val client: ModelClient?,
    private val prompts: PromptRepository,
    private val materials: MaterialStore,
    private val groups: GroupStore,
    /**
     * 场景：INDIVIDUAL / MERCHANT / UNKNOWN。目前固定 UNKNOWN（与 ⑤ CompareService 同口径），
     * 等 A 端会话场景选择或画像接入后从真实来源传值；P89 已登记。
     */
    private val scene: String = "UNKNOWN",
    private val fetcher: PageFetcher? = null,
    private val banned: List<String> = emptyList(),
    private val clock: () -> Long = System::currentTimeMillis,
    /**
     * 结构判官（B 交付，见 `PrecautionValidator`）。只判结构/出处，不改内容、不调模型。
     * 失败**不抛错**：提示层是加分项，结构问题只记 [lastStructureIssues]，交给调用方降级。
     */
    private val structureValidator: PrecautionValidator = PrecautionValidator(),
    /** 结构问题的落点（Pipeline 拿去放进 `skipped` → JobStatus.notices）。默认不做事。 */
    private val onStructureIssues: (List<String>) -> Unit = {},
) {

    /** 最近一次生成的结构校验结果（errors + notices）；没跑过就是空。 */
    var lastStructureIssues: List<String> = emptyList()
        private set

    private val validator = CitationValidator()
    private val store = PrecautionStore(rootDir)

    /**
     * 生成一份提示层并落盘。没有商品组 / 没配模型时返回 null（静默跳过，不算失败）。
     *
     * @throws EngineFailure 模型输出连续两次无法解析成结构——调用方（Pipeline）决定只记 failures。
     */
    suspend fun generate(sessionId: String): Precaution? {
        val model = client ?: return null
        searchedBudget = MAX_SEARCHED_FETCHES
        val groupRecords = groups.load(sessionId).filter { it.groupKey.isNotBlank() }
        if (groupRecords.isEmpty()) return null
        val all = materials.bySession(sessionId).filter { it.state != MaterialStore.STATE_DELETED }
        if (all.isEmpty()) return null

        val views = all.associate { it.materialId to runCatching { loadView(it) }.getOrNull() }
        val points = all.associate { it.materialId to runCatching { loadPoints(it) }.getOrNull() }
        val byGroup = all.filter { !it.productKey.isNullOrBlank() }.groupBy { it.productKey!! }

        val useCase = store.loadUseCase(sessionId)
        val payload = buildPayload(sessionId, groupRecords, byGroup, all, points, useCase)
        val prompt = prompts.insight()

        var lastProblem = ""
        for (attempt in 1..2) {
            // 官方网关声明服务端联网工具；非官方网关（千问兼容口等）没有这个扩展，
            // 客户端默认实现会退回普通调用，模型只凭常识给 note——来源会被降成 COMMON。
            val raw = model.insightWithTools(payload, prompt, WEB_TOOLS)
            val json = ModelOutput.extractJsonObject(raw)
            if (json == null) {
                lastProblem = "第 $attempt 次：输出里找不到 JSON 对象"
                continue
            }
            val parsed = runCatching { parseModelOutput(json) }.getOrNull()
            if (parsed == null) {
                lastProblem = "第 $attempt 次：dimensions / groups 结构无法解析"
                continue
            }
            val assembled = assemble(sessionId, groupRecords, byGroup, views, points, useCase, parsed)
            // 第二次调用：按已分类的商品名+型号搜这个商品自己的参数，填进对应 check.external。
            // 某组失败只留空，不影响会话级清单与材料覆盖。
            val precaution = enrichExternal(model, prompt, assembled, byGroup, points)
            if (precaution.sessionDimensions.isEmpty()) {
                lastProblem = "第 $attempt 次：没有可用的会话级关注维度"
                continue
            }
            // 结构判官：只记问题，不抛错、不重调模型（提示层是加分项，不能拖垮主链路）。
            // 放在 store.save 之前：结构有错的那一份仍然落盘（用户能看到内容），
            // 但问题必须被调用方看见——它决定了这份内容能不能当真。
            val structure = structureValidator.validate(
                precaution,
                knownGroupKeys = groupRecords.map { it.groupKey }.toSet(),
                quotesOf = { materialId -> points[materialId]?.points?.mapNotNull { it.quote }.orEmpty() },
                kindOf = { materialId -> all.firstOrNull { it.materialId == materialId }?.sourceKind },
            )
            lastStructureIssues = structure.errors + structure.notices
            if (lastStructureIssues.isNotEmpty()) onStructureIssues(lastStructureIssues)
            store.save(precaution)
            return precaution
        }
        throw EngineFailure(ErrorCode.SCHEMA_INVALID, "提示层输出不合结构（已试 2 次）：$lastProblem")
    }

    /** 读盘上的提示层；还没生成过返回 null。 */
    fun load(sessionId: String): Precaution? = store.load(sessionId)

    /** 用户用途；没写过返回 null。 */
    fun useCase(sessionId: String): PrecautionUseCase? = store.loadUseCase(sessionId)

    /** 写用途（最多 100 字、5 个标签）。只改输入，不触发生成。 */
    fun setUseCase(sessionId: String, raw: String, tags: List<String>): PrecautionUseCase {
        val text = raw.trim().take(100)
        if (text.isEmpty()) throw EngineFailure(ErrorCode.INVALID_ACTION, "用途不能为空")
        val cleanTags = tags.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(5)
        val useCase = PrecautionUseCase(text, cleanTags)
        store.saveUseCase(sessionId, useCase)
        return useCase
    }

    // ---- 输入组装 ----

    private fun buildPayload(
        sessionId: String,
        groupRecords: List<GroupRecord>,
        byGroup: Map<String, List<Material>>,
        all: List<Material>,
        points: Map<String, PointsText?>,
        useCase: PrecautionUseCase?,
    ): String {
        val dims = PointsDims.ALL
        // 省赛 D 的本次需求 / 当前报价：只读快照，读不到或损坏时退回空/UNKNOWN，不阻断提示层生成。
        val journey = runCatching { JourneyStore(rootDir).load() }.getOrNull()
        val intent = journey?.intents?.firstOrNull { it.sessionId == sessionId }
        val deliveryByGroup = journey?.offers.orEmpty()
            .filter { it.sessionId == sessionId && it.current }
            .associate { it.groupKey to it.deliveryKind }
        val groupsJson = JSONArray()
        for (group in groupRecords) {
            val members = byGroup[group.groupKey].orEmpty()
            val covered = ArrayList<JSONObject>()
            val coveredDims = HashSet<String>()
            for (material in members) {
                for (point in points[material.materialId]?.points.orEmpty()) {
                    if (point.dim !in dims) continue
                    if (point.state == "MISSING") continue
                    val quote = point.quote?.trim().orEmpty()
                    if (quote.isEmpty()) continue
                    coveredDims += point.dim
                    covered += JSONObject()
                        .put("dim", point.dim)
                        .put("state", point.state)
                        .put("value_raw", point.valueRaw ?: JSONObject.NULL)
                        .put("material_id", material.materialId)
                        .put("quote", quote)
                }
            }
            val title = group.title.takeIf { it.isNotBlank() }
                ?: members.sortedBy { it.seq }.firstNotNullOfOrNull { materials.titleOf(it) }
                ?: "商品"
            groupsJson.put(
                JSONObject()
                    .put("group_key", group.groupKey)
                    .put("delivery_kind", deliveryByGroup[group.groupKey] ?: "UNKNOWN")
                    .put(
                        "product",
                        JSONObject().put("title", title).put("model", JSONObject.NULL)
                            .put("category_guess", JSONObject.NULL),
                    )
                    .put("covered", JSONArray(covered))
                    .put("missing_dims", JSONArray(dims.filter { it !in coveredDims })),
            )
        }

        val materialsJson = JSONArray()
        for (material in all) {
            materialsJson.put(
                JSONObject()
                    .put("kind", material.sourceKind)
                    .put("page_kind", material.pageKind ?: JSONObject.NULL)
                    .put("provenance", material.provenance),
            )
        }

        return JSONObject()
            .put("session_id", sessionId)
            .put("scene", scene)
            .put("use_case", useCase?.let { JSONObject().put("raw", it.raw).put("tags", JSONArray(it.tags)) } ?: JSONObject.NULL)
            .put("required_conditions", JSONArray(intent?.requiredConditions.orEmpty()))
            .put("groups", groupsJson)
            .put("materials", materialsJson)
            .toString()
    }

    // ---- 输出解析 ----

    private fun parseModelOutput(json: String): RawPrecaution {
        val root = JSONObject(json)
        val dimsJson = root.optJSONArray("dimensions") ?: throw IllegalArgumentException("缺 dimensions")
        val dims = (0 until dimsJson.length()).mapNotNull { i ->
            val o = dimsJson.optJSONObject(i) ?: return@mapNotNull null
            val name = o.optString("name").trim()
            val why = o.optString("why").trim()
            if (name.isEmpty() || why.isEmpty()) return@mapNotNull null
            RawDimension(
                name = name,
                why = why,
                ask = o.optString("ask").trim().takeIf { it.isNotEmpty() },
                source = parseSource(o.optJSONObject("source")),
            )
        }
        val groupsJson = root.optJSONArray("groups") ?: JSONArray()
        val groups = (0 until groupsJson.length()).mapNotNull { i ->
            val o = groupsJson.optJSONObject(i) ?: return@mapNotNull null
            val key = o.optString("group_key").trim()
            if (key.isEmpty()) return@mapNotNull null
            val product = o.optJSONObject("product")?.let {
                PrecautionProduct(
                    title = it.optString("title").trim(),
                    model = it.optString("model").trim().takeIf { v -> v.isNotEmpty() },
                    categoryGuess = it.optString("category_guess").trim().takeIf { v -> v.isNotEmpty() },
                )
            }
            val checks = (o.optJSONArray("checks") ?: JSONArray()).let { arr ->
                (0 until arr.length()).mapNotNull { j ->
                    val c = arr.optJSONObject(j) ?: return@mapNotNull null
                    RawCheck(
                        dimName = c.optString("dim_name").trim(),
                        status = c.optString("status").trim().uppercase(),
                        materialId = c.optString("material_id").trim().takeIf { v -> v.isNotEmpty() },
                        quote = c.optString("quote").trim().takeIf { v -> v.isNotEmpty() },
                        actualValue = c.optString("actual_value").trim().takeIf { v -> v.isNotEmpty() },
                        issue = c.optString("issue").trim().takeIf { v -> v.isNotEmpty() },
                        requirement = parseRequirement(c.optJSONObject("requirement")),
                    )
                }
            }
            val extras = (o.optJSONArray("extra_checks") ?: JSONArray()).let { arr ->
                (0 until arr.length()).mapNotNull { j ->
                    val c = arr.optJSONObject(j) ?: return@mapNotNull null
                    val name = c.optString("name").trim()
                    if (name.isEmpty()) return@mapNotNull null
                    RawExtraCheck(
                        name = name,
                        status = c.optString("status").trim().uppercase(),
                        materialId = c.optString("material_id").trim().takeIf { v -> v.isNotEmpty() },
                        quote = c.optString("quote").trim().takeIf { v -> v.isNotEmpty() },
                        actualValue = c.optString("actual_value").trim().takeIf { v -> v.isNotEmpty() },
                        issue = c.optString("issue").trim().takeIf { v -> v.isNotEmpty() },
                        why = c.optString("why").trim().takeIf { v -> v.isNotEmpty() },
                        source = c.optJSONObject("source")?.let { parseSource(it) },
                        requirement = parseRequirement(c.optJSONObject("requirement")),
                    )
                }
            }
            RawGroup(key, product, checks, extras)
        }
        return RawPrecaution(dims, groups)
    }

    private fun parseSource(o: JSONObject?): RawSource {
        if (o == null) return RawSource.COMMON
        return RawSource(
            kind = o.optString("kind").trim().uppercase().ifEmpty { "COMMON" },
            tier = o.optString("tier").trim().takeIf { it.isNotEmpty() },
            url = o.optString("url").trim().takeIf { it.isNotEmpty() },
            title = o.optString("title").trim().takeIf { it.isNotEmpty() },
            quote = o.optString("quote").trim().takeIf { it.isNotEmpty() },
        )
    }

    private fun parseRequirement(o: JSONObject?): RawRequirement? {
        if (o == null) return null
        val metric = o.optString("metric").trim()
        val requiredValue = o.optString("required_value").trim()
        if (metric.isEmpty() || requiredValue.isEmpty()) return null
        return RawRequirement(
            metric = metric,
            requiredValue = requiredValue,
            requiredNum = o.numberOrNull("required_num"),
            actualValue = o.optString("actual_value").trim().takeIf { it.isNotEmpty() },
            actualNum = o.numberOrNull("actual_num"),
            unit = o.optString("unit").trim().takeIf { it.isNotEmpty() },
            verdict = o.optString("verdict").trim().uppercase().ifEmpty { "UNKNOWN" },
            note = o.optString("note").trim().takeIf { it.isNotEmpty() },
        )
    }

    // ---- 校验与组装 ----

    private suspend fun assemble(
        sessionId: String,
        groupRecords: List<GroupRecord>,
        byGroup: Map<String, List<Material>>,
        views: Map<String, ViewDocText?>,
        points: Map<String, PointsText?>,
        useCase: PrecautionUseCase?,
        raw: RawPrecaution,
    ): Precaution {
        // 1. 会话级维度：过滤红线、去重、发号。
        val dimensions = ArrayList<PrecautionDimension>()
        val nameToId = LinkedHashMap<String, String>()
        val rawById = HashMap<String, RawDimension>()
        for (d in raw.dimensions) {
            if (dimensions.size >= MAX_DIMENSIONS) break
            if (!wordingOk(d.name) || !wordingOk(d.why)) continue
            val name = d.name.take(NAME_MAX)
            val key = normalizeName(name)
            if (key.isEmpty() || nameToId.containsKey(key)) continue
            val id = "sd_%04d".format(dimensions.size + 1)
            val source = resolveSource(d.source)
            nameToId[key] = id
            rawById[id] = d
            dimensions += PrecautionDimension(
                dimId = id,
                name = name,
                why = d.why,
                ask = d.ask?.take(ASK_MAX)?.takeIf { wordingOk(it) },
                source = source,
            )
        }
        if (dimensions.isEmpty()) {
            return Precaution(sessionId = sessionId, useCase = useCase, sessionDimensions = emptyList(), groups = emptyList())
        }

        // 2. 商品级逐项展开：模型按 group_key 给；缺的组按全 UNVERIFIABLE 补。
        val modelGroups = raw.groups.associateBy { it.groupKey }
        val groupsOut = ArrayList<PrecautionGroup>(groupRecords.size)
        for (record in groupRecords) {
            val members = byGroup[record.groupKey].orEmpty()
            if (members.isEmpty()) continue
            val modelGroup = modelGroups[record.groupKey]
            val title = modelGroup?.product?.title?.takeIf { it.isNotBlank() }
                ?: record.title.takeIf { it.isNotBlank() }
                ?: members.sortedBy { it.seq }.firstNotNullOfOrNull { materials.titleOf(it) }
                ?: "商品"
            val product = PrecautionProduct(
                title = title,
                model = modelGroup?.product?.model,
                categoryGuess = modelGroup?.product?.categoryGuess,
            )
            val checks = dimensions.map { dimension ->
                val rawCheck = modelGroup?.checks?.firstOrNull {
                    normalizeName(it.dimName).take(NAME_MAX) == normalizeName(dimension.name)
                }
                buildCheck(dimension, rawCheck, members, views, points)
            }
            val extras = ArrayList<PrecautionExtraCheck>()
            for (rawExtra in modelGroup?.extraChecks.orEmpty()) {
                if (extras.size >= MAX_EXTRA_CHECKS) break
                if (!wordingOk(rawExtra.name) || (rawExtra.why != null && !wordingOk(rawExtra.why))) continue
                buildExtra(rawExtra, members, views, points)?.let { extras += it }
            }
            groupsOut += PrecautionGroup(
                groupKey = record.groupKey,
                product = product,
                checks = checks,
                extraChecks = extras,
            )
        }

        return Precaution(
            sessionId = sessionId,
            useCase = useCase,
            sessionDimensions = dimensions,
            groups = groupsOut,
        )
    }

    private suspend fun buildCheck(
        dimension: PrecautionDimension,
        raw: RawCheck?,
        members: List<Material>,
        views: Map<String, ViewDocText?>,
        points: Map<String, PointsText?>,
    ): PrecautionCheck {
        val status = when (raw?.status) {
            "PRESENT" -> "PRESENT"
            "ABSENT" -> "ABSENT"
            else -> "UNVERIFIABLE"
        }
        val requirement = validateRequirement(raw?.requirement)
        if (status != "PRESENT") {
            return PrecautionCheck(
                dimId = dimension.dimId,
                status = status,
                issue = raw?.issue?.takeIf { wordingOk(it) },
                requirement = requirement,
            )
        }
        val hit = resolvePresent(raw, members, views, points) ?: return PrecautionCheck(
            dimId = dimension.dimId,
            status = "UNVERIFIABLE",
            issue = raw?.issue?.takeIf { wordingOk(it) },
            requirement = requirement,
        )
        val actual = actualFromCovered(dimension.name, raw, members, points)
        return PrecautionCheck(
            dimId = dimension.dimId,
            status = "PRESENT",
            materialId = hit.materialId,
            quote = hit.quote,
            box = hit.box,
            actualValue = actual,
            issue = raw?.issue?.takeIf { wordingOk(it) },
            requirement = requirement,
        )
    }

    private suspend fun buildExtra(
        raw: RawExtraCheck,
        members: List<Material>,
        views: Map<String, ViewDocText?>,
        points: Map<String, PointsText?>,
    ): PrecautionExtraCheck? {
        val status = when (raw.status) {
            "PRESENT" -> "PRESENT"
            "ABSENT" -> "ABSENT"
            else -> "UNVERIFIABLE"
        }
        val requirement = validateRequirement(raw.requirement)
        if (status != "PRESENT") {
            return PrecautionExtraCheck(
                name = raw.name,
                status = status,
                issue = raw.issue?.takeIf { wordingOk(it) },
                why = raw.why?.takeIf { wordingOk(it) },
                source = raw.source?.let { resolveSource(it) },
                requirement = requirement,
            )
        }
        val check = RawCheck(
            dimName = raw.name,
            status = raw.status,
            materialId = raw.materialId,
            quote = raw.quote,
            actualValue = raw.actualValue,
            issue = raw.issue,
            requirement = null,
        )
        val hit = resolvePresent(check, members, views, points) ?: return PrecautionExtraCheck(
            name = raw.name,
            status = "UNVERIFIABLE",
            issue = raw.issue?.takeIf { wordingOk(it) },
            why = raw.why?.takeIf { wordingOk(it) },
            source = raw.source?.let { resolveSource(it) },
            requirement = requirement,
        )
        return PrecautionExtraCheck(
            name = raw.name,
            status = "PRESENT",
            materialId = hit.materialId,
            quote = hit.quote,
            box = hit.box,
            actualValue = raw.actualValue?.takeIf { wordingOk(it) },
            issue = raw.issue?.takeIf { wordingOk(it) },
            why = raw.why?.takeIf { wordingOk(it) },
            source = raw.source?.let { resolveSource(it) },
            requirement = requirement,
        )
    }

    private data class Hit(val materialId: String, val quote: String, val box: List<Double>?)

    /**
     * PRESENT 的锚点复核：quote 必须在组内某份材料的 View 里严格命中；
     * 模型指定的 material_id 优先，但若那份里没有、别的组内材料里有，就改落到命中的那份
     * （模型常把同一组的两份材料记混）。
     */
    private fun resolvePresent(
        raw: RawCheck?,
        members: List<Material>,
        views: Map<String, ViewDocText?>,
        points: Map<String, PointsText?>,
    ): Hit? {
        val quote = raw?.quote?.trim().orEmpty()
        if (quote.isEmpty()) return null
        val preferred = raw?.materialId
        val ordered = members.sortedBy { if (it.materialId == preferred) 0 else 1 }
        for (material in ordered) {
            val view = views[material.materialId] ?: continue
            if (validator.indexOfQuote(quote, view.lines) < 0) continue
            val box = points[material.materialId]?.points
                ?.firstOrNull {
                    it.quote != null && normalizeName(it.quote) == normalizeName(quote) && it.box != null
                }?.box
            return Hit(material.materialId, quote, box)
        }
        return null
    }

    private fun actualFromCovered(
        dimName: String,
        raw: RawCheck?,
        members: List<Material>,
        points: Map<String, PointsText?>,
    ): String? {
        val quote = raw?.quote?.trim() ?: return null
        val preferred = raw.materialId
        val ordered = members.sortedBy { if (it.materialId == preferred) 0 else 1 }
        for (material in ordered) {
            val match = points[material.materialId]?.points.orEmpty().firstOrNull {
                it.quote != null && normalizeName(it.quote) == normalizeName(quote) && it.valueRaw != null
            }
            if (match != null) return match.valueRaw
        }
        return null
    }

    private fun validateRequirement(raw: RawRequirement?): PrecautionRequirement? {
        if (raw == null) return null
        var verdict = raw.verdict
        if (verdict !in setOf("MEETS", "BELOW", "UNKNOWN")) verdict = "UNKNOWN"
        // 门槛对比必须两个数都在，否则只能算「判不准」。
        if ((verdict == "MEETS" || verdict == "BELOW") &&
            (raw.actualNum == null || (raw.requiredNum == null && raw.requiredValue.isBlank()))
        ) {
            verdict = "UNKNOWN"
        }
        if (!wordingOk(raw.metric) || !wordingOk(raw.requiredValue)) return null
        return PrecautionRequirement(
            metric = raw.metric,
            requiredValue = raw.requiredValue,
            requiredNum = raw.requiredNum,
            actualValue = raw.actualValue?.takeIf { wordingOk(it) },
            actualNum = raw.actualNum,
            unit = raw.unit?.takeIf { wordingOk(it) },
            verdict = verdict,
            note = raw.note?.takeIf { wordingOk(it) },
        )
    }

    /**
     * 商品级外部参数：每个商品组单独调一次模型，先让模型从组内材料认商品身份
     * （品牌/系列/型号），再搜该商品标称参数，映射回 `checks[].external`。
     * 只展示、不判矛盾；对不上具体型号/系列的条目不生成。
     */
    private suspend fun enrichExternal(
        model: ModelClient,
        prompt: String,
        precaution: Precaution,
        byGroup: Map<String, List<Material>>,
        points: Map<String, PointsText?>,
    ): Precaution {
        if (precaution.sessionDimensions.isEmpty() || precaution.groups.isEmpty()) return precaution
        val dimsByKey = LinkedHashMap<String, PrecautionDimension>()
        for (d in precaution.sessionDimensions) dimsByKey[normalizeName(d.name).take(NAME_MAX)] = d

        val updated = ArrayList<PrecautionGroup>(precaution.groups.size)
        for (group in precaution.groups) {
            val groupMaterials = byGroup[group.groupKey].orEmpty()
            val payload = externalPayload(
                precaution.sessionId,
                group.product,
                groupMaterials,
                points,
                precaution.sessionDimensions,
                precaution.useCase,
            )
            val items = try {
                val raw = model.insightWithTools(payload, prompt, WEB_TOOLS)
                val json = ModelOutput.extractJsonObject(raw)
                if (json == null) emptyList() else parseExternalItems(json)
            } catch (e: Exception) {
                emptyList()
            }
            if (items.isEmpty()) {
                updated += group
                continue
            }
            val byDim = LinkedHashMap<String, RawExternal>()
            for (item in items) {
                val key = normalizeName(item.dimName).take(NAME_MAX)
                if (!dimsByKey.containsKey(key) || byDim.containsKey(key)) continue
                if (!wordingOk(item.value)) continue
                byDim[key] = item
            }
            val checks = group.checks.map { check ->
                val dim = precaution.sessionDimensions.firstOrNull { it.dimId == check.dimId }
                val item = dim?.let { byDim[normalizeName(it.name).take(NAME_MAX)] }
                if (item == null) check else resolveExternal(item)?.let { check.copy(external = it) } ?: check
            }
            updated += group.copy(checks = checks)
        }
        return precaution.copy(groups = updated)
    }

    private fun externalPayload(
        sessionId: String,
        product: PrecautionProduct,
        groupMaterials: List<Material>,
        points: Map<String, PointsText?>,
        dimensions: List<PrecautionDimension>,
        useCase: PrecautionUseCase?,
    ): String = JSONObject()
        .put("session_id", sessionId)
        .put("task", "external_params")
        .put("scene", scene)
        .put(
            "product",
            JSONObject()
                .put("title", product.title)
                .put("model", product.model ?: JSONObject.NULL)
                .put("category_guess", product.categoryGuess ?: JSONObject.NULL),
        )
        .put("materials", externalMaterials(groupMaterials, points))
        .put(
            "dimensions",
            JSONArray(
                dimensions.map {
                    JSONObject().put("name", it.name).put("why", it.why)
                },
            ),
        )
        .put("use_case", useCase?.let { JSONObject().put("raw", it.raw).put("tags", JSONArray(it.tags)) } ?: JSONObject.NULL)
        .toString()

    /** 让模型先认商品身份用的材料摘要：标题 + 每条原文开头，不带图片。 */
    private fun externalMaterials(
        groupMaterials: List<Material>,
        points: Map<String, PointsText?>,
    ): JSONArray = JSONArray(
        groupMaterials.take(6).map { material ->
            val lines = points[material.materialId]?.points.orEmpty()
                .mapNotNull { it.quote?.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .take(8)
            JSONObject()
                .put("material_id", material.materialId)
                .put("title", (materials.titleOf(material) ?: "").take(60))
                .put("key_lines", JSONArray(lines))
        },
    )

    private fun parseExternalItems(json: String): List<RawExternal> {
        val root = JSONObject(json)
        val arr = root.optJSONArray("items") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val dimName = o.optString("dim_name").trim()
            val value = o.optString("value").trim()
            if (dimName.isEmpty() || value.isEmpty()) return@mapNotNull null
            RawExternal(
                dimName = dimName,
                value = value,
                source = parseSource(o.optJSONObject("source")),
                match = o.optString("match").trim().uppercase(),
                matchedTitle = o.optString("matched_title").trim().takeIf { it.isNotEmpty() },
                note = o.optString("note").trim().takeIf { it.isNotEmpty() },
            )
        }
    }

    /** 外部标称必须有出处，且能对应到同型号/同系列：COMMON、无 match、无 matched_title 都丢弃。 */
    private suspend fun resolveExternal(item: RawExternal): PrecautionExternal? {
        val value = item.value.take(50)
        if (value.isBlank() || !wordingOk(value)) return null
        val match = item.match.takeIf { it == "EXACT" || it == "SERIES" } ?: return null
        val matchedTitle = item.matchedTitle?.take(60)?.takeIf { wordingOk(it) } ?: return null
        val source = resolveSource(item.source)
        if (source.kind == "COMMON") return null
        val note = item.note?.take(100)?.takeIf { wordingOk(it) }
        return PrecautionExternal(value = value, source = source, match = match, matchedTitle = matchedTitle, note = note)
    }

    /** 来源分级：SEARCHED 必须 D 抓正文复核；核不上降 UNVERIFIED，无网址退 COMMON。 */
    private suspend fun resolveSource(raw: RawSource): PrecautionSource {
        val kind = raw.kind.uppercase()
        if (kind == "COMMON") {
            return PrecautionSource(kind = "COMMON", title = raw.title)
        }
        val url = raw.url?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
            ?: return PrecautionSource(kind = "COMMON", title = raw.title)
        if (kind != "SEARCHED" || searchedBudget <= 0) {
            return PrecautionSource(kind = "UNVERIFIED", url = url, title = raw.title)
        }
        val pageFetcher = fetcher
            ?: return PrecautionSource(kind = "UNVERIFIED", url = url, title = raw.title)
        val quote = raw.quote?.takeIf { it.isNotBlank() }
            ?: return PrecautionSource(kind = "UNVERIFIED", url = url, title = raw.title)
        searchedBudget -= 1
        val page = runCatching { pageFetcher.fetch(url) }.getOrNull()
        val text = page?.takeIf { it.ok }?.text
        if (text == null || validator.indexOfQuote(quote, listOf(text)) < 0) {
            return PrecautionSource(kind = "UNVERIFIED", url = url, title = raw.title)
        }
        val tier = raw.tier?.uppercase()?.takeIf { it == "OFFICIAL" || it == "THIRD_PARTY" } ?: "THIRD_PARTY"
        return PrecautionSource(
            kind = "SEARCHED",
            tier = tier,
            url = url,
            title = raw.title,
            quote = quote,
            fetchedAt = clock(),
        )
    }

    private fun wordingOk(text: String): Boolean = validator.wordingOk(text, banned)

    private fun normalizeName(text: String): String = validator.normalize(text).lowercase()

    /** 单次生成最多复核这么多个 SEARCHED 出处，多出来的直接降 UNVERIFIED，避免一轮抓十几次。 */
    private var searchedBudget: Int = MAX_SEARCHED_FETCHES

    // ---- 盘上读 ----

    private fun loadView(material: Material): ViewDocText? {
        val file = File(rootDir, "views/${material.sessionId}/${material.materialId}.view.json")
        if (!file.isFile) return null
        val root = runCatching { JSONObject(file.readText(Charsets.UTF_8)) }.getOrNull() ?: return null
        val items = root.optJSONArray("items") ?: JSONArray()
        val lines = ArrayList<String>(items.length())
        for (i in 0 until items.length()) {
            val text = items.optJSONObject(i)?.optString("text").orEmpty()
            if (text.isNotBlank()) lines += text
        }
        return ViewDocText(lines)
    }

    private fun loadPoints(material: Material): PointsText? {
        val file = File(File(rootDir, material.rawPath).parentFile, "${material.materialId}.points.json")
        if (!file.isFile) return null
        val root = runCatching { JSONObject(file.readText(Charsets.UTF_8)) }.getOrNull() ?: return null
        val arr = root.optJSONArray("points") ?: JSONArray()
        val points = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            PointText(
                dim = o.optString("dim"),
                state = o.optString("state"),
                valueRaw = o.optString("value_raw").takeIf { it.isNotEmpty() && it != "null" },
                quote = o.optString("quote").takeIf { it.isNotEmpty() && it != "null" },
                box = o.optJSONArray("box")?.let { b -> (0 until b.length()).map { b.optDouble(it) } },
            )
        }
        return PointsText(points)
    }

    private data class ViewDocText(val lines: List<String>)
    private data class PointText(
        val dim: String,
        val state: String,
        val valueRaw: String?,
        val quote: String?,
        val box: List<Double>?,
    )
    private data class PointsText(val points: List<PointText>)

    private data class RawSource(
        val kind: String,
        val tier: String?,
        val url: String?,
        val title: String?,
        val quote: String?,
    ) {
        companion object {
            val COMMON = RawSource("COMMON", null, null, null, null)
        }
    }

    private data class RawDimension(
        val name: String,
        val why: String,
        val ask: String?,
        val source: RawSource,
    )

    private data class RawRequirement(
        val metric: String,
        val requiredValue: String,
        val requiredNum: Double?,
        val actualValue: String?,
        val actualNum: Double?,
        val unit: String?,
        val verdict: String,
        val note: String?,
    )

    private data class RawExternal(
        val dimName: String,
        val value: String,
        val source: RawSource,
        val match: String,
        val matchedTitle: String?,
        val note: String?,
    )

    private data class RawCheck(
        val dimName: String,
        val status: String,
        val materialId: String?,
        val quote: String?,
        val actualValue: String?,
        val issue: String?,
        val requirement: RawRequirement?,
    )

    private data class RawExtraCheck(
        val name: String,
        val status: String,
        val materialId: String?,
        val quote: String?,
        val actualValue: String?,
        val issue: String?,
        val why: String?,
        val source: RawSource?,
        val requirement: RawRequirement?,
    )

    private data class RawGroup(
        val groupKey: String,
        val product: PrecautionProduct?,
        val checks: List<RawCheck>,
        val extraChecks: List<RawExtraCheck>,
    )

    private data class RawPrecaution(
        val dimensions: List<RawDimension>,
        val groups: List<RawGroup>,
    )

    companion object {
        const val MAX_DIMENSIONS = 5
        const val MAX_EXTRA_CHECKS = 2
        const val MAX_SEARCHED_FETCHES = 8

        /**
         * DeepSeek 官方 Chat Completions 的服务端联网工具声明。
         *
         * 官方文档（guides/web_tools）：声明后由模型决定是否搜索，搜索与抓取都在服务端完成；
         * `tool_choice` 不能强制指定，`response_format` 只能为 text。非官方网关没有这个扩展，
         * [ModelClient.insightWithTools] 的默认实现会忽略它。
         */
        const val WEB_TOOLS = """[{"type":"deepseek_web_search"}]"""

        /** `insight.md` §2：`name` ≤ 10 字、`ask` ≤ 40 字；超长截断而不是拒绝，提示层不该为一句长文案整份失败。 */
        const val NAME_MAX = 10
        const val ASK_MAX = 40
    }

    private object PointsDims {
        val ALL = setOf("WHO", "WHAT", "COND", "UNTIL", "MONEY", "BASIS")
    }
}

private fun JSONObject.numberOrNull(name: String): Double? =
    if (!has(name) || isNull(name)) null else optDouble(name)

/** 提示层的落盘：`reports/precautions/<session_id>.json` 与同目录的 `.use_case.json`。 */
internal class PrecautionStore(private val rootDir: File) {

    fun load(sessionId: String): Precaution? {
        val file = fileOf(sessionId)
        if (!file.isFile) return null
        return runCatching { parse(JSONObject(file.readText(Charsets.UTF_8))) }.getOrNull()
    }

    fun save(precaution: Precaution) {
        val file = fileOf(precaution.sessionId)
        write(file, toJson(precaution))
    }

    fun loadUseCase(sessionId: String): PrecautionUseCase? {
        val file = useCaseFileOf(sessionId)
        if (!file.isFile) return null
        return runCatching {
            val o = JSONObject(file.readText(Charsets.UTF_8))
            val raw = o.optString("raw").trim()
            if (raw.isEmpty()) null else PrecautionUseCase(raw, (0 until (o.optJSONArray("tags")?.length() ?: 0))
                .map { o.getJSONArray("tags").optString(it) })
        }.getOrNull()
    }

    fun saveUseCase(sessionId: String, useCase: PrecautionUseCase) {
        write(
            useCaseFileOf(sessionId),
            JSONObject().put("raw", useCase.raw).put("tags", JSONArray(useCase.tags)),
        )
    }

    private fun write(file: File, root: JSONObject) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, ".${file.name}.tmp")
        tmp.writeText(root.toString(2), Charsets.UTF_8)
        try {
            java.nio.file.Files.move(
                tmp.toPath(), file.toPath(),
                java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                java.nio.file.StandardCopyOption.REPLACE_EXISTING,
            )
        } finally {
            tmp.delete()
        }
    }

    private fun fileOf(sessionId: String): File =
        File(File(rootDir, "reports/precautions"), "$sessionId.json")

    private fun useCaseFileOf(sessionId: String): File =
        File(File(rootDir, "reports/precautions"), "$sessionId.use_case.json")

    private fun toJson(p: Precaution): JSONObject = JSONObject().apply {
        put("schema_version", p.schemaVersion)
        put("session_id", p.sessionId)
        put("use_case", p.useCase?.let { u -> JSONObject().put("raw", u.raw).put("tags", JSONArray(u.tags)) } ?: JSONObject.NULL)
        put("session_dimensions", JSONArray(p.sessionDimensions.map { it.toJson() }))
        put("groups", JSONArray(p.groups.map { g ->
            JSONObject().apply {
                put("group_key", g.groupKey)
                put("product", JSONObject().apply {
                    put("title", g.product.title)
                    put("model", g.product.model ?: JSONObject.NULL)
                    put("category_guess", g.product.categoryGuess ?: JSONObject.NULL)
                })
                put("checks", JSONArray(g.checks.map { it.toJson() }))
                put("extra_checks", JSONArray(g.extraChecks.map { it.toJson() }))
            }
        }))
    }

    private fun parse(root: JSONObject): Precaution {
        val dims = (root.optJSONArray("session_dimensions") ?: JSONArray()).let { arr ->
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                PrecautionDimension(
                    dimId = o.optString("dim_id"),
                    name = o.optString("name"),
                    why = o.optString("why"),
                    ask = o.optString("ask").takeIf { it.isNotEmpty() },
                    source = parseSource(o.optJSONObject("source")),
                )
            }
        }
        val useCase = root.optJSONObject("use_case")?.let {
            PrecautionUseCase(
                raw = it.optString("raw"),
                tags = (0 until (it.optJSONArray("tags")?.length() ?: 0)).map { i -> it.getJSONArray("tags").optString(i) },
            )
        }
        val groups = (root.optJSONArray("groups") ?: JSONArray()).let { arr ->
            (0 until arr.length()).map { i ->
                val g = arr.getJSONObject(i)
                val product = g.optJSONObject("product")
                PrecautionGroup(
                    groupKey = g.optString("group_key"),
                    product = PrecautionProduct(
                        title = product?.optString("title").orEmpty(),
                        model = product?.optString("model").takeIf { !it.isNullOrEmpty() },
                        categoryGuess = product?.optString("category_guess").takeIf { !it.isNullOrEmpty() },
                    ),
                    checks = (g.optJSONArray("checks") ?: JSONArray()).let { cs ->
                        (0 until cs.length()).map { j -> parseCheck(cs.getJSONObject(j)) }
                    },
                    extraChecks = (g.optJSONArray("extra_checks") ?: JSONArray()).let { cs ->
                        (0 until cs.length()).map { j -> parseExtra(cs.getJSONObject(j)) }
                    },
                )
            }
        }
        return Precaution(
            schemaVersion = root.optString("schema_version", "1.0"),
            sessionId = root.optString("session_id"),
            useCase = useCase,
            sessionDimensions = dims,
            groups = groups,
        )
    }

    private fun parseSource(o: JSONObject?): PrecautionSource = PrecautionSource(
        kind = o?.optString("kind")?.ifEmpty { "COMMON" } ?: "COMMON",
        tier = o?.optString("tier")?.takeIf { it.isNotEmpty() },
        url = o?.optString("url")?.takeIf { it.isNotEmpty() },
        title = o?.optString("title")?.takeIf { it.isNotEmpty() },
        quote = o?.optString("quote")?.takeIf { it.isNotEmpty() },
        fetchedAt = o?.let { if (it.has("fetched_at") && !it.isNull("fetched_at")) it.optLong("fetched_at") else null },
    )

    private fun parseRequirement(o: JSONObject): PrecautionRequirement = PrecautionRequirement(
        metric = o.optString("metric"),
        requiredValue = o.optString("required_value"),
        requiredNum = o.numberOrNull("required_num"),
        actualValue = o.takeIf { it.has("actual_value") && !it.isNull("actual_value") }?.optString("actual_value"),
        actualNum = o.numberOrNull("actual_num"),
        unit = o.optString("unit").takeIf { it.isNotEmpty() },
        verdict = o.optString("verdict", "UNKNOWN"),
        note = o.optString("note").takeIf { it.isNotEmpty() },
    )

    private fun parseCheck(o: JSONObject): PrecautionCheck = PrecautionCheck(
        dimId = o.optString("dim_id"),
        status = o.optString("status", "UNVERIFIABLE"),
        materialId = o.optString("material_id").takeIf { it.isNotEmpty() },
        quote = o.optString("quote").takeIf { it.isNotEmpty() },
        box = o.optJSONArray("box")?.let { b -> (0 until b.length()).map { b.optDouble(it) } },
        actualValue = o.takeIf { it.has("actual_value") && !it.isNull("actual_value") }?.optString("actual_value"),
        issue = o.optString("issue").takeIf { it.isNotEmpty() },
        requirement = o.optJSONObject("requirement")?.let { parseRequirement(it) },
        external = o.optJSONObject("external")?.let { parseExternal(it) },
    )

    private fun parseExternal(o: JSONObject): PrecautionExternal = PrecautionExternal(
        value = o.optString("value"),
        source = parseSource(o.optJSONObject("source")),
        match = o.optString("match", "UNKNOWN"),
        matchedTitle = o.optString("matched_title").takeIf { it.isNotEmpty() },
        note = o.optString("note").takeIf { it.isNotEmpty() },
    )

    private fun parseExtra(o: JSONObject): PrecautionExtraCheck = PrecautionExtraCheck(
        name = o.optString("name"),
        status = o.optString("status", "UNVERIFIABLE"),
        materialId = o.optString("material_id").takeIf { it.isNotEmpty() },
        quote = o.optString("quote").takeIf { it.isNotEmpty() },
        box = o.optJSONArray("box")?.let { b -> (0 until b.length()).map { b.optDouble(it) } },
        actualValue = o.takeIf { it.has("actual_value") && !it.isNull("actual_value") }?.optString("actual_value"),
        issue = o.optString("issue").takeIf { it.isNotEmpty() },
        why = o.optString("why").takeIf { it.isNotEmpty() },
        source = o.optJSONObject("source")?.let { parseSource(it) },
        requirement = o.optJSONObject("requirement")?.let { parseRequirement(it) },
    )

    private fun PrecautionDimension.toJson(): JSONObject = JSONObject().apply {
        put("dim_id", dimId)
        put("name", name)
        put("why", why)
        if (ask != null) put("ask", ask)
        put("source", source.toJson())
    }

    private fun PrecautionCheck.toJson(): JSONObject = JSONObject().apply {
        put("dim_id", dimId)
        put("status", status)
        if (materialId != null) put("material_id", materialId)
        if (quote != null) put("quote", quote)
        if (box != null) put("box", JSONArray(box))
        put("actual_value", actualValue ?: JSONObject.NULL)
        if (issue != null) put("issue", issue)
        if (requirement != null) put("requirement", requirement.toJson())
        if (external != null) put("external", external.toJson())
    }

    private fun PrecautionExternal.toJson(): JSONObject = JSONObject().apply {
        put("value", value)
        put("source", source.toJson())
        put("match", match)
        if (matchedTitle != null) put("matched_title", matchedTitle)
        if (note != null) put("note", note)
    }

    private fun PrecautionExtraCheck.toJson(): JSONObject = JSONObject().apply {
        put("name", name)
        put("status", status)
        if (materialId != null) put("material_id", materialId)
        if (quote != null) put("quote", quote)
        if (box != null) put("box", JSONArray(box))
        put("actual_value", actualValue ?: JSONObject.NULL)
        if (issue != null) put("issue", issue)
        if (why != null) put("why", why)
        if (source != null) put("source", source.toJson())
        if (requirement != null) put("requirement", requirement.toJson())
    }

    private fun PrecautionSource.toJson(): JSONObject = JSONObject().apply {
        put("kind", kind)
        if (tier != null) put("tier", tier)
        if (url != null) put("url", url)
        if (title != null) put("title", title)
        if (quote != null) put("quote", quote)
        if (fetchedAt != null) put("fetched_at", fetchedAt)
    }

    private fun PrecautionRequirement.toJson(): JSONObject = JSONObject().apply {
        put("metric", metric)
        put("required_value", requiredValue)
        if (requiredNum != null) put("required_num", requiredNum)
        put("actual_value", actualValue ?: JSONObject.NULL)
        if (actualNum != null) put("actual_num", actualNum)
        if (unit != null) put("unit", unit)
        put("verdict", verdict)
        if (note != null) put("note", note)
    }
}
