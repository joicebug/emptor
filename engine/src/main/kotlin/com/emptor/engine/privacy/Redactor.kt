package com.emptor.engine.privacy

/**
 * 出站前的敏感串遮盖（P12 方案 2、P23、A 的 P0）。
 *
 * 只做一件事：把**能定位到的隐私串**换成一串 `█`，长度保持不变。
 * 为什么保长度：遮完之后 `quote` 还是原文的子串（位置对得上），
 * 校验器、box 对齐、A 的高亮都不用改口径。
 *
 * 遮什么、不遮什么：
 * - 遮：手机号、身份证号、银行卡号（含四位一组写法）、座机、邮箱、长数字串（订单号/账号这类）。
 * - 不遮：姓名、地址、商品内容——这些是**结论的依据**，遮掉就没法核验了；
 *   姓名与地址靠「用户自己决定要不要送」与出站前的人工确认，不在这里误伤。
 *
 * 这是**规则兜底**，不保证穷尽：`hasSensitive` 是「还能不能安全出去」的最后一道闸，
 * 宁可拦下来报 `E_MASK_INCOMPLETE`，也不放一份可疑的 JSON 出去。
 */
object Redactor {

    /** 遮盖用的字符：与提示词里「看到 █ 不要还原」的约定同一个符号。 */
    const val MASK: Char = '█'

    private val RULES: List<Regex> = listOf(
        // 手机号（大陆，11 位，前后不能再贴数字）
        Regex("""(?<!\d)1[3-9]\d{9}(?!\d)"""),
        // 身份证：17 位 + 校验位（数字或 X）
        Regex("""(?<!\d)\d{17}[\dXx](?![\dXx])"""),
        // 银行卡/账号：16–19 位连续数字
        Regex("""(?<!\d)\d{16,19}(?!\d)"""),
        // 四位一组：6222 0212 3456 7890
        Regex("""(?<!\d)\d{4}\s\d{4}\s\d{4}(?:\s\d{4,7})?(?!\d)"""),
        // 座机：010-12345678 / 0755-1234567
        Regex("""(?<!\d)0\d{2,3}-\d{7,8}(?!\d)"""),
        // 邮箱
        Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}"""),
        // 长数字串：订单号、流水号、快递单号（11 位以上且不是手机号形态）
        Regex("""(?<![\dA-Za-z])\d{11,20}(?![\dA-Za-z])"""),
    )

    /** 把命中的隐私串换成等长 `█`。 */
    fun redact(text: String): String {
        if (text.isEmpty()) return text
        var out = text
        for (rule in RULES) {
            out = rule.replace(out) { match -> MASK.toString().repeat(match.value.length) }
        }
        return out
    }

    /** 还能不能出去：任何一条规则仍然命中就返回 true。 */
    fun hasSensitive(text: String): Boolean {
        if (text.isEmpty()) return false
        return RULES.any { it.containsMatchIn(text) }
    }

    /** 遮了几处、在哪一段，给日志与测试用；不参与判定。 */
    fun hits(text: String): List<IntRange> =
        RULES.flatMap { rule -> rule.findAll(text).map { it.range }.toList() }.sortedBy { it.first }
}