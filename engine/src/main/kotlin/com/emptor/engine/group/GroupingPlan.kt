package com.emptor.engine.group

import com.emptor.engine.analyze.ModelOutput
import com.emptor.engine.store.EngineFailure
import com.emptor.engine.store.ErrorCode
import org.json.JSONObject

/** 模型给出的一组：组名 + 成员材料号。组名可以为空，落盘时用组内首份材料的标题补。 */
data class PlannedGroup(val title: String, val materialIds: List<String>)

/**
 * 模型的归组方案。
 *
 * [ungrouped] 是模型明确说「这几份认不出是哪个商品」的；[dropped] 是解析时被代码丢掉的不合法引用
 * （未知材料号、重复出现、空组、超上限）。**丢弃要计数**，它进 `PipelineReport.failures`，
 * 不静默——模型瞎编一个 `mt_9999` 不能被当成「这组只有零份材料」混过去。
 */
data class GroupingPlan(
    val groups: List<PlannedGroup>,
    val ungrouped: Set<String>,
    val dropped: Int,
) {
    val isEmpty: Boolean get() = groups.isEmpty()
}

/**
 * 把模型输出解析成 [GroupingPlan]，同时做**合法性校验**——这是「模型只给线索、代码下结论」的落点。
 *
 * 契约（写进提示词，也写在这里）：
 * ```json
 * { "groups": [ { "title": "iPhone 17", "material_ids": ["mt_a", "mt_b"] } ],
 *   "ungrouped": ["mt_c"] }
 * ```
 *
 * 校验规则：
 * 1. 每份材料最多属于一组，重复出现只认第一次；
 * 2. 材料号必须来自本次送进去的集合，编出来的一律丢弃并计数；
 * 3. 空组丢弃（模型常会回一个 `{"title":"","material_ids":[]}` 占位）；
 * 4. 组名去空白、截 24 字；仍然为空也保留该组（用材料标题兜底），不因为没名就拆组；
 * 5. 组数上限 [MAX_GROUPS]、单组成员上限 [MAX_MEMBERS]，超出的丢弃并计数。
 */
object GroupingOutput {

    const val MAX_GROUPS = 80
    const val MAX_MEMBERS = 200
    const val MAX_TITLE = 24

    fun parse(raw: String, validIds: Set<String>): GroupingPlan {
        val json = ModelOutput.extractJsonObject(raw)
            ?: throw EngineFailure(ErrorCode.SCHEMA_INVALID, "分组结果里找不到 JSON 对象")
        return parseJson(json, validIds)
    }

    fun parseJson(json: String, validIds: Set<String>): GroupingPlan {
        val root = runCatching { JSONObject(json) }.getOrElse {
            throw EngineFailure(ErrorCode.SCHEMA_INVALID, "分组结果不是合法 JSON 对象")
        }
        val array = root.optJSONArray("groups")
            ?: throw EngineFailure(ErrorCode.SCHEMA_INVALID, "分组结果缺 groups 数组")

        var dropped = 0
        val claimed = HashSet<String>()
        val groups = ArrayList<PlannedGroup>()

        for (i in 0 until array.length()) {
            if (groups.size >= MAX_GROUPS) {
                dropped += 1
                continue
            }
            val item = array.optJSONObject(i) ?: run { dropped += 1; null } ?: continue
            val rawIds = item.optJSONArray("material_ids") ?: run { dropped += 1; null } ?: continue
            val members = ArrayList<String>(rawIds.length())
            for (j in 0 until rawIds.length()) {
                val id = rawIds.optString(j).trim()
                when {
                    id.isEmpty() -> dropped += 1
                    id !in validIds -> dropped += 1
                    !claimed.add(id) -> dropped += 1
                    members.size >= MAX_MEMBERS -> dropped += 1
                    else -> members += id
                }
            }
            if (members.isEmpty()) {
                dropped += 1
                continue
            }
            groups += PlannedGroup(cleanTitle(item.optString("title")), members)
        }

        val ungrouped = HashSet<String>()
        val ungroupedArray = root.optJSONArray("ungrouped")
        if (ungroupedArray != null) {
            for (k in 0 until ungroupedArray.length()) {
                val id = ungroupedArray.optString(k).trim()
                if (id in validIds && id !in claimed) {
                    ungrouped += id
                    claimed += id
                } else if (id !in validIds) {
                    dropped += 1
                }
            }
        }

        return GroupingPlan(groups = groups, ungrouped = ungrouped, dropped = dropped)
    }

    fun cleanTitle(raw: String?): String =
        (raw ?: "").replace(Regex("\\s+"), " ").trim().trim('。', ',', '，', ':', '：').take(MAX_TITLE)
}