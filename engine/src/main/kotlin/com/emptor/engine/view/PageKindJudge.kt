package com.emptor.engine.view

/**
 * 页型判定（P23：C 不再写 `page_kind`，由 D 统一判）。
 *
 * 判不出来就填 `OTHER`，**不猜**：页型只影响 ⑤ 的页型减法（付款页该有哪些字段），
 * 猜错了会凭空造出一条「缺席」结论。宁可少减一条，不许多编一条。
 *
 * 四类的判据都只看用户看得见的字：
 * - `PAYMENT`：出现支付/付款/实付/订单号/收款这类**交易动作**词；
 * - `CHAT`：左右两侧都有带框的短句（聊天气泡），或出现寒暄语；
 * - `PRODUCT`：出现商品/规格/成色/型号/库存这类**商品描述**词，或价格符号；
 * - 其余 `OTHER`。
 *
 * **结构判据只对截图/粘贴这类「整块界面」可靠**：网页读屏树里左右两列是布局
 * （左边导航、右边按钮），不是对话双方。京东商品页 48 个节点里 47 个是带框短句、
 * 左右都占，结构判据必然命中，于是整页被判成 `CHAT`——所以 A11Y_TREE 来源要
 * 用 `allowStructural = false` 关掉它（P50）。
 */
object PageKindJudge {

    const val PRODUCT = "PRODUCT"
    const val CHAT = "CHAT"
    const val PAYMENT = "PAYMENT"
    const val OTHER = "OTHER"

    const val DEFAULT = OTHER

    private val PAYMENT_WORDS = listOf(
        "支付", "付款", "实付", "已付", "收款", "订单号", "交易成功", "待发货", "确认收货", "退款到账",
    )

    /** 明确的对话用语：出现就按聊天算，不依赖布局。 */
    private val CHAT_WORDS = listOf(
        "在吗", "还在吗", "你好", "包邮吗", "可以便宜", "能便宜", "便宜点", "最低多少", "怎么卖",
    )

    /** 弱对话词：只在「看得出气泡左右分布」时才算，「亲肤」「老板电器」这类商品词会误伤。 */
    private val CHAT_WEAK_WORDS = listOf("亲", "老板")

    private val PRODUCT_WORDS = listOf(
        "商品", "规格", "参数", "成色", "型号", "库存", "配件", "保修", "运费", "拍下", "宝贝",
    )

    /**
     * @param allowStructural 是否允许用「左右气泡」这类结构特征判聊天。
     *   网页读屏树（A11Y_TREE）必须传 `false`，否则商品页会被判成聊天。
     */
    fun judge(items: List<ViewItem>, allowStructural: Boolean = true): String {
        val joined = items.joinToString("\n") { it.text }

        // 支付页也要有「钱」的证据：光出现「付款」「发货」是商品页的说明文案。
        val paymentWord = PAYMENT_WORDS.any { joined.contains(it) }
        val paymentStrong = paymentWord && (
            joined.contains('¥') || joined.contains('￥') || Regex("\\d{6,}").containsMatchIn(joined)
            )
        if (paymentStrong) return PAYMENT

        if (allowStructural && looksLikeChat(items)) return CHAT

        if (CHAT_WORDS.any { joined.contains(it) }) return CHAT

        if (PRODUCT_WORDS.any { joined.contains(it) } || joined.contains('¥') || joined.contains('￥')) {
            return PRODUCT
        }

        // 有支付动作词、又没有商品描述：才按支付页算。
        if (paymentWord) return PAYMENT

        if (CHAT_WEAK_WORDS.any { joined.contains(it) }) return CHAT

        return OTHER
    }

    /**
     * 聊天的结构特征：**两侧都有**带框的短句（气泡），且短句占多数。
     * 单侧对齐的业务页（价格靠右、标题居中）不算聊天。
     */
    private fun looksLikeChat(items: List<ViewItem>): Boolean {
        val boxed = items.filter { it.box != null && it.text.length <= 40 }
        if (boxed.size < 4) return false
        val left = boxed.count { it.align == Align.LEFT }
        val right = boxed.count { it.align == Align.RIGHT }
        if (left < 2 || right < 2) return false
        return boxed.size * 100 / items.size >= 60
    }
}