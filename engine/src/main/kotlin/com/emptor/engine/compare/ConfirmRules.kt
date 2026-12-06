package com.emptor.engine.compare

/**
 * ⑤ 的判官：模型只负责「哪几件事该问」和措辞，能不能留下由这里判。
 *
 * 这些检查在提示词里都写过一遍，但**提示词是给人看的，代码才是门禁**：
 * 模型偶尔会自己造 anchor、超字数、把「建议确认」写进标题，靠重试治不了，只能丢。
 */
class ConfirmRules(
    /** `prompts/rules/banned_words.txt` 的内容；空集时只查长度与锚点。 */
    bannedWords: List<String> = emptyList(),
) {

    private val banned = bannedWords.map { it.trim() }.filter { it.isNotEmpty() }

    /** 标题里出现就等于没说事（提示词 §4）。 */
    private val titleNoise = listOf("建议确认", "需要核实", "请注意", "建议", "核实一下", "存在风险")

    /** 不许把内部术语漏到用户面前（提示词 §5 第 4 条）。 */
    private val internalTerms = listOf("dim", "severity", "finding", "锚点", "confirm_point")

    /**
     * @param allowedRefs ④ 留下的、已校验过的出处：`material_id` + `quote` + `box`。
     *   模型自己编的 anchor 在这里一定匹配不上。
     */
    fun sanitize(
        drafts: List<DraftPoint>,
        allowedRefs: Set<String>,
    ): Pair<List<DraftPoint>, List<Rejection>> {
        val kept = ArrayList<DraftPoint>()
        val rejections = ArrayList<Rejection>()

        for (d in drafts) {
            val reason = reasonToDrop(d, allowedRefs)
            if (reason != null) {
                rejections += Rejection(d.title.ifBlank { "(无标题)" }, reason)
                continue
            }
            kept += d
        }

        val merged = mergeByDim(kept)
        val capped = merged.sortedWith(
            compareByDescending<DraftPoint> { it.severity }.thenBy { dimOrder(it.dim) },
        ).take(MAX_POINTS)

        return capped to rejections
    }

    private fun reasonToDrop(d: DraftPoint, allowedRefs: Set<String>): String? {
        if (d.title.isBlank()) return "标题为空"
        if (d.title.length > MAX_TITLE) return "标题 ${d.title.length} 字，超过 $MAX_TITLE"
        if (d.suggestion.isBlank()) return "问法为空"
        if (d.suggestion.length > MAX_SUGGESTION) return "问法 ${d.suggestion.length} 字，超过 $MAX_SUGGESTION"
        if (d.dim !in DIMS) return "维度不在枚举内：${d.dim}"
        if (d.risk !in RISKS) return "风险不在枚举内：${d.risk}"
        if (d.severity !in 1..3) return "severity 越界：${d.severity}"
        // E-03：规则缺席点是「整组材料都没写这句话」，本来就没有可引的原文，
        // 不能因为缺锚点把它丢掉——伪造一条引用反而更糟。
        if (d.anchors.isEmpty() && d.source != ConfirmedPoint.SOURCE_RULE_ABSENT) return "没有锚点"
        if (d.anchors.size > MAX_ANCHORS) return "锚点 ${d.anchors.size} 条，超过 $MAX_ANCHORS"
        titleNoise.firstOrNull { d.title.contains(it) }?.let { return "标题里有废话「$it」" }
        internalTerms.firstOrNull { d.title.contains(it, ignoreCase = true) }?.let {
            return "标题里有内部术语「$it」"
        }
        internalTerms.firstOrNull { d.suggestion.contains(it, ignoreCase = true) }?.let {
            return "问法里有内部术语「$it」"
        }
        banned.firstOrNull { d.title.contains(it) || d.suggestion.contains(it) }?.let {
            return "命中违禁措辞「$it」"
        }
        for (a in d.anchors) {
            if (refKey(a.materialId, a.quote, a.box) !in allowedRefs) {
                return "锚点不在已验证出处里：${a.materialId} / ${a.quote.take(12)}"
            }
        }
        return null
    }

    /**
     * 同一维度、**同一批出处**才合并：severity 高的赢，锚点合并后最多 3 条（提示词 §3.1 第 2 条）。
     *
     * 不按维度一刀切：同一个维度上可能真有两件不相干的事（例如 `WHO` 既要问卖家身份、
     * 又要问是否代拍），全并掉会把该问的吞了。判「是不是同一件事」看锚点有没有重叠——
     * 共享至少一条出处的，才是同一个缺口。
     */
    private fun mergeByDim(points: List<DraftPoint>): List<DraftPoint> {
        val result = ArrayList<DraftPoint>()
        for (p in points) {
            val idx = result.indexOfFirst { old ->
                old.dim == p.dim &&
                    old.anchors.any { a -> p.anchors.any { b -> refKey(a.materialId, a.quote, a.box) == refKey(b.materialId, b.quote, b.box) } }
            }
            if (idx < 0) {
                result += p
                continue
            }
            val old = result[idx]
            val winner = if (p.severity > old.severity) p else old
            val mergedAnchors = (winner.anchors + (if (winner === p) old.anchors else p.anchors))
                .distinctBy { refKey(it.materialId, it.quote, it.box) }
                .take(MAX_ANCHORS)
            result[idx] = winner.copy(anchors = mergedAnchors)
        }
        return result
    }

    private fun dimOrder(dim: String): Int = DIMS.indexOf(dim).let { if (it < 0) DIMS.size else it }

    companion object {
        const val MAX_POINTS = 10
        const val MAX_TITLE = 40
        const val MAX_SUGGESTION = 40
        const val MAX_ANCHORS = 3

        val DIMS = listOf("WHO", "WHAT", "COND", "UNTIL", "MONEY", "BASIS")
        val RISKS = listOf("USAGE", "MONEY", "REFUND", "PRIVACY")

        /** 出处指纹：`material_id|quote|box`，box 用定点两位小数避免浮点误差。 */
        fun refKey(materialId: String, quote: String, box: List<Double>?): String {
            val b = box?.joinToString(",") { String.format(java.util.Locale.ROOT, "%.2f", it) } ?: "null"
            // 引文按「去掉所有空白」归一化：模型常只改空格/换行，不归一化会把同一条引文
            // 当成「编造锚点」整条丢掉（P82 复审）。
            return "$materialId|${quote.filterNot { it.isWhitespace() }}|$b"
        }

        /** 浮点坐标按 0.01 容差比较，避免 63.5 与 63.500001 被当成两条。 */
        fun boxKey(box: List<Double>?): String =
            box?.joinToString(",") { String.format(java.util.Locale.ROOT, "%.2f", it) } ?: "null"
    }
}