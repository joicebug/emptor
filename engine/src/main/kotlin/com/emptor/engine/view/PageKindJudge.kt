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
    private val CHAT_WORDS = listOf("在吗", "你好", "亲", "老板", "包邮吗", "可以便宜")
    private val PRODUCT_WORDS = listOf(
        "商品", "规格", "参数", "成色", "型号", "库存", "配件", "保修", "运费", "拍下", "宝贝",
    )

    /** 结构优先，其次关键词；都没有就是 `OTHER`。 */
    fun judge(items: List<ViewItem>): String {
        val texts = items.map { it.text }
        val joined = texts.joinToString("\n")
        if (PAYMENT_WORDS.any { joined.contains(it) }) return PAYMENT

        if (looksLikeChat(items) || CHAT_WORDS.any { joined.contains(it) }) return CHAT

        if (PRODUCT_WORDS.any { joined.contains(it) } || joined.contains('¥') || joined.contains('￥')) {
            return PRODUCT
        }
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