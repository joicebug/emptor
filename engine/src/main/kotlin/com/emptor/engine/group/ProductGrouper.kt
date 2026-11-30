package com.emptor.engine.group

import com.emptor.engine.store.Material
import com.emptor.engine.store.MaterialStore
import com.emptor.engine.store.SOURCE_AUTO
import com.emptor.engine.store.SOURCE_MANUAL

/** 一次归组的结果：写回后的组表、已归组材料的归属、未归类份数、真实改动份数。 */
data class GroupAssignment(
    val groups: List<ProductGroup>,
    val materialGroups: Map<String, String>,
    val ungrouped: Int,
    val changed: Int,
)

/**
 * 把一次会话里的材料分到商品组。
 *
 * 只用滚动时不变、且**没有争议**的信号：采集顺序相邻 + 时间相邻 + 标题相同；
 * 标题不一样就拆新组，没有标题又不挨着已知组就进未归类。
 * 宁可多拆，不许把两个商品并成一个——拆错了用户能合，并错了用户看不出来。
 *
 * 重算规则：用户手动改过（`productKeySource == MANUAL`）的材料原样保留，并成为后续
 * 相邻材料继承的组；其余材料全部重算。
 */
class ProductGrouper(
    private val materials: MaterialStore,
    private val groups: GroupStore,
) {

    fun assign(sessionId: String): GroupAssignment {
        val rows = materials.bySession(sessionId)
            .filter { it.state != MaterialStore.STATE_DELETED }
            .sortedBy { it.seq }
        val known = groups.load(sessionId).associateBy { it.groupKey }.toMutableMap()
        val titles = HashMap<String, String?>(rows.size)
        val assignments = LinkedHashMap<String, String?>()
        var current: String? = null
        var prev: Material? = null

        for (row in rows) {
            val title = materials.titleOf(row).also { titles[row.materialId] = it }

            if (row.productKeySource == SOURCE_MANUAL && row.productKey != null) {
                val manualKey = row.productKey
                current = manualKey
                if (!known.containsKey(manualKey)) {
                    known[manualKey] = ProductGroup(
                        groupKey = manualKey,
                        title = title?.take(24) ?: "商品",
                        createdAt = row.capturedAt,
                        source = ProductGroup.SOURCE_MANUAL,
                    )
                }
                assignments[row.materialId] = manualKey
                prev = row
                continue
            }

            val continues = prev != null && current != null &&
                row.seq - prev.seq <= MAX_SEQ_GAP &&
                row.capturedAt > 0 && prev.capturedAt > 0 &&
                row.capturedAt - prev.capturedAt in 0..MAX_GAP_MS &&
                sameTitle(titles[prev.materialId], title)

            if (continues) {
                assignments[row.materialId] = current
            } else if (title.isNullOrBlank()) {
                current = null
                assignments[row.materialId] = null
            } else {
                val key = groups.nextKey(known.values)
                known[key] = ProductGroup(
                    groupKey = key,
                    title = title.take(24),
                    createdAt = row.capturedAt,
                    source = ProductGroup.SOURCE_AUTO,
                )
                current = key
                assignments[row.materialId] = key
            }
            prev = row
        }

        val changed = materials.setProductGroups(sessionId, assignments, SOURCE_AUTO)
        // 重算后没有材料引用的 AUTO 组要清掉；MANUAL 组即使暂时没材料也留着（用户手动建的）。
        val used = assignments.values.filterNotNull().toSet()
        known.entries.removeAll { it.value.groupKey !in used && it.value.source == ProductGroup.SOURCE_AUTO }
        val ordered = known.values.sortedBy { it.groupKey }
        groups.save(sessionId, ordered)
        return GroupAssignment(
            groups = ordered,
            materialGroups = assignments.filterValues { it != null }.mapValues { it.value!! },
            ungrouped = assignments.values.count { it == null },
            changed = changed,
        )
    }

    /** 标题相同、或一个是另一个的前缀、或公共前缀 ≥ 4 字，算同一商品。任一为空时按「可能同组」处理。 */
    private fun sameTitle(a: String?, b: String?): Boolean {
        if (a.isNullOrBlank() || b.isNullOrBlank()) return true
        val x = normalize(a)
        val y = normalize(b)
        if (x == y) return true
        val limit = minOf(x.length, y.length, 8)
        var common = 0
        while (common < limit && x[common] == y[common]) common++
        return common >= 4 || x.contains(y) || y.contains(x)
    }

    private fun normalize(text: String): String =
        text.replace(Regex("[\\s【】\\[\\]（）()·|]+"), "")

    companion object {
        /** 采集序号最多隔两页还当连续（滚动一次可能跳一页）。 */
        const val MAX_SEQ_GAP = 2

        /** 同一轮的采集时间间隔上限；超过就按换商品处理。 */
        const val MAX_GAP_MS = 10 * 60 * 1000L
    }
}