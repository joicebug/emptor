package com.emptor.collect.service

private const val MASK = "［已遮盖］"
private val sensitiveLabels = Regex(
    """(收货地址|详细地址|地址|收件人|收货人|联系人|姓名|联系电话|手机号码|手机号|银行卡号|银行卡尾号|身份证号(?:码)?|验证码|支付密码|订单号|交易单号)(?:[：:][ \t]*(?:\r?\n[ \t]*)?|[ \t]+|\r?\n[ \t]*)[^\r\n]+""",
)
private val sensitiveNumbers = Regex(
    """(?<![\p{Nd}])(?:(?:\p{Nd}[ \t-]?){17}[\p{Nd}XxＸｘ]|(?:\p{Nd}[ \t-]?){15,18}\p{Nd}|[1１][3-9３-９](?:[ \t-]?\p{Nd}){9})(?![\p{Nd}])""",
)
private val email = Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""")

/** shortcut: fixed preview patterns only; D must verify masking on the outgoing copy before upload. */
internal fun redactPreview(text: String): String {
    val labeled = sensitiveLabels.replace(text) { match -> match.groupValues[1] + "：" + MASK }
    return email.replace(sensitiveNumbers.replace(labeled, MASK), MASK)
}
