package com.emptor.engine.group

/**
 * 一页上会改变「这是不是同一个购买目标」的硬事实。
 *
 * 标题前缀、短间隔和读屏树骨架都只能说明「像同一个东西」；它们不能推翻用户已经明确选中的
 * 档位、商家或区服。这里只从页面原文抽取**明写**的值，缺项保持 null——缺项不等于冲突，
 * 仍可由标题/结构继续判断。
 */
internal data class PageFacts(
    val selected: String? = null,
    val merchant: String? = null,
    val region: String? = null,
    /** 页面明写「请选择…」但还没有已选值：这是候选列表，不是某个报价。 */
    val awaitingSelection: Boolean = false,
    /** 推荐位、空购物车、加载中等没有明确购买对象的页面。 */
    val noTarget: Boolean = false,
) {
    /** 有明确档位、商家、区服任一冲突，就不能属于同一组。 */
    fun conflictsWith(other: PageFacts): Boolean =
        (selected != null && other.selected != null && selected != other.selected) ||
            (merchant != null && other.merchant != null && merchant != other.merchant) ||
            (region != null && other.region != null && region != other.region)

    /** 需由归组器显式留在未归类，不能跟着相邻页/模型组一起入组。 */
    val nonTarget: Boolean get() = awaitingSelection || noTarget
}

/** 商家名常见尾词；也是标题候选的噪声特征（避免「松林夜校」压过「周末写作课」）。 */
internal val MERCHANT_SUFFIX = Regex(
    "(?:学堂|夜校|课堂|学院|教育|网校|书院|营养|运动|云盘|网盘|直充|闲置|旗舰店|专营店|专卖店|门店|药房|大药房|医馆|影院|影城|酒店|超市|书店)$",
)

internal object PageFactsExtractor {

    private val SELECTED = Regex(
        "^(?:已选(?:择)?|已选规格|已购(?:规格)?|选中的?|班型|充值档位|当前卡种|档位|档型|规格|型号|套餐|版本|所选规格|所选档位)\\s*[:：]\\s*(.+)$",
    )
    /** 控件选中态的平铺描述：`基础班 199 元\n支持回放，已选` / `…，selected`。 */
    private val SELECTED_SUFFIX = Regex(
        "^([\\s\\S]+?)[，,]\\s*(?:已选(?:中|择)?|selected|checked)\\s*$",
        RegexOption.IGNORE_CASE,
    )
    private val PRICE_TAIL = Regex(
        // 只把空白后另列的报价当尾部；`充值100元` 的面额就是档位，不能裁成「充值」。
        "\\s+[¥￥]?\\s*\\d+(?:\\.\\d+)?\\s*(?:元|块|圆|人民币|CNY|RMB).*$",
        RegexOption.IGNORE_CASE,
    )
    private val REGION = Regex("^(?:区服|服务器|大区|所在区服|所在地区|地区|区域)\\s*[:：]\\s*(.+)$")
    private val MERCHANT = Regex("^(?:商家|店铺|卖家|门店|机构|品牌|服务商|平台|经营者)\\s*[:：]\\s*(.+)$")
    private val RECOMMEND = Regex("(?:猜你喜欢|本周精选|换一批|为你推荐|相关推荐)")
    private val EMPTY_CART = Regex("(?:购物车.{0,8}(?:空|没有)|这里还是空的|去逛逛|暂无商品)")
    private val LOADING = Regex("(?:正在加载|加载中|稍后重试)")
    private val PENDING_SELECTION = Regex("(?:请选择|请先选择|选择后继续)")

    /**
     * OCR 形近字 / 繁体归一到常用简体，只用于「有没有待选提示行」的容错判断：
     * 不改原文，也不参与 selected / merchant / region 的抽取。
     *
     * 实样（candidate-2d7afdb image/07、image/08）：「请选择班型」被读成「靖选择班型」
     * 「靖选擇班型」「靖选译班型」。`清→请` 之后「清除选择」只是「请除选择」，
     * 中间隔着「除」，不会命中 `请选择`——清除选择的按钮文案不会被当成待选。
     */
    private val OCR_FOLD = mapOf(
        '請' to '请', '靖' to '请', '清' to '请', '情' to '请',
        '選' to '选',
        '擇' to '择', '譯' to '择', '译' to '择', '釋' to '择', '释' to '择',
        '泽' to '择', '搔' to '择',
        '後' to '后', '繼' to '继', '續' to '续',
    )

    private fun foldOcr(text: String): String = buildString(text.length) {
        for (ch in text) append(OCR_FOLD[ch] ?: ch)
    }

    fun extract(lines: List<String>): PageFacts {
        val trimmed = lines.map { it.trim() }.filter { it.isNotEmpty() }
        var explicitSelected: String? = null
        var controlSelected: String? = null
        var merchant: String? = null
        var region: String? = null
        for (line in trimmed) {
            SELECTED.matchEntire(line)?.let {
                if (explicitSelected == null) explicitSelected = normalize(it.groupValues[1])
            }
            if (controlSelected == null) {
                SELECTED_SUFFIX.matchEntire(line)?.let { hit ->
                    // 读屏原树是反向转义的 `\n`；View 里是真实换行。档位名都在第一行。
                    val head = hit.groupValues[1].substringBefore('\n').substringBefore("\\n").trim()
                    val label = head.replace(PRICE_TAIL, "").trim()
                    if (label.isNotEmpty()) controlSelected = normalize(label)
                }
            }
            REGION.matchEntire(line)?.let { if (region == null) region = normalize(it.groupValues[1]) }
            MERCHANT.matchEntire(line)?.let { if (merchant == null) merchant = normalize(it.groupValues[1]) }
            if (merchant == null && !line.any { it.isDigit() } && MERCHANT_SUFFIX.containsMatchIn(line)) {
                merchant = normalize(line)
            }
        }
        // 显式字段（「已选：进阶班」/「班型：…」）始终压过控件描述（「基础班，已选」），
        // 不依赖两类来源在平铺文本里的先后顺序。
        val selected = explicitSelected ?: controlSelected
        val joined = trimmed.joinToString("\n")
        val awaiting = selected == null && PENDING_SELECTION.containsMatchIn(foldOcr(joined))
        val noTarget = selected == null && !awaiting && (
            RECOMMEND.containsMatchIn(joined) ||
                EMPTY_CART.containsMatchIn(joined) ||
                LOADING.containsMatchIn(joined)
            )
        return PageFacts(
            selected = selected,
            merchant = merchant,
            region = region,
            awaitingSelection = awaiting,
            noTarget = noTarget,
        )
    }

    /** 比对前去掉空格与常见分隔符：`600 点券` 与 `600点券`、`500 克 × 2` 与 `500克×2` 同值。 */
    private fun normalize(raw: String): String =
        raw.replace(Regex("[\\s·•]+"), "")
            .trim('，', ',', '。', '；', ';', '：', ':')
            .lowercase()
}
