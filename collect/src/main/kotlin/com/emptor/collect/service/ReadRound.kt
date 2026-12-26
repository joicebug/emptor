package com.emptor.collect.service

import com.emptor.collect.capture.CaptureTree

internal fun frameKey(window: Int, target: AutoTarget, tree: CaptureTree): String =
    "$window:${target.sessionTarget}:${tree.truncated}:${frameFingerprint(tree.root)}"

/** Never reuse this object, even for a restart on the same app and session. */
internal class ReadRound(val session: String, val pkg: String, val options: AutoCaptureOptions?) {
    @Volatile private var active = true
    private var last: String? = null
    private var hadImage = false

    @Synchronized fun invalidate() { active = false }

    fun accepts(id: String?, owner: String, current: AutoCaptureOptions?): Boolean =
        active && session == id && pkg == owner && (options == null || options == current)

    // Adjacent duplicates only. A usable screenshot can upgrade a text-only sample.
    fun distinct(stamp: String, image: Boolean): Boolean {
        if (stamp == last && (hadImage || !image)) return false
        last = stamp
        hadImage = image
        return true
    }
}

private val privateWindow = Regex(
    "login|signinactivity|password|passwd|cashier|paymentactivity|payactivity|paypwd|chatting|privatechat|chatactivity|conversationactivity",
    RegexOption.IGNORE_CASE,
)
internal fun privateClass(name: String) = privateWindow.containsMatchIn(name.substringAfterLast('.'))

private val privateLabel = Regex(
    "登录|立即登录|账号登录|密码登录|短信登录|验证码登录|手机号登录|登录/注册|登录或注册|请输入.*密码|支付密码|" +
        "确认支付|立即支付|确认付款|立即付款|输入密码|收银台|付款码|聊天详情|发送消息|按住说话|私信|私聊|聊天记录|输入消息|发送给朋友|" +
        "sign in|log in|enter password|confirm payment|send message",
    RegexOption.IGNORE_CASE,
)
internal fun privateText(value: CharSequence?) = value != null && privateLabel.matches(value.trim())

private val navigation = setOf(
    "首页", "推荐", "分类", "购物车", "我的", "返回", "分享", "更多", "客服", "店铺", "收藏",
    "加入购物车", "立即购买", "关注", "搜索", "消息", "回到顶部", "返回顶部", "详情", "评价",
)
internal fun navigationOnly(text: Sequence<String>): Boolean = text.all { it.trim() in navigation }
