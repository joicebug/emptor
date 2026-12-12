package com.emptor.engine.precaution

import com.emptor.engine.analyze.ModelClient
import com.emptor.engine.analyze.ModelOutput
import com.emptor.engine.analyze.PointsDoc
import com.emptor.engine.analyze.PromptRepository
import com.emptor.engine.group.GroupRecord
import com.emptor.engine.store.EngineFailure
import com.emptor.engine.store.ErrorCode
import com.emptor.engine.store.Material
import com.emptor.engine.store.MaterialStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 购前须知（Precaution）的生成入口。
 *
 * 位置：**提示层**，不是发现层。产出只用于「告诉用户该看什么」，
 * 不进 findings、不计入待确认、不进证据包（契约见 `contracts/schemas/precaution.schema.json`）。
 *
 * 三步：
 * 1. [prepare] 把会话数据拼成 `insight.md` 要求的输入（按组给 product / covered / missing_dims）；
 * 2. 调模型一次，拿回 `dimensions[] + groups[].checks[]`；
 * 3. [PrecautionValidator] 判结构与出处，不过就重试一次，两次都不过抛 `E_SCHEMA_INVALID`。
 *
 * 没有模型、或所有商品组都拿不到商品身份时返回 null——**不猜、不硬凑**，
 * 与 `insight.md` §1「没有商品身份的组跳过」一致。
 */
