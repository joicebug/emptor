package com.emptor.app.ui.products

import android.content.Context
import com.emptor.app.ui.components.displayMaterialText
import com.emptor.app.ui.components.readableMaterialText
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

    /** 将对话中 AI 提取的任意品类核心诉求（如牙膏的防蛀/抗敏感/含氟）自动写入关注项，不受固定词典限制。 */
    fun mergeIntentConditions(conditions: List<String>): Interests {
        val extras = conditions
            .map { it.trim().trim('，', '。', '、', ';', '；', ' ') }
            .filter { it.length in 2..14 && !it.matches(Regex("""^(?:预算|价格)?\s*[≤<]?\s*[¥￥]?\s*\d+(?:\.\d+)?\s*(?:元|块)?(?:以内|以下|内|左右)?$""")) }
            .distinct()
            .take(8)
        if (extras.isEmpty()) return this
        val nextKeys = (keys + extras).distinct()
        val nextReq = required + extras
        return if (nextKeys == keys && nextReq == required && initialized) this
        else copy(keys = nextKeys, required = nextReq, initialized = true)
    }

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
    "手机|iPhone|Redmi|Note|小米|荣耀|华为|OPPO|vivo" to listOf("容量","电池","屏幕","影像","处理器","重量"),
    "相机|镜头" to listOf("型号","电池","快门次数","焦距","重量"),
    "耳机" to listOf("降噪","续航","延迟","编码"),
    "键盘" to listOf("轴体","键数","连接方式","配色"),
    "会员|订阅|课程|网课" to listOf("有效期","自动续费","课时","回放","设备限制"),
)

/** B 类商家私下承诺（严禁联网猜测，必须依本机实采或问客服）。 */
private val merchantOnlyKeys = setOf("价格", "运费", "退换", "发货", "保修", "赠品", "发票", "优惠", "回放", "自动续费", "有效期")

/** 判断该参数是否属于可联网查询的 A 类公开客观规格。 */
internal fun isPublicSpecKey(key: String): Boolean {
    val clean = key.trim()
    if (clean.isEmpty()) return false
    if (clean in merchantOnlyKeys) return false
    return merchantOnlyKeys.none { clean.contains(it) }
}

/** 过滤技术壳子、断网页、推荐组件名、纯哈希截图文件名与随机短链乱码标题。 */
private val junkGroupTitle = Regex(
    """(?i)^(?:web\s*view|webview|chrome|browser|android\.|com\.|未命名|未知商品|no\s+internet|err_|网页无法打开|网络未连接|lqzx_recommend|百度一下|搜索精选|[0-9a-f]{10,}(?:\.\w+)?).*$""",
)
private val randomSlugTitle = Regex("""^(?=[A-Za-z0-9_-]{8,}$)(?=.*[a-z])(?=.*[A-Z])(?=.*\d)[A-Za-z0-9_-]+$""")

internal fun isJunkProductTitle(raw: String?): Boolean {
    val t = raw.orEmpty().trim()
    if (t.length < 2) return true
    return junkGroupTitle.matches(t) || randomSlugTitle.matches(t)
}

/** 严格拦截原始 JSON 片段与坐标噪声，杜绝参数值出现 JSON 格式。 */
private val jsonArtifactPattern = Regex("""(?i)(?:"(?:cls|vid|text|desc|box|click|children|root|truncated)"\s*:|^\s*[\{\[]|[\}\]]\s*$|android\.(?:widget|view|webkit)\.)""")

internal fun sanitizeParamQuote(raw: String?): String {
    if (raw.isNullOrBlank()) return ""
    val expanded = if (raw.trimStart().startsWith("{")) readableMaterialText(raw) else raw
    val lines = expanded.replace('\r', '\n').split('\n')
        .map { displayMaterialText(it).trim(' ', '·', '|', '"', ',', ';', '；') }
        .filter { it.length >= 2 && !jsonArtifactPattern.containsMatchIn(it) }
        .distinct()
    return lines.joinToString(" · ").take(120)
}

