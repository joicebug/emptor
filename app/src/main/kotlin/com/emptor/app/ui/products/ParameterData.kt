package com.emptor.app.ui.products

import android.content.Context
import com.emptor.engine.api.*
import org.json.JSONArray
import org.json.JSONObject

internal data class Interests(
    val keys: List<String> = emptyList(),
    val required: Set<String> = emptySet(),
    val excluded: Set<String> = emptySet(),
    val initialized: Boolean = false,
    val updated: Long = 0,
) {
    fun toggle(key: String): Interests = if (key in keys)
        copy(keys = keys - key, required = required - key, initialized = true)
    else copy(keys = keys + key, initialized = true)

    fun requireKey(key: String) = copy(
        keys = (keys + key).distinct(),
        required = if (key in required) required - key else required + key,
        initialized = true,
    )

    fun fromMessage(message: String, catalog: List<String>): Interests {
        var next = this
        for (clause in message.split('，', '。', ',', '；', '\n')) {
            val remove = Regex("不再关注|取消关注|不关心|不用看|不需要").containsMatchIn(clause)
            val must = Regex("必须|硬要求|一定要|不得超过|不能超过|不超过|低于|不高于").containsMatchIn(clause)
            if (!remove && !must && !Regex("关注|关心|在意|看重|想看|需要|重视").containsMatchIn(clause)) continue
            for (key in mentioned(clause, catalog)) {
                if (remove == (key in next.keys)) next = next.toggle(key)
                if (!remove && must && key !in next.required) next = next.requireKey(key)
            }
        }
        return next
    }
}

// Only display preferences are persisted. Evidence and dialogue stay in the engine.
internal class InterestStore(context: Context) {
    private val prefs = context.getSharedPreferences("session_parameters_v1", Context.MODE_PRIVATE)
    fun read(id: String): Interests {
        val raw = prefs.getString(id, null) ?: return Interests()
        return runCatching {
            val o = JSONObject(raw)
            fun values(name: String) = o.getJSONArray(name).let { a -> List(a.length()) { a.getString(it) } }
            Interests(values("keys"), values("required").toSet(), values("excluded").toSet(), true, o.optLong("updated"))
        }.getOrDefault(Interests())
    }

    fun save(id: String, state: Interests) {
        prefs.edit().putString(id, JSONObject().put("keys", JSONArray(state.keys))
            .put("required", JSONArray(state.required)).put("excluded", JSONArray(state.excluded))
            .put("updated", System.currentTimeMillis()).toString()).apply()
    }

    fun remove(id: String) { prefs.edit().remove(id).apply() }
}

internal val tradeKeys = ComparisonDimension.entries.map { it.title }
private val byCategory = listOf(
    "电脑|笔记本|轻薄本|游戏本" to listOf("重量","内存","显卡","显卡功耗","屏幕","续航","处理器","硬盘"),
    "椅|腰托" to listOf("腰托","坐深","扶手","承重","椅背","头枕"),
    "手机|iPhone" to listOf("容量","电池","屏幕","影像","处理器","重量"),
    "相机|镜头" to listOf("型号","电池","快门次数","焦距","重量"),
    "耳机" to listOf("降噪","续航","延迟","编码"),
    "键盘" to listOf("轴体","键数","连接方式","配色"),
    "会员|订阅|课程|网课" to listOf("有效期","自动续费","课时","回放","设备限制"),
)
internal fun initialInterests(text: String): Interests {
    val keys = (tradeKeys + byCategory.flatMap { it.second }).distinct()
    val requested = Interests().fromMessage(text,keys)
    if (requested.keys.isEmpty()) return requested
    return requested.copy(keys=(requested.keys + "价格").distinct())
}

private val aliases = mapOf("重量" to listOf("机身重","净重","整机重","机重"), "价格" to listOf("售价","到手价","报价","标价"),
    "内存" to listOf("RAM"), "处理器" to listOf("CPU"), "显卡" to listOf("GPU"), "屏幕" to listOf("分辨率","刷新率"))
internal fun mentioned(text: String, keys: List<String>) = keys.filter { k ->
    text.contains(k, true) || aliases[k].orEmpty().any { text.contains(it,true) }
}

internal data class ParameterProduct(
    val key: String, val title: String,
    val values: Map<String, Anchor>,
    val lines: List<Anchor>,
) {
    // Literal search results are never promoted to verified facts or confirmation points.
    fun sources(name: String): List<Anchor> {
        values[name]?.let { return listOf(it) }
        return lines.asSequence().filter { line ->
            line.quote.contains(name,true) || aliases[name].orEmpty().any { line.quote.contains(it,true) }
        }.distinctBy { it.materialId to it.quote }.take(5).toList()
    }
}

