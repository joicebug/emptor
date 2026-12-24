package com.emptor.engine.journey

import com.emptor.engine.api.Anchor
import com.emptor.engine.api.Intent
import com.emptor.engine.api.Offer
import com.emptor.engine.api.OutcomeEvent
import com.emptor.engine.api.PassPlan
import com.emptor.engine.api.Preference
import com.emptor.engine.api.Purchase
import com.emptor.engine.api.RechargeInfo
import com.emptor.engine.store.EngineFailure
import com.emptor.engine.store.ErrorCode
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** 省赛 M1—M5 的本机快照。首版全部放一个文件：`journey/state.json`。 */
internal data class JourneySnapshot(
    val intents: List<Intent> = emptyList(),
    val offers: List<Offer> = emptyList(),
    val purchases: List<Purchase> = emptyList(),
    val outcomes: List<OutcomeEvent> = emptyList(),
    val preferences: List<Preference> = emptyList(),
)

/**
 * 省赛数据的唯一落盘点。
 *
 * 写策略：同目录临时文件 → `FileDescriptor.sync()` → `ATOMIC_MOVE + REPLACE_EXISTING`。
 * 失败时旧 `state.json` 原样保留。读到损坏文件或更高 schema_version 时抛 `E_SCHEMA_INVALID`，
 * **不覆盖**原文件。临时文件不参与读取，所以进程中途被杀留下的 `.state-*.tmp` 会被忽略。
 */
internal class JourneyStore(rootDir: File) {

    private val dir = File(rootDir, "journey")
    private val file = File(dir, "state.json")

    fun exists(): Boolean = file.isFile

    @Synchronized
    fun load(): JourneySnapshot {
        if (!file.isFile) return JourneySnapshot()
        val root = try {
            JSONObject(file.readText(Charsets.UTF_8))
        } catch (e: Exception) {
            throw EngineFailure(ErrorCode.SCHEMA_INVALID, "省赛存储损坏：journey/state.json，已停止写入，请从备份恢复", e)
        }
        val version = root.optInt("schema_version", -1)
        if (version != CURRENT_VERSION) {
            throw EngineFailure(
                ErrorCode.SCHEMA_INVALID,
                if (version > CURRENT_VERSION) {
                    "省赛存储版本高于当前支持（$version > $CURRENT_VERSION），已停止写入，请升级应用"
                } else {
                    "省赛存储版本未知（$version），已停止写入"
                },
            )
        }
        return try {
            JourneySnapshot(
                intents = objects(root, "intents").map(::parseIntent),
                offers = objects(root, "offers").map(::parseOffer),
                purchases = objects(root, "purchases").map(::parsePurchase),
                outcomes = objects(root, "outcomes").map(::parseOutcome),
                preferences = objects(root, "preferences").map(::parsePreference),
            )
        } catch (e: EngineFailure) {
            throw e
        } catch (e: Exception) {
            throw EngineFailure(ErrorCode.SCHEMA_INVALID, "省赛存储字段损坏：journey/state.json，已停止写入", e)
        }
    }