internal fun initialInterests(text: String): Interests {
    val keys = (tradeKeys + byCategory.flatMap { it.second }).distinct()
    val requested = Interests().fromMessage(text,keys)
    if (requested.keys.isEmpty()) return requested
    return requested.copy(keys=(requested.keys + "价格").distinct())
}

private val aliases = mapOf("重量" to listOf("机身重","净重","整机重","机重"), "价格" to listOf("售价","到手价","报价","标价","起售价"),
    "内存" to listOf("RAM","运存"), "容量" to listOf("存储","GB","TB"), "处理器" to listOf("CPU","芯片","骁龙","天玑"),
    "显卡" to listOf("GPU"), "屏幕" to listOf("分辨率","刷新率","OLED","LCD"), "电池" to listOf("mAh","快充","续航"))
internal fun mentioned(text: String, keys: List<String>) = keys.filter { k ->
    text.contains(k, true) || aliases[k].orEmpty().any { text.contains(it,true) }
}

internal data class ParameterProduct(
    val key: String,
    val title: String,
    val values: Map<String, Anchor>,
    val lines: List<Anchor> = emptyList(),
    val priceYuan: Double? = null,
    val unitBasisQty: Double? = null,
    val unitBasisUnit: String? = null,
    val materialIds: List<String> = emptyList(),
    val fromAi: Boolean = false,
    val specStatuses: Map<String, String> = emptyMap(),
    val specRiskNotes: Map<String, String> = emptyMap(),
) {
    /**
     * 严禁端侧暴力子串硬抠原始材料！
     * 只返回由 AI 结构化提取并已校验真实 `materialId` 的干净参数值，宁缺毋滥，杜绝二手/新闻/乱码污染。
     */
    fun sources(name: String): List<Anchor> = values[name]?.let { listOf(it) } ?: emptyList()
}

internal data class ParameterData(
    val products: List<ParameterProduct> = emptyList(),
    val reasons: Map<String,String> = emptyMap(),
    val initial: List<String> = emptyList(),
    val incomplete: Boolean = false,
    val aiSnapshot: StructuredCompareSnapshot? = null,
    val needsAiExtract: Boolean = false,
    val hasMaterials: Boolean = false,
) {
    val catalog get() = (reasons.keys + tradeKeys + byCategory.flatMap { it.second }).distinct()
    fun missing(state: Interests) = products.flatMap { p ->
        state.required.filter { p.sources(it).isEmpty() }.map { p.title + " · " + it + " 待核实" }
    }
}

private fun <T> EngineResult<T>.valueOrNull(): T? = (this as? EngineResult.Ok)?.data

