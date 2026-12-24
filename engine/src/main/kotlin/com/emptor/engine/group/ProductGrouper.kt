package com.emptor.engine.group

import com.emptor.engine.store.Material
import com.emptor.engine.store.MaterialStore
import com.emptor.engine.store.SOURCE_AUTO
import com.emptor.engine.store.SOURCE_MANUAL

/** 一次归组的结果：写回后的组表、已归组材料的归属、未归类份数、真实改动份数。 */
data class GroupAssignment(
    val groups: List<GroupRecord>,
    val materialGroups: Map<String, String>,
    val ungrouped: Int,
    val changed: Int,
)

/**
 * 把一次会话里的材料分到商品组。
 *
 * 判据只用「用户滚动时不会变」的东西：
 * - 采集顺序相邻 + 时间相邻（同一个商品的连续滚动，间隔很短）；
 * - 页面结构锚点（读屏树里的 view id 集合）重合度——同一商品的底栏、店铺卡、页面骨架稳定，
 *   不同商品的骨架即使同店铺也会差一截；
 * - 标题只在中等间隔时兜底（淘宝详情页首屏的「第一个 text」常是「参数规格」「机构认证」这类
 *   区块碎片，光靠它会把同一商品拆成十几组，2026-11-30 真实数据上已复现）。
 *
 * 宁可多拆，不许把两个商品并成一个——拆错了用户能合，并错了用户看不出来。
 * 读屏树节点太少的页面（加载中、弹窗、被遮挡）直接进未归类，且不打断前后材料的连续性。
 *
 * 重算规则：用户手动改过（`productKeySource == MANUAL`）的材料原样保留，并成为后续
 * 相邻材料继承的组；其余材料全部重算。
 */
