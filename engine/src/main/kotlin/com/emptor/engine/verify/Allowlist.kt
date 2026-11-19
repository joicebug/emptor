package com.emptor.engine.verify

import java.io.File

/**
 * 白名单：只允许从这里列出的站点抓正文（《项目约定》§3.7 禁止品类规则库，出处等级见 `verify.md` §5）。
 *
 * 文件格式：一行一个主机名，`#` 开头为注释。条目 `sony.com.cn` 同时覆盖 `www.sony.com.cn`，
 * 因为官网常把 `www` 和裸域名混用；**不会**覆盖 `sony.com.cn.evil.com`（后缀匹配带点边界）。
 */
class Allowlist(
    val entries: Set<String>,
    /** 空表时的兜底方向：true = 全放行（只在单测里用），false = 一律拒（配置缺失时的安全侧）。 */
    private val allowAllWhenEmpty: Boolean = true,
) {

    val isEmpty: Boolean get() = entries.isEmpty()

    fun allows(host: String): Boolean {
        if (entries.isEmpty()) return allowAllWhenEmpty
        val h = host.lowercase()
        return entries.any { h == it || h.endsWith(".$it") }
    }

    companion object {

        /** 空表 = 不限制（只用于单测；生产必须传入真实白名单，否则等于没有白名单）。 */
        val ALLOW_ALL = Allowlist(emptySet(), allowAllWhenEmpty = true)

        /**
         * 白名单没打包进来时的兜底：**一律拒**，而不是一律放行（P38）。
         * 宁可 ④ 报「这个站点不在白名单」，也不要在用户不知情的时候把请求发到任意站点去。
         */
        val DENY_ALL = Allowlist(emptySet(), allowAllWhenEmpty = false)

        fun parse(text: String): Allowlist = Allowlist(
            text.lineSequence()
                .map { it.substringBefore('#').trim().lowercase() }
                .filter { it.isNotEmpty() }
                .toSet(),
        )

        /**
         * 给「从 assets 读出来的白名单」用：读不到或读成空表就退到 [DENY_ALL]。
         * 与 [parse] 的区别只有空表兜底方向；有效的表两者行为一致。
         */
        fun parseOrDeny(text: String): Allowlist =
            parse(text).let { if (it.isEmpty) DENY_ALL else it }

        fun load(file: File): Allowlist =
            if (file.isFile) parseOrDeny(file.readText(Charsets.UTF_8)) else DENY_ALL
    }
}