class PrecautionService(
    /** 引擎私有根（与 `materials/` 同级），产出一律写到 `reports/precautions/` 下。 */
    private val reportDir: File,
    private val client: ModelClient?,
    private val prompts: PromptRepository,
    private val materialsOf: (String) -> List<Material>,
    private val groupsOf: (String) -> List<GroupRecord>,
    private val pointsOf: (Material) -> PointsDoc?,
    private val validator: PrecautionValidator = PrecautionValidator(),
    private val scene: String = "UNKNOWN",
    private val attempts: Int = 2,
) {

    /** 拼好的输入、以及本次真正送进模型的组（没商品身份的组会被跳过）。 */
    data class Prepared(
        val payload: JSONObject,
        val groupKeys: List<String>,
        val skippedGroups: List<String>,
    )

    fun load(sessionId: String): Precaution? {
        val file = fileOf(sessionId)
        if (!file.isFile) return null
        val root = runCatching { JSONObject(file.readText(Charsets.UTF_8)) }.getOrNull() ?: return null
        return runCatching { fromContract(root, sessionId) }.getOrNull()
    }

    /** 只拼输入，不调模型——给单测与「先看会送什么」用。 */
    fun prepare(sessionId: String, useCase: String? = null): Prepared? {
        val materials = materialsOf(sessionId).filter { it.state != MaterialStore.STATE_DELETED }
        if (materials.isEmpty()) return null
        val groups = groupsOf(sessionId).filter { it.groupKey.isNotBlank() }
        if (groups.isEmpty()) return null

        val payloadGroups = JSONArray()
        val used = ArrayList<String>()
        val skipped = ArrayList<String>()
        for (g in groups) {
            val members = materials.filter { it.productKey == g.groupKey }.sortedBy { it.seq }
            if (members.isEmpty()) continue
            val points = members.mapNotNull { m -> pointsOf(m)?.let { m to it } }
            val title = points.asSequence()
                .flatMap { (_, doc) -> doc.points.asSequence() }
                .firstOrNull { it.dim == "WHAT" && it.state == "VALUE" && !it.valueRaw.isNullOrBlank() }
                ?.valueRaw
            if (title.isNullOrBlank()) {
                skipped += g.groupKey
                continue
            }
            val covered = JSONArray()
            val seenDims = HashSet<String>()
            for ((m, doc) in points) {
                for (p in doc.points) {
                    seenDims += p.dim
                    if (p.quote == null) continue
                    if (p.state == "MISSING") continue
                    covered.put(
                        JSONObject()
                            .put("dim", p.dim)
                            .put("value_raw", p.valueRaw ?: JSONObject.NULL)
                            .put("material_id", m.materialId)
                            .put("quote", p.quote),
                    )
                }
            }
            val missing = DIMS.filter { it !in seenDims }
            payloadGroups.put(
                JSONObject()
                    .put("group_key", g.groupKey)
                    .put(
                        "product",
                        JSONObject()
                            .put("title", title)
                            .put("model", JSONObject.NULL)
                            .put("category_guess", JSONObject.NULL),
                    )
                    .put("covered", covered)
                    .put("missing_dims", JSONArray(missing)),
            )
            used += g.groupKey
        }
        if (payloadGroups.length() == 0) return null

        val materialsSummary = JSONArray()
        materials.map { Triple(it.sourceKind, it.pageKind ?: "OTHER", it.provenance) }
            .distinct()
            .forEach { (kind, pageKind, provenance) ->
                materialsSummary.put(
                    JSONObject().put("kind", kind).put("page_kind", pageKind).put("provenance", provenance),
                )
            }

        val payload = JSONObject()
            .put("session_id", sessionId)
            .put("groups", payloadGroups)
            .put("materials", materialsSummary)
            .put("scene", scene)
        if (!useCase.isNullOrBlank()) {
            payload.put("use_case", JSONObject().put("raw", useCase.trim()).put("tags", JSONArray()))
        }
        return Prepared(payload, used, skipped)
    }

    /**
     * 生成一份购前须知。
     *
     * 返回 null 的三种情况：没配模型、没有已分组材料、所有组都拿不到商品身份。
     * 这三种都**不该报错**——提示层是加分项，缺了不影响核对主链路。
     */
    suspend fun generate(sessionId: String, useCase: String? = null): Precaution? {
        val c = client ?: return null
        val prepared = prepare(sessionId, useCase) ?: return null
        val prompt = prompts.insight()
        var lastErrors: List<String> = emptyList()

        for (attempt in 1..attempts) {
            val raw = runCatching { c.extractPoints(prepared.payload.toString(), prompt) }.getOrElse { e ->
                throw EngineFailure(ErrorCode.SCHEMA_INVALID, "购前须知调用失败：${e.message}")
            }
            val json = ModelOutput.extractJsonObject(raw)
            if (json == null) {
                lastErrors = listOf("第 $attempt 次：输出里找不到 JSON 对象")
                continue
            }
            val parsed = Precaution.parse(JSONObject(json), sessionId)
            if (parsed.errors.isNotEmpty()) {
                lastErrors = parsed.errors.map { "第 $attempt 次：$it" }
                continue
            }
            val errors = validator.validate(
                parsed.precaution,
                quotesOf = { materialId -> quotesOf(sessionId, materialId) },
                kindOf = { materialId -> kindOf(sessionId, materialId) },
            )
            if (errors.isEmpty()) {
                save(parsed.precaution)
                return parsed.precaution
            }
            lastErrors = errors.map { "第 $attempt 次：$it" }
        }

        throw EngineFailure(
            ErrorCode.SCHEMA_INVALID,
            "购前须知不合 precaution 契约（已试 $attempts 次）：${lastErrors.take(3).joinToString("；")}",
        )
    }

    private fun quotesOf(sessionId: String, materialId: String): List<String> {
        val material = materialsOf(sessionId).firstOrNull { it.materialId == materialId } ?: return emptyList()
        val doc = pointsOf(material) ?: return emptyList()
        return doc.points.mapNotNull { it.quote }
    }

    private fun kindOf(sessionId: String, materialId: String): String? =
        materialsOf(sessionId).firstOrNull { it.materialId == materialId }?.sourceKind

    private fun save(precaution: Precaution) {
        val dir = File(reportDir, "reports/precautions").apply { mkdirs() }
        val target = File(dir, "${precaution.sessionId}.json")
        val tmp = File(dir, ".${precaution.sessionId}-${System.nanoTime()}.json")
        tmp.writeText(precaution.toJson().toString(2), Charsets.UTF_8)
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
    }

    private fun fileOf(sessionId: String) = File(reportDir, "reports/precautions/$sessionId.json")

    private companion object {
        val DIMS = listOf("WHO", "WHAT", "COND", "UNTIL", "MONEY", "BASIS")

        /** 契约形态 → 内存形态（读盘回放用；结构与 [Precaution.toJson] 对称）。 */
        fun fromContract(root: JSONObject, sessionId: String): Precaution {
            val dims = ArrayList<SessionDimension>()
            val arr = root.optJSONArray("session_dimensions") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                dims += SessionDimension(
                    dimId = o.optString("dim_id"),
                    name = o.optString("name"),
                    why = o.optString("why"),
                    ask = o.optString("ask").takeIf { it.isNotBlank() },
                    source = PrecautionSource.parse(o.optJSONObject("source") ?: JSONObject()),
                )
            }
            val groups = ArrayList<GroupPrecaution>()
            val gArr = root.optJSONArray("groups") ?: JSONArray()
            for (i in 0 until gArr.length()) {
                val g = gArr.getJSONObject(i)
                val checks = ArrayList<PrecautionCheck>()
                (0 until (g.optJSONArray("checks")?.length() ?: 0)).forEach { j ->
                    val c = g.getJSONArray("checks").getJSONObject(j)
                    checks += PrecautionCheck(
                        dimId = c.optString("dim_id"),
                        status = c.optString("status"),
                        materialId = c.optString("material_id").takeIf { it.isNotBlank() },
                        quote = c.optString("quote").takeIf { it.isNotBlank() },
                        box = c.optJSONArray("box")?.let { b -> (0 until b.length()).map { b.optDouble(it) } },
                        actualValue = c.optString("actual_value").takeIf { it.isNotBlank() },
                        issue = c.optString("issue").takeIf { it.isNotBlank() },
                        requirement = c.optJSONObject("requirement")?.let { Requirement.parse(it) },
                    )
                }
                val extras = ArrayList<ExtraCheck>()
                (0 until (g.optJSONArray("extra_checks")?.length() ?: 0)).forEach { j ->
                    val e = g.getJSONArray("extra_checks").getJSONObject(j)
                    extras += ExtraCheck(
                        name = e.optString("name"),
                        status = e.optString("status"),
                        issue = e.optString("issue").takeIf { it.isNotBlank() },
                        why = e.optString("why").takeIf { it.isNotBlank() },
                        source = PrecautionSource.parse(e.optJSONObject("source") ?: JSONObject()),
                    )
                }
                groups += GroupPrecaution(g.optString("group_key"), checks, extras)
            }
            return Precaution(sessionId = sessionId, dimensions = dims, groups = groups)
        }
    }
}