    @Synchronized
    fun save(snapshot: JourneySnapshot) {
        if (!dir.exists() && !dir.mkdirs()) {
            throw EngineFailure(ErrorCode.STORAGE_FAILED, "省赛存储目录建不起来：${dir.absolutePath}")
        }
        val root = JSONObject().apply {
            put("schema_version", CURRENT_VERSION)
            put("intents", JSONArray(snapshot.intents.map(::intentJson)))
            put("offers", JSONArray(snapshot.offers.map(::offerJson)))
            put("purchases", JSONArray(snapshot.purchases.map(::purchaseJson)))
            put("outcomes", JSONArray(snapshot.outcomes.map(::outcomeJson)))
            put("preferences", JSONArray(snapshot.preferences.map(::preferenceJson)))
        }
        val tmp = File(dir, ".state-${System.nanoTime()}.tmp")
        try {
            FileOutputStream(tmp).use { out ->
                out.write(root.toString(2).toByteArray(Charsets.UTF_8))
                out.flush()
                out.fd.sync()
            }
            try {
                Files.move(
                    tmp.toPath(), file.toPath(),
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING,
                )
            } catch (e: java.nio.file.AtomicMoveNotSupportedException) {
                Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (e: Exception) {
            throw EngineFailure(ErrorCode.STORAGE_FAILED, "省赛存储写入失败，旧数据已保留，可重试", e)
        } finally {
            runCatching { tmp.delete() }
        }
    }

    private fun objects(root: JSONObject, key: String): List<JSONObject> {
        val array = root.optJSONArray(key) ?: return emptyList()
        return (0 until array.length()).map { array.getJSONObject(it) }
    }

    private fun parseIntent(o: JSONObject) = Intent(
        sessionId = o.optString("session_id", ""),
        purpose = o.optString("purpose", ""),
        budgetMinor = o.longOrNull("budget_minor"),
        currency = o.optString("currency", "CNY"),
        requiredConditions = o.stringArray("required_conditions"),
        usePersonalHistory = o.optBoolean("use_personal_history", true),
        updatedAt = o.optLong("updated_at", 0L),
    )

    private fun intentJson(i: Intent) = JSONObject().apply {
        put("session_id", i.sessionId)
        put("purpose", i.purpose)
        putNullable("budget_minor", i.budgetMinor)
        put("currency", i.currency)
        put("required_conditions", JSONArray(i.requiredConditions))
        put("use_personal_history", i.usePersonalHistory)
        put("updated_at", i.updatedAt)
    }

    private fun parseOffer(o: JSONObject) = Offer(
        offerId = o.optString("offer_id", ""),
        sessionId = o.optString("session_id", ""),
        groupKey = o.optString("group_key", ""),
        version = o.optInt("version", 0),
        selectedSpec = o.optString("selected_spec", ""),
        deliveryKind = o.optString("delivery_kind", "UNKNOWN"),
        title = o.stringOrNull("title"),
        merchant = o.stringOrNull("merchant"),
        channel = o.stringOrNull("channel"),
        region = o.stringOrNull("region"),
        validity = o.stringOrNull("validity"),
        payableMinor = o.longOrNull("payable_minor"),
        currency = o.stringOrNull("currency"),
        quantityValue = o.stringOrNull("quantity_value"),
        quantityUnit = o.stringOrNull("quantity_unit"),
        quantityCount = o.optInt("quantity_count", 1),
        comparisonKey = o.stringOrNull("comparison_key"),
        sources = parseAnchors(o.optJSONArray("sources")),
        capturedAt = o.optLong("captured_at", 0L),
        createdAt = o.optLong("created_at", 0L),
        updatedAt = o.optLong("updated_at", 0L),
        current = o.optBoolean("current", false),
        passPlan = o.optJSONObject("pass_plan")?.let(::parsePassPlan),
        recharge = o.optJSONObject("recharge")?.let(::parseRecharge),
    )

    private fun offerJson(o: Offer) = JSONObject().apply {
        put("offer_id", o.offerId)
        put("session_id", o.sessionId)
        put("group_key", o.groupKey)
        put("version", o.version)
        put("selected_spec", o.selectedSpec)
        put("delivery_kind", o.deliveryKind)
        putNullable("title", o.title)
        putNullable("merchant", o.merchant)
        putNullable("channel", o.channel)
        putNullable("region", o.region)
        putNullable("validity", o.validity)
        putNullable("payable_minor", o.payableMinor)
        putNullable("currency", o.currency)
        putNullable("quantity_value", o.quantityValue)
        putNullable("quantity_unit", o.quantityUnit)
        put("quantity_count", o.quantityCount)
        putNullable("comparison_key", o.comparisonKey)
        put("sources", JSONArray(o.sources.map(::anchorJson)))
        put("captured_at", o.capturedAt)
        put("created_at", o.createdAt)
        put("updated_at", o.updatedAt)
        put("current", o.current)
        put("pass_plan", o.passPlan?.let(::passPlanJson) ?: JSONObject.NULL)
        put("recharge", o.recharge?.let(::rechargeJson) ?: JSONObject.NULL)
    }

    private fun parsePassPlan(o: JSONObject) = PassPlan(
        remainingUses = if (!o.has("remaining_uses") || o.isNull("remaining_uses")) null else o.optInt("remaining_uses"),
        remainingWeeks = o.stringOrNull("remaining_weeks"),
        plannedPerWeek = o.stringOrNull("planned_per_week"),
        startedAt = o.longOrNull("started_at"),
        validUntil = o.longOrNull("valid_until"),
    )

    private fun passPlanJson(p: PassPlan) = JSONObject().apply {
        put("remaining_uses", p.remainingUses ?: JSONObject.NULL)
        putNullable("remaining_weeks", p.remainingWeeks)
        putNullable("planned_per_week", p.plannedPerWeek)
        put("started_at", p.startedAt ?: JSONObject.NULL)
        put("valid_until", p.validUntil ?: JSONObject.NULL)
    }

    private fun parseRecharge(o: JSONObject) = RechargeInfo(
        baseCredit = o.stringOrNull("base_credit"),
        firstTopUpBonus = o.stringOrNull("first_top_up_bonus"),
        bonusCondition = o.stringOrNull("bonus_condition"),
    )

    private fun rechargeJson(r: RechargeInfo) = JSONObject().apply {
        putNullable("base_credit", r.baseCredit)
        putNullable("first_top_up_bonus", r.firstTopUpBonus)
        putNullable("bonus_condition", r.bonusCondition)
    }

    private fun parsePurchase(o: JSONObject) = Purchase(
        purchaseId = o.optString("purchase_id", ""),
        sessionId = o.optString("session_id", ""),
        requestId = o.optString("request_id", ""),
        offerSnapshot = parseOffer(o.getJSONObject("offer_snapshot")),
        paidMinor = o.optLong("paid_minor", 0L),
        currency = o.optString("currency", ""),
        quantityValue = o.stringOrNull("quantity_value"),
        quantityUnit = o.stringOrNull("quantity_unit"),
        quantityCount = o.optInt("quantity_count", 1),
        comparisonKey = o.stringOrNull("comparison_key"),
        feeScope = o.stringOrNull("fee_scope"),
        purchasedAt = o.optLong("purchased_at", 0L),
        sourceOrderNo = o.stringOrNull("source_order_no"),
        sourceLineNo = o.stringOrNull("source_line_no"),
        evidence = parseAnchors(o.optJSONArray("evidence")),
        note = o.stringOrNull("note"),
        createdAt = o.optLong("created_at", 0L),
        duplicateOf = o.stringOrNull("duplicate_of"),
        sourceAvailable = o.optBoolean("source_available", true),
        manual = o.optBoolean("manual", false),
    )

    private fun purchaseJson(p: Purchase) = JSONObject().apply {
        put("purchase_id", p.purchaseId)
        put("session_id", p.sessionId)
        put("request_id", p.requestId)
        put("offer_snapshot", offerJson(p.offerSnapshot))
        put("paid_minor", p.paidMinor)
        put("currency", p.currency)
        putNullable("quantity_value", p.quantityValue)
        putNullable("quantity_unit", p.quantityUnit)
        put("quantity_count", p.quantityCount)
        putNullable("comparison_key", p.comparisonKey)
        putNullable("fee_scope", p.feeScope)
        put("purchased_at", p.purchasedAt)
        putNullable("source_order_no", p.sourceOrderNo)
        putNullable("source_line_no", p.sourceLineNo)
        put("evidence", JSONArray(p.evidence.map(::anchorJson)))
        putNullable("note", p.note)
        put("created_at", p.createdAt)
        putNullable("duplicate_of", p.duplicateOf)
        put("source_available", p.sourceAvailable)
        put("manual", p.manual)
    }

    private fun parseOutcome(o: JSONObject) = OutcomeEvent(
        outcomeId = o.optString("outcome_id", ""),
        purchaseId = o.optString("purchase_id", ""),
        requestId = o.stringOrNull("request_id"),
        commitment = o.optString("commitment", ""),
        actualResult = o.optString("actual_result", ""),
        status = o.optString("status", "PENDING"),
        occurredAt = o.optLong("occurred_at", 0L),
        refundMinor = o.longOrNull("refund_minor"),
        provenance = o.optString("provenance", "USER_NOTE"),
        note = o.stringOrNull("note"),
        evidence = parseAnchors(o.optJSONArray("evidence")),
        createdAt = o.optLong("created_at", 0L),
        correctsOutcomeId = o.stringOrNull("corrects_outcome_id"),
        refundSettled = o.optBoolean("refund_settled", false),
    )

    private fun outcomeJson(e: OutcomeEvent) = JSONObject().apply {
        put("outcome_id", e.outcomeId)
        put("purchase_id", e.purchaseId)
        putNullable("request_id", e.requestId)
        put("commitment", e.commitment)
        put("actual_result", e.actualResult)
        put("status", e.status)
        put("occurred_at", e.occurredAt)
        putNullable("refund_minor", e.refundMinor)
        put("provenance", e.provenance)
        putNullable("note", e.note)
        put("evidence", JSONArray(e.evidence.map(::anchorJson)))
        put("created_at", e.createdAt)
        putNullable("corrects_outcome_id", e.correctsOutcomeId)
        put("refund_settled", e.refundSettled)
    }

    private fun parsePreference(o: JSONObject) = Preference(
        preferenceId = o.optString("preference_id", ""),
        sessionId = o.optString("session_id", ""),
        condition = o.optString("condition", ""),
        reminder = o.optString("reminder", ""),
        scope = o.optString("scope", "ANY"),
        sourcePurchaseId = o.stringOrNull("source_purchase_id"),
        sourceOutcomeId = o.stringOrNull("source_outcome_id"),
        authorized = o.optBoolean("authorized", false),
        active = o.optBoolean("active", false),
        requestId = o.stringOrNull("request_id"),
        createdAt = o.optLong("created_at", 0L),
        updatedAt = o.optLong("updated_at", 0L),
        revokedAt = o.longOrNull("revoked_at"),
    )

    private fun preferenceJson(p: Preference) = JSONObject().apply {
        put("preference_id", p.preferenceId)
        put("session_id", p.sessionId)
        put("condition", p.condition)
        put("reminder", p.reminder)
        put("scope", p.scope)
        putNullable("source_purchase_id", p.sourcePurchaseId)
        putNullable("source_outcome_id", p.sourceOutcomeId)
        put("authorized", p.authorized)
        put("active", p.active)
        putNullable("request_id", p.requestId)
        put("created_at", p.createdAt)
        put("updated_at", p.updatedAt)
        putNullable("revoked_at", p.revokedAt)
    }

    private fun parseAnchors(a: JSONArray?): List<Anchor> {
        if (a == null) return emptyList()
        return (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            Anchor(
                materialId = o.optString("material_id", ""),
                box = o.optJSONArray("box")?.let { b -> (0 until b.length()).map { b.getDouble(it) } },
                quote = o.optString("quote", ""),
            )
        }
    }

    private fun anchorJson(a: Anchor) = JSONObject().apply {
        put("material_id", a.materialId)
        put("box", a.box?.let { JSONArray(it) } ?: JSONObject.NULL)
        put("quote", a.quote)
    }

    private fun JSONObject.putNullable(key: String, value: Any?) {
        put(key, value ?: JSONObject.NULL)
    }

    private fun JSONObject.stringOrNull(key: String): String? =
        if (!has(key) || isNull(key)) null else optString(key).takeIf { it.isNotEmpty() }

    private fun JSONObject.longOrNull(key: String): Long? =
        if (!has(key) || isNull(key)) null else optLong(key)

    private fun JSONObject.stringArray(key: String): List<String> {
        val a = optJSONArray(key) ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optString(it).takeIf { s -> s.isNotEmpty() } }
    }

    private companion object {
        const val CURRENT_VERSION = 1
    }
}
