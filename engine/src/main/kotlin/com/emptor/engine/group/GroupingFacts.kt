package com.emptor.engine.group

import com.emptor.engine.view.VisualSelectionEvidence
import com.emptor.engine.view.VisualSelectionStatus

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
    /** 页面明写「请选择…」、或列有多档互斥报价却无选中态/结算语境：这是候选列表，不是某个报价。 */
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

/** 同页多档候选的互斥类型族：只有同族下出现 ≥2 个不同带价选项才视作互斥多档列表。 */
internal enum class OptionFamily {
    CLASS,
    EDITION,
    TIER,
    PLAN,
    CARD,
    CYCLE,
    SPEC,
}

internal data class PricedOption(
    val label: String,
    val normalized: String,
    val family: OptionFamily,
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
     * 订单、结算、履约、组合单明细信号：这类页面即使列出多项金额（如套餐明细、组合单分项、
     * 应付/实付/小计/运费），也不是「多档互斥待选列表」，不得按待选拦截。
     */
    private val ORDER_OR_SETTLEMENT_OR_COMBO = Regex(
        "(?:订单(?:号|编号|状态|详情|金额)?|交易(?:号|成功|完成|关闭)|下单时间|付款时间|支付(?:方式|成功|时间|金额)|" +
            "确认订单|提交订单|实付(?:款|金额)?|应付(?:款|金额)?|合计|总计|共计|小计|待支付|已支付|已付款|" +
            "已发货|已签收|已到账|到账记录|已开通|收货地址|物流|快递单号|运费|邮费|退款|售后|发票|" +
            "组合单|套餐包含|包含以下|清单明细|商品清单|数量\\s*[×xX*:]\\s*\\d+)",
    )

    /** 带价格的候选项行：`基础班 199 元` / `基础班199元` / `进阶班 259 元，回放 90 天` / `标准版：99元`。 */
    private val PRICED_OPTION_LINE = Regex(
        "^([^\\s¥￥：:，,。；;]{1,20}?)(?:\\s*[:：]\\s*|\\s+)[¥￥]?\\s*\\d+(?:\\.\\d{1,2})?\\s*(?:元|块|圆|CNY|RMB)(?:\\s|$|[，,；;。/（(])" +
            "|^([^\\s¥￥：:，,。；;0-9]{1,12}[班版款型档级阶卡包])\\s*[¥￥]?\\s*\\d+(?:\\.\\d{1,2})?\\s*(?:元|块|圆|CNY|RMB)(?:\\s|$|[，,；;。/（(])",
        RegexOption.IGNORE_CASE,
    )

    /** 非互斥档位前缀（费用拆分、首期/续费、促销价等），不得算作待选候选项。 */
    private val NON_OPTION_LABEL = Regex(
        "^(?:原价|现价|特价|活动价|券后|到手|实付|应付|合计|总计|共计|小计|首月|次月|首期|续费|每月|" +
            "定金|尾款|押金|运费|邮费|折扣|立减|优惠|满减|赠品|价值|单价|均价|均摊|课时费|教材费|服务费|手续费)",
    )

    private val FAMILY_CYCLE = Regex("^(?:月付|季付|年付|按月|按季|按年|包月|包季|包年|连续包月|连续包季|连续包年)$")
    private val FAMILY_SPEC = Regex(
        "^(?:[\\u4e00-\\u9fa5A-Za-z]{0,6})?\\d+(?:\\.\\d+)?\\s*(?:克|千克|公斤|毫克|g|kg|mg|毫升|升|ml|l|片|粒|盒|瓶|袋|支|次|节|天|月|年|gb|tb|点券|币)(?:\\s*[×xX*]\\s*\\d+)?$",
        RegexOption.IGNORE_CASE,
    )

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

    /** 识别带明确价格的互斥档位候选项（P0 分享未选档判定与 P1 截图候选定位共用）。 */
    fun extractPricedOption(rawLine: String): PricedOption? {
        val line = rawLine.trim()
        if (line.isEmpty()) return null
        val match = PRICED_OPTION_LINE.find(line) ?: return null
        val rawLabel = (match.groupValues[1].ifEmpty { match.groupValues[2] }).trim()
        if (rawLabel.isEmpty() || NON_OPTION_LABEL.containsMatchIn(rawLabel)) return null
        val family = classifyOptionFamily(rawLabel) ?: return null
        val norm = normalize(rawLabel)
        if (norm.isEmpty()) return null
        return PricedOption(label = rawLabel, normalized = norm, family = family)
    }

    private fun classifyOptionFamily(label: String): OptionFamily? = when {
        FAMILY_CYCLE.matches(label) -> OptionFamily.CYCLE
        label.endsWith("套餐") || label.endsWith("方案") || label.endsWith("组合") -> OptionFamily.PLAN
        label.endsWith("会员") || label.endsWith("卡") || label.endsWith("包") -> OptionFamily.CARD
        label.endsWith("班") -> OptionFamily.CLASS
        label.endsWith("版") || label.endsWith("款") || label.endsWith("型") -> OptionFamily.EDITION
        label.endsWith("档") || label.endsWith("级") || label.endsWith("阶") -> OptionFamily.TIER
        FAMILY_SPEC.matches(label) -> OptionFamily.SPEC
        else -> null
    }

    /** 同页列出 ≥2 个同族带价互斥选项、且无订单/结算/组合单语境时，视作多档未选候选页。 */
    private fun hasUnselectedMultiTierOptions(lines: List<String>, joined: String): Boolean {
        if (ORDER_OR_SETTLEMENT_OR_COMBO.containsMatchIn(joined)) return false
        val byFamily = HashMap<OptionFamily, MutableSet<String>>()
        for (line in lines) {
            val opt = extractPricedOption(line) ?: continue
            byFamily.getOrPut(opt.family) { LinkedHashSet() }.add(opt.normalized)
        }
        return byFamily.values.any { it.size >= 2 }
    }

    fun extract(lines: List<String>, visualSelection: VisualSelectionEvidence? = null): PageFacts {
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
        val textSelected = explicitSelected ?: controlSelected
        var selected = textSelected
        var visualConflict = false
        if (visualSelection != null) {
            when (visualSelection.status) {
                VisualSelectionStatus.CONFLICT -> {
                    selected = null
                    visualConflict = true
                }
                VisualSelectionStatus.UNIQUE -> {
                    val visualNorm = visualSelection.selectedLabel?.let(::normalize)?.takeIf { it.isNotEmpty() }
                    if (visualNorm != null) {
                        if (textSelected != null && textSelected != visualNorm) {
                            // 图文冲突：视觉单选标记与文本明写「已选」指向不同档位，不猜档、保持待确认。
                            selected = null
                            visualConflict = true
                        } else if (textSelected == null) {
                            selected = visualNorm
                        }
                    }
                }
            }
        }
        val joined = trimmed.joinToString("\n")
        val awaiting = visualConflict || (
            selected == null && (
                PENDING_SELECTION.containsMatchIn(foldOcr(joined)) ||
                    hasUnselectedMultiTierOptions(trimmed, joined)
                )
            )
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
    internal fun normalize(raw: String): String =
        raw.replace(Regex("[\\s·•]+"), "")
            .trim('，', ',', '。', '；', ';', '：', ':')
            .lowercase()
}
