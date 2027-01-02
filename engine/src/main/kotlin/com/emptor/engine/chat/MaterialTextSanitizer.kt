package com.emptor.engine.chat

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 四层防脏文本管道的核心净水引擎（L2 入库规范化 + L3 RAG 准入门禁）。
 *
 * 目标：从源头与入库门禁永久阻止「搜索引擎导航词、追踪 URL、截图哈希文件名、断网报错、
 * 测试占位名」污染端侧 RAG 与前端展示，而不是事后手动删除。
 */
object MaterialTextSanitizer {

    private val urlPattern = Regex("""(?i)https?://\S+|(?:^|\s)(?:tc|s|search)\?[a-z0-9_=&.%+-]{4,}""")
    private val dataUriBase64Pattern = Regex("""(?i)(?:data:image/[^;\s]+;base64,|svg\+xml;base64,)[A-Za-z0-9+/=]{16,}""")
    private val trackingParamPattern = Regex("""(?i)\b(?:spm|ref|lid|scm|utparam|clickid|pvid|wfr|from|wd)=[^\s&|]+""")
    private val hashFilenamePattern = Regex("""(?i)(?<![a-z0-9])[0-9a-f]{12,}\.(?:png|jpe?g|webp|txt|json)(?![a-z0-9])""")
    private val noisePhrasePattern = Regex(
        """(?i)(?:no internet connection|err_internet_disconnected|网页无法打开|网络未连接|连接已重置|百度一下[,，、\s]*你就知道|百度一下|[-—]\s*百度(?:\s*综合)?|百度\s*综合|搜索精选|用户头像|登录\s*/?\s*注册|立即登录|打开\s*app|下载\s*app|跳过广告|广告\s*关闭|lqzx_recommend|猜你喜欢|大家都在搜|相关搜索|换一换|查看更多结果)""",
    )
    private val marketingBracketPattern = Regex("""【(?:官方旗舰店|限时秒杀|直降|包邮|热卖|爆款|新品上市|百亿补贴|大促|活动价|立减|领券)[^】]{0,16}】""")
    private val testPlaceholderTitle = Regex("""(?i)^(?:未命名(?:交易|商品会话|会话)?|p\d{1,3}test|test[\w-]*|demo[\w-]*|新建会话\d*)$""")
    private val multiSepPattern = Regex("""[\s|·/\\\-_=]{2,}""")
    private val dateFormatter = DateTimeFormatter.ofPattern("MM-dd")

    /**
     * L2：清洗原始材料文本与摘要，剥离导航词、追踪参数、哈希文件名与断网报错，
     * 保留真实商品名称、价格、规格、保修与客服承诺语义。
     */
    fun sanitizeContent(raw: String): String {
        if (raw.isBlank()) return ""
        val lines = raw.replace('\r', '\n').split('\n')
        val kept = ArrayList<String>(lines.size)
        val seen = LinkedHashSet<String>()
        for (line in lines) {
            var s = line
            s = dataUriBase64Pattern.replace(s, " ")
            s = urlPattern.replace(s, " ")
            s = trackingParamPattern.replace(s, " ")
            s = hashFilenamePattern.replace(s, " ")
            s = noisePhrasePattern.replace(s, " ")
            s = marketingBracketPattern.replace(s, " ")
            s = multiSepPattern.replace(s, " ").trim(' ', '·', '|', '-', '_', '/', ',', '，', ';', '；')
            if (s.length < 2) continue
            if (isPureNoiseToken(s)) continue
            if (seen.add(s)) kept.add(s)
        }
        return kept.joinToString(" · ")
    }

    /**
     * L3：端侧 RAG 准入门禁。
     * 判断一条材料/摘要切片是否具备真实消费/商品信息价值；纯导航词、断网页或噪声占比过高的文本直接拒写。
     */
    fun isWorthIndexing(rawOrCleaned: String, chunkType: String = "MATERIAL_RAW"): Boolean {
        if (rawOrCleaned.isBlank()) return false
        // 用户显式保存的购买记录、交付核验与个人经验一律保留（只做轻量去噪）
        if (chunkType == "PURCHASE_FACT" || chunkType == "DELIVERY_OUTCOME" || chunkType == "USER_MEMORY") {
            return sanitizeContent(rawOrCleaned).length >= 4
        }
        val cleaned = sanitizeContent(rawOrCleaned)
        if (cleaned.length < 6) return false
        val effectiveChars = cleaned.count { ch ->
            ch in '0'..'9' || ch in 'a'..'z' || ch in 'A'..'Z' ||
                Character.UnicodeScript.of(ch.code) == Character.UnicodeScript.HAN
        }
        if (effectiveChars < 6) return false
        // 如果原始长度很长但清洗后残留不足 20% 且有效字不足 12，则判定为垃圾导航页
        val rawEffective = rawOrCleaned.count { !it.isWhitespace() }.coerceAtLeast(1)
        val surviveRatio = cleaned.length.toDouble() / rawEffective.toDouble()
        if (rawEffective >= 30 && surviveRatio < 0.20 && effectiveChars < 12) return false
        return true
    }

    /** 判断标题是否属于「未命名 / 测试占位」需要自动重写。 */
    fun isPlaceholderTitle(title: String?): Boolean {
        val t = title.orEmpty().trim()
        if (t.isBlank()) return true
        return testPlaceholderTitle.matches(t) || t.startsWith("未命名交易") || t.startsWith("未命名商品")
    }

    /**
     * 为会话/RAG 条目生成干净可读的标题：
     * - 原始标题合法且无脏词 → 清洗后保留；
     * - 原始标题是占位名/含脏词 → 自动从净水后的正文提取首个高信息量商品短语，否则回退「商品比对 · MM-dd」。
     */
    fun normalizeSessionTitle(rawTitle: String?, cleanedBody: String, createdAt: Long): String {
        val cleanTitle = sanitizeContent(rawTitle.orEmpty()).take(24).trim()
        if (cleanTitle.length >= 2 && !isPlaceholderTitle(cleanTitle)) {
            return cleanTitle
        }
        val body = sanitizeContent(cleanedBody)
        val candidate = body.split(" · ", " ", "，", "。", ";", "；")
            .map { it.trim() }
            .firstOrNull { seg ->
                seg.length in 3..22 && !isPlaceholderTitle(seg) && !isPureNoiseToken(seg)
            }
        if (!candidate.isNullOrBlank()) return candidate.take(20)
        val date = if (createdAt > 0L) {
            Instant.ofEpochMilli(createdAt).atZone(ZoneId.systemDefault()).toLocalDate().format(dateFormatter)
        } else {
            "近期"
        }
        return "商品比对 · $date"
    }

    private fun isPureNoiseToken(s: String): Boolean {
        val lower = s.lowercase().trim()
        if (lower in PURE_NOISE_EXACT) return true
        if (lower.all { it.isDigit() || it in setOf('#', '.', '-', '_', '/', ':') }) return true
        return false
    }

    private val PURE_NOISE_EXACT = setOf(
        "综合", "全部", "视频", "图片", "资讯", "贴吧", "知道", "文库", "地图", "采购",
        "返回", "首页", "我的", "购物车", "消息", "客服", "店铺", "收藏", "分享", "更多",
        "登录", "注册", "确定", "取消", "关闭", "搜索", "筛选", "排序", "销量", "推荐",
        "百度", "苏宁", "淘宝", "京东", "拼多多", "小红书",
    )
}