class ProductGrouper(
    private val materials: MaterialStore,
    private val groups: GroupStore,
) : MaterialGrouper {

    /** 规则分组也可以当 [MaterialGrouper] 用：没有模型时它就是唯一的实现。 */
    override suspend fun reassign(sessionId: String): GroupAssignment = assign(sessionId)

    fun assign(sessionId: String): GroupAssignment {
        val rows = materials.bySession(sessionId)
            .filter { it.state != MaterialStore.STATE_DELETED }
            .sortedBy { it.seq }
        val known = groups.load(sessionId).associateBy { it.groupKey }.toMutableMap()
        val titles = HashMap<String, String?>(rows.size)
        val anchors = HashMap<String, Set<String>>(rows.size)
        rows.forEach { row ->
            titles[row.materialId] = materials.titleOf(row)
            anchors[row.materialId] = materials.anchorsOf(row)
        }
        val facts = HashMap<String, PageFacts>(rows.size)
        rows.forEach { row ->
            facts[row.materialId] = PageFactsExtractor.extract(
                materials.linesOf(row),
                materials.visualSelectionOf(row),
            )
        }
        // 重算沿用材料已有的 AUTO 组号；这是 P0-02 的根因修复：不能每次 assign 都从下一个空号开始。
        val priorAutoKeys = rows.associate { row ->
            row.materialId to if (row.productKeySource == SOURCE_AUTO) row.productKey else null
        }
        val takenKeys = HashSet<String>()
        val assignments = LinkedHashMap<String, String?>()
        /** 本轮由规则自动归属的成员；只有这些组才允许被后面的同目标页「回头认领」。 */
        val autoMembers = HashMap<String, MutableList<Material>>()
        /** 本轮每个组已经有哪些成员（含 MANUAL）；续组前拿它做整组冲突检查，不能只看前一页。 */
        val groupMembers = HashMap<String, MutableList<Material>>()
        var current: String? = null
        var prev: Material? = null

        for (row in rows) {
            val title = titles[row.materialId]
            val anchor = anchors[row.materialId].orEmpty()
            val rowFacts = facts.getValue(row.materialId)

            if (row.productKeySource == SOURCE_MANUAL && row.productKey != null) {
                val manualKey = row.productKey
                if (!known.containsKey(manualKey)) {
                    known[manualKey] = GroupRecord(
                        groupKey = manualKey,
                        title = title?.take(24).orEmpty(),
                        createdAt = row.capturedAt,
                        source = GroupRecord.SOURCE_MANUAL,
                    )
                } else if (!title.isNullOrBlank()) {
                    val record = known.getValue(manualKey)
                    if (record.title.isBlank()) known[manualKey] = record.copy(title = title.take(24))
                }
                assignments[row.materialId] = manualKey
                groupMembers.getOrPut(manualKey) { mutableListOf() }.add(row)
                // P0-2：人工组是用户划下的拆分边界，不能作为后面自动续组的起点；
                // 否则人工只拆出 002 后，原来的同组 003 会被重算拉进 MANUAL 组。
                current = null
                prev = row
                continue
            }

            // P0-01：未选档的候选页、推荐位、空购物车、加载中都不是某个购买目标；留未归类。
            // 不更新 prev/current：这类页面不能把前后同一商品/档位的链切断。
            if (facts.getValue(row.materialId).nonTarget) {
                assignments[row.materialId] = null
                continue
            }

            // 读屏树节点太少 = 加载中 / 弹窗 / 遮挡：没有可用的页面信息，也不许它把链条切断。
            if (row.sourceKind == MaterialStore.KIND_A11Y_TREE && anchor.size < MIN_ANCHORS) {
                assignments[row.materialId] = null
                continue
            }

            val continuationKey = current?.takeIf { key ->
                continues(prev, key, row, anchors, titles, facts) &&
                    !conflictsWithGroup(key, rowFacts, groupMembers, facts)
            }
            if (continuationKey != null) {
                assignments[row.materialId] = continuationKey
                autoMembers.getOrPut(continuationKey) { mutableListOf() }.add(row)
                groupMembers.getOrPut(continuationKey) { mutableListOf() }.add(row)
                // 组名先到先得：老组名空着就把这一页读到的补上（已有名字不覆盖，用户改过的也不会丢）。
                val key = continuationKey
                if (key != null && !title.isNullOrBlank()) {
                    val record = known[key]
                    if (record != null && record.title.isBlank()) {
                        known[key] = record.copy(title = title.take(24))
                    }
                }
            } else if (title.isNullOrBlank() && anchor.isEmpty()) {
                // 没有标题、也没有页面骨架（文字/图片）：分不出商品，进未归类。
                current = null
                assignments[row.materialId] = null
            } else {
                // P0-4：只比较前页会把「002 进阶 → 001 基础 → 003 进阶」的第三页当新目标。
                // 若恰好有一个早先的 AUTO 组能无冲突地续上，就回到它；没有或多个候选都不猜。
                val earlier = matchEarlierGroup(row, anchors, titles, facts, autoMembers, groupMembers)
                val previousKey = priorAutoKeys[row.materialId]?.takeIf {
                    it.isNotBlank() && it !in takenKeys &&
                        !conflictsWithGroup(it, rowFacts, groupMembers, facts)
                }
                val key = earlier ?: previousKey
                    ?: groups.nextKey(sessionId, known.values, rows.mapNotNull { it.productKey } + takenKeys)
                takenKeys += key
                val existing = known[key]
                known[key] = if (existing == null) {
                    GroupRecord(
                        groupKey = key,
                        title = title?.take(24).orEmpty(),
                        createdAt = row.capturedAt,
                        source = GroupRecord.SOURCE_AUTO,
                    )
                } else if (existing.source == GroupRecord.SOURCE_AUTO && existing.title.isBlank()) {
                    existing.copy(title = title?.take(24).orEmpty())
                } else {
                    existing
                }
                current = key
                assignments[row.materialId] = key
                autoMembers.getOrPut(key) { mutableListOf() }.add(row)
                groupMembers.getOrPut(key) { mutableListOf() }.add(row)
            }
            prev = row
        }

        // AUTO 组名每次重算都跟着新算法走：老版本可能把「超级立减1%省」这类促销条当成了组名，
        // 只做「空名才补」的话这些错名会一直留着。用户手改过的组（SOURCE_MANUAL）不动。
        val autoTitles = HashMap<String, String>()
        for (row in rows) {
            val key = assignments[row.materialId] ?: continue
            val fresh = titles[row.materialId]
            if (!fresh.isNullOrBlank() && !autoTitles.containsKey(key)) autoTitles[key] = fresh.take(24)
        }
        known.replaceAll { _, record ->
            if (record.source == GroupRecord.SOURCE_AUTO) {
                val fresh = autoTitles[record.groupKey]
                if (!fresh.isNullOrBlank()) record.copy(title = fresh) else record
            } else {
                record
            }
        }

        val changed = materials.setProductGroups(sessionId, assignments, SOURCE_AUTO)
        // 重算后没有材料引用的临时 AUTO 组要清掉；MANUAL 组与用户迁空的 keepEmpty 组要留着。
        val used = assignments.values.filterNotNull().toSet()
        known.entries.removeAll {
            it.value.groupKey !in used &&
                it.value.source == GroupRecord.SOURCE_AUTO &&
                !it.value.keepEmpty
        }
        val ordered = known.values.sortedBy { it.groupKey }
        groups.save(sessionId, ordered)
        return GroupAssignment(
            groups = ordered,
            materialGroups = assignments.filterValues { it != null }.mapValues { it.value!! },
            ungrouped = assignments.values.count { it == null },
            changed = changed,
        )
    }

    /**
     * 按模型给出的方案落盘（2026-12-03 起的分组主路径）。
     *
     * 模型只决定「哪几份是同一个商品、这一组叫什么」；下面这些都由代码兜住：
     * - 用户手动改过归属的材料不参与，原样保留；
     * - 组 key 优先沿用组内材料已有的 AUTO key，重算时 key 稳定，界面上的组不会来回跳；
     * - 模型把档位/商家/区服明确冲突的材料放进同一组时，按冲突拆开；未选档/无目标页强制未归类；
     * - 组名取模型给的，为空时用组内首份材料抽到的标题，再空就留空（界面显示「待命名 N」）；
     * - 编造的材料号在 [GroupingOutput] 解析阶段就丢了，这里拿到的 id 一定存在；
     * - 没被模型提到的材料保持原归属（分批送模型时，超出上限的那批不受影响）。
     */
    fun applyPlan(sessionId: String, plan: GroupingPlan): GroupAssignment {
        val rows = materials.bySession(sessionId)
            .filter { it.state != MaterialStore.STATE_DELETED }
            .sortedBy { it.seq }
        val byId = rows.associateBy { it.materialId }
        val known = groups.load(sessionId).associateBy { it.groupKey }.toMutableMap()
        val facts = rows.associate {
            it.materialId to PageFactsExtractor.extract(materials.linesOf(it), materials.visualSelectionOf(it))
        }
        val assignments = LinkedHashMap<String, String?>()
        rows.forEach { assignments[it.materialId] = it.productKey }
        rows.forEach { row ->
            if (row.productKeySource != SOURCE_MANUAL && facts.getValue(row.materialId).nonTarget) {
                assignments[row.materialId] = null
            }
        }

        val taken = HashSet<String>()
        for (planned in plan.groups) {
            val members = planned.materialIds.filter { id ->
                val row = byId[id] ?: return@filter false
                row.productKeySource != SOURCE_MANUAL && !facts.getValue(id).nonTarget
            }
            if (members.isEmpty()) continue
            val chunks = splitByConflicts(members, facts)
            chunks.forEach { chunk ->
                // 同一个旧组被模型拆成两组时，key 不能用两次，后一组另起。
                val reuse = chunk.mapNotNull { id ->
                    val row = byId.getValue(id)
                    if (row.productKeySource == SOURCE_AUTO) row.productKey else null
                }.filter { it !in taken }
                val key = reuse.minOrNull()
                    ?: groups.nextKey(sessionId, known.values, rows.mapNotNull { it.productKey } + taken)
                taken += key
                val fallbackTitle = chunk.firstNotNullOfOrNull { id ->
                    byId[id]?.let { materials.titleOf(it) }?.takeIf { it.isNotBlank() }?.take(24)
                }.orEmpty()
                // 模型误合并被拆开时，组名跟着各块自己的首份材料走，避免两档同名。
                val title = if (chunks.size == 1) planned.title.ifBlank { fallbackTitle } else fallbackTitle.ifBlank { planned.title }
                known[key] = GroupRecord(
                    groupKey = key,
                    title = title,
                    createdAt = known[key]?.createdAt ?: byId.getValue(chunk.first()).capturedAt,
                    source = GroupRecord.SOURCE_AUTO,
                )
                chunk.forEach { assignments[it] = key }
            }
        }
        for (id in plan.ungrouped) {
            val row = byId[id] ?: continue
            if (row.productKeySource != SOURCE_MANUAL) assignments[id] = null
        }

        val changed = materials.setProductGroups(sessionId, assignments, SOURCE_AUTO)
        val used = assignments.values.filterNotNull().toSet()
        known.entries.removeAll {
            it.value.groupKey !in used &&
                it.value.source == GroupRecord.SOURCE_AUTO &&
                !it.value.keepEmpty
        }
        val ordered = known.values.sortedBy { it.groupKey }
        groups.save(sessionId, ordered)
        return GroupAssignment(
            groups = ordered,
            materialGroups = assignments.filterValues { it != null }.mapValues { it.value!! },
            ungrouped = assignments.values.count { it == null },
            changed = changed,
        )
    }

    /** 把模型给的一组按显式冲突切块；兼容旧行为：无冲突的成员照原顺序留在同一块。 */
    private fun splitByConflicts(members: List<String>, facts: Map<String, PageFacts>): List<List<String>> {
        val chunks = ArrayList<MutableList<String>>()
        for (id in members) {
            val fact = facts[id] ?: PageFacts()
            val hit = chunks.firstOrNull { chunk ->
                chunk.all { other -> !(facts[other] ?: PageFacts()).conflictsWith(fact) }
            }
            if (hit != null) hit += id else chunks += mutableListOf(id)
        }
        return chunks
    }

    /**
     * P0-4：在已经归好的 AUTO 组里找唯一的旧组。
     *
     * 只有「组里没有一份与本页明写冲突」且「至少有一份按同一套 [continues] 判据接得上」才
     * 算候选；恰好一个才复用。候选为零或不止一个都不猜（宁可另起一组），并且 MANUAL 成员
     * 从不进 [autoMembers]，所以回头认领不会越过用户的人工拆分边界。
     */
    private fun matchEarlierGroup(
        row: Material,
        anchors: Map<String, Set<String>>,
        titles: Map<String, String?>,
        facts: Map<String, PageFacts>,
        autoMembers: Map<String, List<Material>>,
        groupMembers: Map<String, List<Material>>,
    ): String? {
        if (autoMembers.isEmpty()) return null
        val rowFacts = facts[row.materialId] ?: PageFacts()
        val matches = autoMembers.filter { (key, members) ->
            // 组里有任一份与当前页明写冲突，就不能把这个组当作回头目标。
            !conflictsWithGroup(key, rowFacts, groupMembers, facts) &&
                members.any { continues(it, key, row, anchors, titles, facts) }
        }
        // 两个以上的旧组都像时无法确定，宁可另起一组，也不把两个购买目标误并。
        return matches.keys.singleOrNull()
    }

    /** 组级别冲突：只看前一页会漏掉更早一页写明的档位/商家/区服（neutralPageBetweenTiers）。 */
    private fun conflictsWithGroup(
        key: String,
        rowFacts: PageFacts,
        groupMembers: Map<String, List<Material>>,
        facts: Map<String, PageFacts>,
    ): Boolean = groupMembers[key].orEmpty().any {
        (facts[it.materialId] ?: PageFacts()).conflictsWith(rowFacts)
    }

    /** 这一份能不能接着上一份的组。间隔越短越敢用结构，间隔越长越只认标题。 */
    private fun continues(
        prev: Material?,
        current: String?,
        row: Material,
        anchors: Map<String, Set<String>>,
        titles: Map<String, String?>,
        facts: Map<String, PageFacts>,
    ): Boolean {
        if (prev == null || current == null) return false
        if (row.seq - prev.seq > MAX_SEQ_GAP) return false
        if (row.capturedAt <= 0 || prev.capturedAt <= 0) return false
        val prevFacts = facts[prev.materialId] ?: PageFacts()
        val rowFacts = facts[row.materialId] ?: PageFacts()
        // 明写的档位/商家/区服一旦冲突，短间隔、标题前缀、骨架重合都不能把两页并到一起。
        if (prevFacts.nonTarget || rowFacts.nonTarget) return false
        if (prevFacts.conflictsWith(rowFacts)) return false
        // 入库序号与采集时间不一定同序（批量写入会乱序），间隔按绝对值算。
        val gap = kotlin.math.abs(row.capturedAt - prev.capturedAt)
        if (gap > MAX_GAP_MS) return false

        val before = anchors[prev.materialId].orEmpty()
        val after = anchors[row.materialId].orEmpty()
        val same = sameTitle(titles[prev.materialId], titles[row.materialId])
        // 两页都没有标题、又隔得很近：用户就是在一页一页往下翻，按连续处理。
        if (gap <= SHORT_GAP_MS && titles[prev.materialId].isNullOrBlank() && titles[row.materialId].isNullOrBlank()) {
            return true
        }
        // 文字 / 图片没有结构可比，沿用标题判据。
        if (before.isEmpty() || after.isEmpty()) return same

        val overlap = jaccard(before, after)
        return when {
            gap <= SHORT_GAP_MS -> overlap >= SHORT_OVERLAP || same
            gap <= MEDIUM_GAP_MS -> same || overlap >= MEDIUM_OVERLAP
            else -> same
        }
    }

    private fun jaccard(a: Set<String>, b: Set<String>): Double {
        val union = a.size + b.size - a.intersect(b).size
        return if (union == 0) 0.0 else a.intersect(b).size.toDouble() / union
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
        /** 采集序号最多隔几页还当连续（跳过噪声页后可能隔几页）。 */
        const val MAX_SEQ_GAP = 4

        /** 同一轮的采集时间间隔上限；超过就按换商品处理。 */
        const val MAX_GAP_MS = 15 * 60 * 1000L

        /** 短间隔：滚两下还是在同一页，结构有一点点重合就够。 */
        const val SHORT_GAP_MS = 2 * 60 * 1000L
        const val SHORT_OVERLAP = 0.20

        /** 中等间隔：可能翻到了别的区块，要求标题相同或骨架高度重合。 */
        const val MEDIUM_GAP_MS = 10 * 60 * 1000L
        const val MEDIUM_OVERLAP = 0.35

        /** 读屏树少于这么多 view id 就当作没读到页面（加载中 / 弹窗 / 遮挡）。 */
        const val MIN_ANCHORS = 3
    }
}
