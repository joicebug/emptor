package com.emptor.engine.group

import com.emptor.engine.verify.Finding
import com.emptor.engine.verify.MaterialRef
import com.emptor.engine.verify.Rejection
import com.emptor.engine.verify.VerifyResult

/**
 * 跨组硬过滤：模型可能在一次调用里跨商品引用（A 的价格 vs B 的保修），engine 不信它。
 *
 * 规则：一条结论的全部材料引用都落在同一个 `product_key` 才留；`null`（未归类）之间视为同组，
 * 未归类与已归组之间视为跨组。丢掉的不静默：转成 [Rejection]，计进 `dropped`。
 */
object GroupScope {

    fun keepIntraGroup(findings: List<Finding>, groupOf: Map<String, String?>): VerifyResult {
        val kept = ArrayList<Finding>(findings.size)
        val rejected = ArrayList<Rejection>()
        for (finding in findings) {
            val groups = finding.refs.filterIsInstance<MaterialRef>()
                .map { groupOf[it.materialId] }
                .distinct()
            if (groups.size <= 1) {
                kept += finding
            } else {
                rejected += Rejection(
                    reason = "CROSS_GROUP",
                    statement = finding.statement,
                    detail = "引用了不同商品的材料：" + groups.joinToString(" / ") { it ?: "未归类" },
                )
            }
        }
        return VerifyResult(kept, rejected, rejected.size, emptyList())
    }
}