package com.emptor.engine.journey

import com.emptor.engine.api.PassEstimate
import com.emptor.engine.api.PassPlan
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/**
 * T4 次卡周频次的纯计算：不读写存储、不碰界面。
 *
 * - 平均每周需用次数 = 剩余次数 ÷ 剩余周数
 * - 按计划周期内会用次数 = 计划每周次数 × 剩余周数
 * - 按计划约余次数 = 剩余次数 − 计划周期内会用次数（负数表示按计划不够）
 *
 * 只用 BigDecimal，中间值保留 DECIMAL128 精度，最后展示时最多两位小数 HALF_UP 并去尾零。
 * 缺起算日 / 到期日 / 剩余次数 / 剩余周数 / 计划每周次数，或数值无效时**一律拒算**，
 * 返回明确原因，不编一个看起来合理的频次。
 */
internal object PassEstimator {

    private val DECIMAL = Regex("^[0-9]+(\\.[0-9]+)?$")
    private val MATH = MathContext.DECIMAL128
    private val SHOW_SCALE = 2
    private val QUOTIENT_SCALE = 16

    fun estimate(plan: PassPlan): PassEstimate {
        val reasons = ArrayList<String>()
        val uses = plan.remainingUses
        if (uses == null) reasons += "缺少剩余次数"
        else if (uses <= 0) reasons += "剩余次数必须大于 0"

        val weeksText = plan.remainingWeeks?.trim().orEmpty()
        val weeks = weeksText.toBigDecimalOrNull()
        if (weeksText.isEmpty()) reasons += "缺少剩余周数（剩余期限）"
        else if (!DECIMAL.matches(weeksText) || weeks == null || weeks.signum() <= 0) {
            reasons += "剩余周数必须是大于 0 的十进制数"
        }

        val perWeekText = plan.plannedPerWeek?.trim().orEmpty()
        val perWeek = perWeekText.toBigDecimalOrNull()
        if (perWeekText.isEmpty()) reasons += "缺少计划每周次数"
        else if (!DECIMAL.matches(perWeekText) || perWeek == null) {
            reasons += "计划每周次数必须是非负十进制数"
        }

        if (plan.startedAt == null) reasons += "缺少起算日，无法估算每周需用次数"
        if (plan.validUntil == null) reasons += "缺少剩余期限的到期日，无法估算每周需用次数"
        if (plan.startedAt != null && plan.validUntil != null && plan.validUntil <= plan.startedAt) {
            reasons += "到期日必须晚于起算日，无法估算每周需用次数"
        }

        if (reasons.isNotEmpty()) {
            return PassEstimate(
                computable = false,
                reasons = reasons.distinct(),
                remainingUses = uses,
                remainingWeeks = weeksText.takeIf { it.isNotEmpty() },
                plannedPerWeek = perWeekText.takeIf { it.isNotEmpty() },
            )
        }

        val usesDec = BigDecimal(uses!!)
        val weeksDec = weeks!!
        val perWeekDec = perWeek!!

        val weeklyRaw = usesDec.divide(weeksDec, QUOTIENT_SCALE, RoundingMode.HALF_UP)
        val plannedUsesRaw = perWeekDec.multiply(weeksDec, MATH)
        val plannedRemainingRaw = usesDec.subtract(plannedUsesRaw, MATH)

        val weekly = show(weeklyRaw.setScale(SHOW_SCALE, RoundingMode.HALF_UP))
        val plannedUses = show(plannedUsesRaw.setScale(SHOW_SCALE, RoundingMode.HALF_UP))
        val plannedRemaining = show(plannedRemainingRaw.setScale(SHOW_SCALE, RoundingMode.HALF_UP))

        val formula = "剩余 ${uses} 次 ÷ 剩余 ${weeksText} 周 = 每周需用 ${weekly} 次；" +
            "按每周 ${perWeekText} 次的计划，${weeksText} 周约用 ${plannedUses} 次，" +
            "剩余 ${uses} − ${plannedUses} = ${plannedRemaining} 次。"
        return PassEstimate(
            computable = true,
            reasons = emptyList(),
            weeklyRequired = weekly,
            plannedUses = plannedUses,
            plannedRemaining = plannedRemaining,
            formula = formula,
            remainingUses = uses,
            remainingWeeks = weeksText,
            plannedPerWeek = perWeekText,
        )
    }

    /** 去掉尾随 0：`2.00` → `2`，`2.50` → `2.5`；负号照常保留。 */
    private fun show(value: BigDecimal): String =
        value.stripTrailingZeros().toPlainString().let { if (it == "-0") "0" else it }
}