/** 把引擎侧 AI 一次性提纯的 [StructuredCompareSnapshot] 映射为前端可直接渲染的干净 [ParameterData]。 */
internal fun snapshotToParameterData(
    snapshot: StructuredCompareSnapshot,
    intent: Intent?,
    title: String,
): ParameterData {
    val reasons = linkedMapOf<String, String>()
    snapshot.dimensions.forEach { d -> reasons.putIfAbsent(d, "") }
    val context = title + intent?.purpose.orEmpty() + snapshot.products.joinToString { it.name }
    byCategory.firstOrNull { Regex(it.first, RegexOption.IGNORE_CASE).containsMatchIn(context) }
        ?.second?.forEach { reasons.putIfAbsent(it, "") }
    tradeKeys.forEach { reasons.putIfAbsent(it, "") }

    val products = snapshot.products.map { p ->
        val values = linkedMapOf<String, Anchor>()
        val specStatuses = linkedMapOf<String, String>()
        val specRiskNotes = linkedMapOf<String, String>()
        val priceLabel = p.priceLabel
        val priceMid = p.priceMaterialId
        if (!priceLabel.isNullOrBlank() && !priceMid.isNullOrBlank()) {
            values["价格"] = Anchor(priceMid, p.priceBox, priceLabel)
            specStatuses["价格"] = "CAPTURED"
        }
        p.specs.forEach { (dim, entry) ->
            val v = entry.value?.trim()
            val mid = entry.materialId?.trim()
            if (!v.isNullOrBlank() && !mid.isNullOrBlank() && (entry.status == "CAPTURED" || entry.status == "AMBIGUOUS")) {
                values[dim] = Anchor(mid, entry.box, v)
                specStatuses[dim] = entry.status
            } else {
                specStatuses[dim] = entry.status
            }
            entry.riskNote?.trim()?.takeIf { it.isNotBlank() }?.let { note ->
                specRiskNotes[dim] = note
            }
        }
        ParameterProduct(
            key = p.productId,
            title = p.name,
            values = values,
            lines = emptyList(),
            priceYuan = p.priceYuan,
            unitBasisQty = p.unitBasisQty,
            unitBasisUnit = p.unitBasisUnit,
            materialIds = p.materialIds,
            fromAi = true,
            specStatuses = specStatuses,
            specRiskNotes = specRiskNotes,
        )
    }

    val intentConds = intent?.requiredConditions.orEmpty()
        .map { it.trim() }
        .filter { it.length in 2..14 }
    intentConds.forEach { c -> reasons.putIfAbsent(c, "来自你的需求对话") }
    val initialDims = buildList {
        add("价格")
        addAll(intentConds)
        addAll(snapshot.dimensions)
        val catalog = (reasons.keys + byCategory.flatMap { it.second }).distinct()
        addAll(mentioned(intentConds.joinToString("、") + intent?.purpose.orEmpty(), catalog))
    }.distinct()

    return ParameterData(
        products = products,
        reasons = reasons,
        initial = initialDims,
        incomplete = false,
        aiSnapshot = snapshot,
        needsAiExtract = snapshot.stale,
        hasMaterials = snapshot.totalMaterials > 0,
    )
}

internal fun readParameters(engine: EngineApi, id: String, title: String): ParameterData {
    val materials = engine.getMaterials(id).valueOrNull().orEmpty().filter { it.state != "DELETED" }
    val intent = engine.getSessionSummary(id).valueOrNull()?.intent
    val hasMaterials = materials.isNotEmpty()

    // 主路径：直接读取 AI 结构化提纯缓存（0ms 秒开），完全不依赖前端正则硬抠和旧规则分组
    val cachedSnapshot = (engine as? StructuredCompareApi)?.getStructuredCompare(id)?.valueOrNull()
    if (cachedSnapshot != null) {
        return snapshotToParameterData(cachedSnapshot, intent, title)
            .copy(hasMaterials = hasMaterials)
    }

    // 尚未运行 AI 结构化提纯时：只返回关注维度预设，不把旧规则分组的乱码塞进界面；由界面自动触发一次 AI 提纯
    val reasons = linkedMapOf<String, String>()
    val intentConds = intent?.requiredConditions.orEmpty()
        .map { it.trim() }
        .filter { it.length in 2..14 }
    intentConds.forEach { c -> reasons.putIfAbsent(c, "来自你的需求对话") }
    val context = title + intent?.purpose.orEmpty()
    byCategory.firstOrNull { Regex(it.first, RegexOption.IGNORE_CASE).containsMatchIn(context) }
        ?.second?.forEach { reasons.putIfAbsent(it, "") }
    tradeKeys.forEach { reasons.putIfAbsent(it, "") }
    val catalog = (reasons.keys + byCategory.flatMap { it.second }).distinct()
    val requested = mentioned(intentConds.joinToString("、") + intent?.purpose.orEmpty(), catalog)
    return ParameterData(
        products = emptyList(),
        reasons = reasons,
        initial = (intentConds + requested + "价格" + reasons.keys.take(2)).distinct(),
        incomplete = false,
        aiSnapshot = null,
        needsAiExtract = hasMaterials,
        hasMaterials = hasMaterials,
    )
}
