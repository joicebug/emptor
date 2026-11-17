package com.emptor.engine.verify

import java.io.File

/**
 * 白名单：只允许从这里列出的站点抓正文（《项目约定》§3.7 禁止品类规则库，出处等级见 `verify.md` §5）。
 *
 * 文件格式：一行一个主机名，`#` 开头为注释。条目 `sony.com.cn` 同时覆盖 `www.sony.com.cn`，
 * 因为官网常把 `www` 和裸域名混用；**不会**覆盖 `sony.com.cn.evil.com`（后缀匹配带点边界）。
 */
class Allowlist(private val entries: Set<String>) {

    val isEmpty: Boolean get() = entries.isEmpty()

    fun allows(host: String): Boolean {
        if (entries.isEmpty()) return true
        val h = host.lowercase()
        return entries.any { h == it || h.endsWith(".$it") }
    }

    companion object {

        /** 空表 = 不限制（只用于单测；生产必须传入真实白名单，否则等于没有白名单）。 */
        val ALLOW_ALL = Allowlist(emptySet())

        fun parse(text: String): Allowlist = Allowlist(
            text.lineSequence()
                .map { it.substringBefore('#').trim().lowercase() }
                .filter { it.isNotEmpty() }
                .toSet(),
        )

        fun load(file: File): Allowlist =
            if (file.isFile) parse(file.readText(Charsets.UTF_8)) else ALLOW_ALL
    }
}