internal data class ParameterData(
    val products: List<ParameterProduct> = emptyList(),
    val reasons: Map<String,String> = emptyMap(),
    val initial: List<String> = emptyList(),
    val incomplete: Boolean = false,
) {
    val catalog get() = (reasons.keys + tradeKeys + byCategory.flatMap { it.second }).distinct()
    fun missing(state: Interests) = products.flatMap { p ->
        state.required.filter { p.sources(it).isEmpty() }.map { p.title + " · " + it + " 待核实" }
    }
}

private fun <T> EngineResult<T>.valueOrNull(): T? = (this as? EngineResult.Ok)?.data

internal fun readParameters(engine: EngineApi, id: String, title: String): ParameterData {
    val groups = engine.listGroups(id).valueOrNull()
    val materials = engine.getMaterials(id).valueOrNull()
    val intent = engine.getSessionSummary(id).valueOrNull()?.intent
    val hints = engine.listPrecautions(id).valueOrNull()?.takeIf { it.sessionId == id }
    val columns = engine.getGroupTable(id).valueOrNull()?.let(::comparisonColumns).orEmpty()
    val reasons = linkedMapOf<String,String>()
    hints?.sessionDimensions?.forEach { reasons[it.name] = it.why }
    val context = title + intent?.purpose.orEmpty() + groups.orEmpty().joinToString { it.title }
    byCategory.firstOrNull { Regex(it.first, RegexOption.IGNORE_CASE).containsMatchIn(context) }
        ?.second?.forEach { reasons.putIfAbsent(it, "") }
    tradeKeys.forEach { reasons.putIfAbsent(it,"") }
    var incomplete = groups == null || materials == null
    val products = groups.orEmpty().filter { it.groupKey != "UNGROUPED" && it.materialCount > 0 }.map { group ->
        val docs = groupMaterials(group.groupKey, materials.orEmpty()).sortedByDescending { it.seq }
        val lines = mutableListOf<Anchor>()
        val originals = mutableMapOf<String,List<String>>()
        for (doc in docs) {
            val text = engine.getMaterialText(doc.materialId).valueOrNull()
            if (!text.isNullOrBlank()) {
                originals[doc.materialId] = listOf(text)
                text.split('\n','；','。',';','，').map { it.trim() }.filter { it.isNotEmpty() }
                    .forEach { lines.add(Anchor(doc.materialId,null,it)) }
            } else {
                val cached = engine.getMaterialLines(doc.materialId).valueOrNull()
                if (cached == null) incomplete = true
                originals[doc.materialId] = cached?.lines.orEmpty().map { it.text }
                cached?.lines?.filter { it.text.isNotBlank() }?.forEach { lines.add(Anchor(doc.materialId,it.box,it.text)) }
            }
        }
        val values = mutableMapOf<String,Anchor>()
        fun include(key: String, mid: String?, quote: String?, box: List<Double>?) {
            if (mid != null && !quote.isNullOrBlank() && originals[mid].orEmpty().any { quote in it }) {
                values[key] = Anchor(mid,box,quote)
            }
        }
        columns.firstOrNull { it.groupKey == group.groupKey }?.cells?.forEach { (dim, cell) ->
            comparisonAnchor(cell)?.let { include(dim.title,it.materialId,it.quote,it.box) }
        }
        hints?.groups?.firstOrNull { it.groupKey == group.groupKey }?.let { hint ->
            hint.checks.filter { it.status == "PRESENT" }.forEach { check ->
                hints.sessionDimensions.find { it.dimId == check.dimId }?.let {
                    include(it.name,check.materialId,check.quote,check.box)
                }
            }
            hint.extraChecks.forEach {
                reasons.putIfAbsent(it.name, it.why.orEmpty())
                if (it.status == "PRESENT") include(it.name,it.materialId,it.quote,it.box)
            }
        }
        ParameterProduct(group.groupKey,group.title,values,lines)
    }
    val catalog = (reasons.keys + byCategory.flatMap { it.second }).distinct()
    val requested = mentioned(intent?.requiredConditions.orEmpty().joinToString("、") + intent?.purpose.orEmpty(),catalog)
    return ParameterData(products,reasons,(requested + "价格" + reasons.keys.take(2)).distinct(),incomplete)
}
