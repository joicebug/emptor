package com.emptor.engine.journey

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.text.Normalizer
import java.util.Locale

/**
 * 同口径单位价的纯计算：不读写存储、不碰界面。
 *
 * 单位换算拆成两步：
 * - `toBase`：把输入数量换到基础单位（g / ml / 原单位）；
 * - `displayFactor`：把每 1 个基础单位的金额换到展示单位（元/千克、元/升或原单位）。
 * 例如 0.8 kg = 0.8 × 1000 g，再按每千克展示，不能把输入单位一律当成 1000。
 *
 * 中间金额用 [MathContext.DECIMAL128] 保留精度；只有最终展示的字符串才 setScale(2)。
 */
internal object PriceCalculator {

    private val QUANTITY = Regex("^[0-9]+(\\.[0-9]+)?$")
    private val ONE = BigDecimal.ONE
    private val THOUSAND = BigDecimal(1000)
    private val RESULT_SCALE = 2
    private val MATH = MathContext.DECIMAL128
    private val MATH_SCALE = 16

    data class UnitSpec(
        val dimension: String,
        /** 输入 1 个单位等于多少基础单位（g / ml / 原单位）。 */
        val toBase: BigDecimal,
        val displayName: String,
        /** 展示 1 个展示单位等于多少基础单位（质量→千克、体积→升）。 */
        val displayFactor: BigDecimal,
    )

    data class QuantityCheck(
        /** 数量 × 份数 × toBase，已按基础单位计。 */
        val baseAmount: BigDecimal? = null,
        val spec: UnitSpec? = null,
        val problem: String? = null,
    )

    data class PriceNumbers(
        val currentRaw: BigDecimal,
        val previousRaw: BigDecimal,
        val deltaRaw: BigDecimal,
        val percentRaw: BigDecimal,
        val currentText: String,
        val previousText: String,
        val deltaText: String,
        val percentText: String,
    )

    fun quantityOf(value: String?, unit: String?, count: Int, who: String): QuantityCheck {
        if (value.isNullOrBlank() || unit.isNullOrBlank()) return QuantityCheck(problem = "$who 缺少数量或单位，不能比较")
        if (!QUANTITY.matches(value.trim())) return QuantityCheck(problem = "$who 的数量不是有效十进制数，不能比较")
        val raw = value.trim().toBigDecimalOrNull()
        if (raw == null || raw.signum() <= 0) return QuantityCheck(problem = "$who 的数量必须大于 0，不能比较")
        if (count < 1) return QuantityCheck(problem = "$who 的数量份数无效，不能比较")
        val spec = unitSpec(unit)
        return QuantityCheck(baseAmount = raw.multiply(BigDecimal(count)).multiply(spec.toBase), spec = spec)
    }

    fun unitSpec(raw: String): UnitSpec {
        val u = Normalizer.normalize(raw.trim(), Normalizer.Form.NFKC).lowercase(Locale.ROOT)
        return when (u) {
            "g", "克" -> UnitSpec("mass", ONE, "千克", THOUSAND)
            "kg", "千克", "公斤" -> UnitSpec("mass", THOUSAND, "千克", THOUSAND)
            "mg", "毫克" -> UnitSpec("mass", BigDecimal("0.001"), "千克", THOUSAND)
            "l", "升" -> UnitSpec("volume", THOUSAND, "升", THOUSAND)
            "ml", "毫升" -> UnitSpec("volume", ONE, "升", THOUSAND)
            else -> UnitSpec("unit:$u", ONE, raw.trim(), ONE)
        }
    }

    /**
     * 返回 null 表示「上次单位价为 0」：这种情况不计算涨跌幅，由调用方给拒算原因。
     * 调用前必须确认两个 quantityOf 都没有 problem。
     */
    fun compare(
        currentMinor: Long,
        currentQty: QuantityCheck,
        previousMinor: Long,
        previousQty: QuantityCheck,
    ): PriceNumbers? {
        val currentSpec = requireNotNull(currentQty.spec) { "currentQty must be valid" }
        val previousSpec = requireNotNull(previousQty.spec) { "previousQty must be valid" }
        val currentBase = requireNotNull(currentQty.baseAmount) { "currentQty must be valid" }
        val previousBase = requireNotNull(previousQty.baseAmount) { "previousQty must be valid" }

        val currentRaw = BigDecimal.valueOf(currentMinor).movePointLeft(2)
            .divide(currentBase, MATH_SCALE, RoundingMode.HALF_UP)
            .multiply(currentSpec.displayFactor)
        val previousRaw = BigDecimal.valueOf(previousMinor).movePointLeft(2)
            .divide(previousBase, MATH_SCALE, RoundingMode.HALF_UP)
            .multiply(previousSpec.displayFactor)
        if (previousRaw.signum() == 0) return null

        // 差值与百分比都用上面未舍入的 raw 值计算，最后才 setScale(2)。
        val deltaRaw = currentRaw.subtract(previousRaw, MATH)
        val percentRaw = deltaRaw.divide(previousRaw, MATH).multiply(BigDecimal(100))
        return PriceNumbers(
            currentRaw = currentRaw,
            previousRaw = previousRaw,
            deltaRaw = deltaRaw,
            percentRaw = percentRaw,
            currentText = currentRaw.setScale(RESULT_SCALE, RoundingMode.HALF_UP).toPlainString(),
            previousText = previousRaw.setScale(RESULT_SCALE, RoundingMode.HALF_UP).toPlainString(),
            deltaText = deltaRaw.setScale(RESULT_SCALE, RoundingMode.HALF_UP).toPlainString(),
            percentText = percentRaw.setScale(RESULT_SCALE, RoundingMode.HALF_UP).toPlainString(),
        )
    }
}
