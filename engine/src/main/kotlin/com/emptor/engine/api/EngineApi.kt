package com.emptor.engine.api

/** C 与 D 共用的商品抓屏暂存目录，位于引擎私有根下。 */
const val PRODUCT_CAPTURE_HANDOFF = "product-capture"

/**
 * 接口④：D → A 的全部可见面。改这里的任何签名 = 改接口④，当天通知 A。
 * 字段与 contracts/schemas/{confirm_point,session_summary}.schema.json 一一对应。
 *
 * 约定：
 * - A 只认 [EngineResult]：成功拿 data，失败拿 code/message，不抛异常过来。
 * - A 不读 D 的文件、不碰数据库、不自己算风险等级。
 * - 所有 id（session_id / point_id / material_id）都是 D 生成的字符串，A 只透传。
 */

/** 统一返回壳。错误码见 contracts/README.md §错误码。 */
sealed class EngineResult<out T> {
    data class Ok<T>(val data: T) : EngineResult<T>()
    data class Err(val code: String, val message: String) : EngineResult<Nothing>()
}

/**
 * 送料项（接口①的入口形态）。
 * A 只负责给来源，落盘、算 sha256、去重、定 seq 全由 D 做；C 的采集器走的是同一条落盘路径。
 */
data class SubmitItem(
    val kind: String,          // IMAGE / TEXT（目前只这两类；A11Y_TREE 只由 C 采集产生）
    val uri: String? = null,   // 选图 / 系统分享进来的 content:// 或 file://
    val text: String? = null,  // 粘贴的纯文本
    val trigger: String = "USER_SHARE", // USER_SHARE / USER_PASTE / USER_CAPTURE
    /**
     * B04：这份内容**是谁给的**。缺省 [USER_NOTE] 是保守选择——用户手输的都是自己的说明，
     * 宁可把卖家原话降级成「用户理解」，也不能把用户转述当成对方承诺（那正是 B04 的原问题）。
     * 分享 / 粘贴对方原文时，由 A 显式传 `"SHARED"` 或 `"OBSERVED"`。
     */
    val provenance: String = "USER_NOTE",
    /**
     * B02：商品级补料的归属。
     *
     * - `null`：会话级材料，交给分组器（现状不变）；
     * - 非空：直接落进该商品组，`product_key_source = MANUAL`，后续 AI 归组不覆盖。
     *
     * 归属按**每个 item** 各自生效，不要求整批同组；D 在建任务前逐项校验组存在。
     */
    val groupKey: String? = null,
    /** 会话待发队列只保存原件。用户确认发送后再走 generateChatCards。 */
    val stageOnly: Boolean = false,
)

data class Anchor(
    val materialId: String,
    val box: List<Double>?, // TEXT 材料为 null（docs/plan/待决问题.md P1）
    val quote: String,
)

/**
 * 材料识别结果里的一行（审查 A05）。
 *
 * `box` 是原图上的百分比坐标 `[x1, y1, x2, y2]`，A 用它在图上画高亮；
 * TEXT 材料的行没有坐标（`box = null`），只能按顺序对照。
 */
data class MaterialLine(
    val text: String,
    val box: List<Double>?,
    val align: String,
    val depth: Int,
)

/** 一份材料的逐行识别结果；`lines` 的顺序就是原文顺序。 */
data class MaterialLines(
    val materialId: String,
    val kind: String,
    val width: Int,
    val height: Int,
    val extractorVersion: String,
    val lines: List<MaterialLine>,
)

/**
 * 一条「模型说了、但出处对不上」的降级线索（L 类）。
 *
 * 与 [ConfirmPoint] 的区别必须让用户一眼看出来：ConfirmPoint 是**已核实**的待确认点，
 * Lead 是**我们判不准**的候选。A 端必须分开呈现，Lead 不能混进待办、不能计入「已核实」。
 */
data class UnverifiedLead(
    val leadId: String,
    val kind: String,
    val hard: String,
    val reason: String,
    val statement: String,
    val impact: String,
    val refs: List<LeadRef>,
    val detail: String,
    /** `IN_GROUP` / `UNGROUPED` / `CROSS_GROUP`；跨组只作背景，默认折叠。 */
    val scope: String,
    val groupKeys: List<String>,
    val createdAt: Long,
)

data class LeadRef(
    val materialId: String = "",
    val quote: String = "",
    val url: String = "",
)

data class ConfirmPoint(
    val pointId: String,
    val sessionId: String,
    val title: String,
    val dim: String,       // WHO / WHAT / COND / UNTIL / MONEY / BASIS
    val risk: String,      // USAGE / MONEY / REFUND / PRIVACY
    val severity: Int,     // 1 提示 / 2 建议问 / 3 必须问
    val suggestion: String,
    val status: String,    // PENDING / CONFIRMED / SKIPPED / FALSE_POSITIVE / SUPPLEMENTED
    val anchors: List<Anchor>, // 1..3 条
    /** 所属商品组；null = 未归类（不参与组内核对）。契约 v1.1。 */
    val groupKey: String? = null,
    /**
     * 这条点的核对范围。`IN_GROUP` = 锚点落在已归类商品里；
     * `UNGROUPED` = 锚点全在未归类材料上，**没有分组约束**。
     *
     * 不拒绝未归类的跨组判断是为了不制造沉默失败，但代价是这类点可能把两个商品
     * 混在一起比较。A 必须把 `UNGROUPED` 显式标出来，不能混进普通待办。
     */
    val scope: String = "IN_GROUP",
    /**
     * 这条点从哪来（P82）。`MODEL` = 模型候选过校验；`RULE_ABSENT` = 规则发现整组四维全
     * ABSENT 补的缺席项：没有可引原文，`anchors` 为空，A 要显示「整组都没写」而不是「无依据」。
     */
    val source: String = "MODEL",
)

data class SummaryItem(
    val pointId: String,
    val title: String,
    val risk: String,
    val severity: Int,
    val suggestion: String? = null,
)

enum class SummaryState { EMPTY, READY }

data class SessionSummary(
    val sessionId: String,
    val state: SummaryState,
    val unconfirmedCount: Int, // 只数 status=PENDING
    val hasMore: Boolean,      // >10 条时 items 只放前 3 条
    val items: List<SummaryItem>,
    /** 当前会话的需求和授权，尚未设置时为 null。即使没有报价或确认点也可读取。 */
    val intent: Intent? = null,
)

/** TEXT 材料没有坐标：rect 为 null，A 只渲染正文。 */
data class AnchorImage(val imagePath: String, val rect: List<Double>?)

data class MaterialInfo(
    val materialId: String,
    val kind: String,        // IMAGE / TEXT / A11Y_TREE
    val pageKind: String?,   // PRODUCT / CHAT / PAYMENT / OTHER，未知为 null
    val capturedAt: Long,    // 毫秒
    val seq: Int,
    val state: String,       // STAGING / PROMOTED / DELETED
    /** 材料页标题（尽力而为，可能为空）。 */
    val title: String? = null,
    /** 所属商品组；null = 未归类。 */
    val groupKey: String? = null,
    /** B04：这份材料的内容是谁给的（USER_NOTE / OBSERVED / SHARED）。 */
    val provenance: String = "OBSERVED",
    /** Counts an image or a tree with a paired screenshot, never exposes a file path. */
    val hasImage: Boolean = kind == "IMAGE",
)

/** 一个商品组：商品目录的一行、横表的一列。 */
data class ProductGroup(
    val groupKey: String,
    val title: String,
    val materialCount: Int,
    val pendingCount: Int,
)

/** 横向对照一格的三态。`value == null` 本身说明不了任何事，必须靠这个字段区分。 */
enum class CellStatus {
    /** 命中原文，[GroupTableCell.value] 非空。 */
    PRESENT,

    /** 这组材料分析过，但这一维确实没写。 */
    ABSENT,

    /**
     * 这组材料一份可用的 points 都没有（还没跑模型），不能显示成「没写」。
     *
     * 这是 E03 的根因：改造前 `null` 同时表示「没写」和「未分析」，
     * 对照表把没跑过分析的商品显示成「—（没写）」，等于替对方断言「没写」。
     */
    UNANALYZED,
}

/**
 * 横向对照的一格。[status] 决定 A 怎么渲染：
 * PRESENT 显示值并可点回原文；ABSENT 显示「—（没写）」；UNANALYZED 显示「未分析」且不可点。
 */
data class GroupTableCell(
    val value: String?,
    val materialId: String?,
    val quote: String?,
    /**
     * 引用在原文里的位置 `[l, t, r, b]`（百分比，与 points 同基准）。
     *
     * E-01：这一格以前没有 box，A 侧只能 `Anchor(materialId, null, quote)`，
     * 证据页因此永远无坐标可画。TEXT 材料或模型没给坐标时为 null。
     */
    val box: List<Double>? = null,
    /** 默认 UNANALYZED 是保守方向：漏传时宁可说「未分析」，也不误报「没写」。 */
    val status: CellStatus = CellStatus.UNANALYZED,
)

data class GroupTableRow(val dim: String, val cells: List<GroupTableCell>)

/** 跨组对照：一列一个商品，列顺序与 [groupKeys] 一致。 */
data class GroupTable(
    val groupKeys: List<String>,
    val titles: List<String>,
    val rows: List<GroupTableRow>,
)

enum class JobState { QUEUED, RUNNING, DONE, FAILED }

/** 一份没被处理的材料：`reason` 是给人看的一行，`materialId` 用来回列表里标红。 */
data class JobSkip(val materialId: String, val reason: String)

/**
 * 任务状态。`skipped` / `truncated` 是给 A 的诚实出口：
 * 任务 DONE 只代表没失败，**不代表每份材料都分析到了**——A 要能区分「没问题」和「没分析到」。
 */
data class JobStatus(
    val jobId: String,
    val state: JobState,
    val error: String? = null, // FAILED 时给 code，A 只做兜底展示
    val skipped: List<JobSkip> = emptyList(),   // 没分析到的材料（图片没 OCR、还没出点等）；只放能认到材料号的行
    val truncated: List<String> = emptyList(),  // 读屏树被截断的材料 id：结论可能漏看
    /**
     * 本批次里字节已在索引里、没有新增的材料 id（C02）。
     *
     * `skipped` 是「没分析」，这里是「没重复入库」——两件事。A 用
     * `skipped` 之外再读这个字段，才能说清「本次新增 0 份，已存在 1 份」，
     * 也不会让用户把「图没丢，只是没新增」误读成「图没进来」。
     */
    val duplicates: List<String> = emptyList(),
    /**
     * 本次核对产生的**全局提示**，不属于任何一份材料。
     *
     * 例：「查证丢弃 1 条候选（2 处出处）」——校验器丢了一条找不到出处的结论。
     * 它说明本轮少了一点东西，但**不说明哪份材料没分析到**，所以不能和
     * `skipped` 混在一起：混在一起，页面就会把「1 条候选被丢弃」说成
     * 「有材料未完整分析」，而实际每份材料都分析完了（真机验收发现，P77）。
     */
    val notices: List<String> = emptyList(),
    /**
     * 有问题的**材料份数**（`skipped` 里材料号去重 + `truncated`），供 A 抬头显示
     * 「7 份材料，8 条原因」（审查 E06）。同一份材料可能有好几条原因，
     * A 不该把它显示成「7 份料都出事了」之外的第三种口径。
     */
    val problemMaterials: Int = 0,
    /** 问题**原因条数**：`skipped` 里能认出材料号的行 + `truncated`。全局信息行不计。 */
    val problemReasons: Int = 0,
    /**
     * 本轮分组的来源：`AI` / `RULE_FALLBACK` / `RULE_UNKNOWN` / `RULE_ONLY` / `NONE`。
     *
     * 来自本轮 PipelineReport；没跑过 pipeline（没有报告）时为 null。`RULE_FALLBACK` 表示模型
     * 归组失败、已使用本地规则：原文仍在，可稍后 [retryAnalysis]；若同时有模型错误，`error`
     * 会带 `E_MODEL_NETWORK` / `E_MODEL_TIMEOUT` / `E_MODEL_AUTH` / `E_MODEL_QUOTA`。
     */
    val groupingSource: String? = null,
)

data class SessionInfo(
    val sessionId: String,
    val title: String,
    val createdAt: Long,
    val endedAt: Long? = null,
    /** 会话里的商品数；0 = 还没分组。 */
    val groupCount: Int = 0,
    /** 仍未处理的确认点数，列表直接显示，免得每个会话再查一次。 */
    val pendingCount: Int = 0,
)
enum class AnalysisPhase { NO_MATERIALS, MODEL_REQUIRED, PROCESSING, INCOMPLETE, COMPLETE }
/**
 * 一轮核对的整体状态。
 *
 * 两个数不能混：
 * - [pendingCount] 是**待确认的确认点数**（界面上「N 件待确认」显示的那个数）；
 * - [needsAnalysisCount] 是**还没分析的材料数**，只用来决定 [phase] 要不要再跑一轮。
 * 以前只有一个字段，界面显示「0 待确认」而商品页有 1 条，用户以为没结果（P80 实测）。
 */
data class AnalysisStatus(val phase: AnalysisPhase, val materialCount: Int, val pendingCount: Int,
    val latestJob: JobStatus? = null, val ended: Boolean = false,
    val needsAnalysisCount: Int = 0)

interface EngineApi {

    // ---- 会话 ----

    /** 用户点「新建会话」才调；返回 session_id。不做自动建会话。 */
    fun createSession(title: String): EngineResult<String>

    fun listSessions(): EngineResult<List<SessionInfo>> = EngineResult.Ok(emptyList())
    fun endSession(sessionId: String): EngineResult<Unit> = EngineResult.Err("E_INVALID_ACTION", "不支持结束会话")

    /**
     * 删除交易（硬删）。会话连同材料原文、索引行、任务记录、视图与报告一起从本机清理，不可恢复；
     * 有处理中任务时拒绝（`E_JOB_BUSY`），会话不存在或已删除报 `E_SESSION_MISSING`。
     */
    fun deleteSession(sessionId: String): EngineResult<Unit> =
        EngineResult.Err("E_INVALID_ACTION", "不支持删除会话")
    fun getAnalysisStatus(sessionId: String): EngineResult<AnalysisStatus> =
        EngineResult.Ok(AnalysisStatus(AnalysisPhase.NO_MATERIALS, 0, 0))
    fun listJobs(sessionId: String): EngineResult<List<JobStatus>> = EngineResult.Ok(emptyList())

    /** 读屏是独立开关，默认关；每次进入会话都要显式打开（项目约定 §2.3）。 */
    fun setScreenRead(sessionId: String, enabled: Boolean): EngineResult<Unit>

    /** 会话已收材料，按 seq 升序。 */
    fun getMaterials(sessionId: String): EngineResult<List<MaterialInfo>>

    // ---- 商品组 ----

    /** 会话内的商品组，含材料数与待确认数（商品目录直接用）。 */
    fun listGroups(sessionId: String): EngineResult<List<ProductGroup>> = EngineResult.Ok(emptyList())

    /** 用户改归属：`groupKey` 为空 = 未归类；未知组报 `E_NOT_FOUND`。改过的归属重算不覆盖。 */
    fun setMaterialGroup(
        sessionId: String,
        materialIds: List<String>,
        groupKey: String?,
    ): EngineResult<List<ProductGroup>> =
        EngineResult.Err("E_INVALID_ACTION", "当前引擎不支持改归属")

    /**
     * 从已有组或未归类材料里新建一个独立商品组；组 key 由引擎分配，A 不要自行编造。
     *
     * `materialIds` 必须全部属于本会话（跨会话/无效材料报 `E_NOT_FOUND`，且不会部分写入）。
     * 父级组仍有材料时保留原组；全部迁走后原组记录仍在 `listGroups`（`materialCount=0`），
     * 但空组不能再确认报价、其旧 current 报价不再参与列表与差异对照（见 `listOffers/getDecision`）。
     * 同一材料集合（与顺序无关）已经在同一个 MANUAL 组时重复调用返回原组，不新建第二个。
     * 人工归属重算不覆盖；`setMaterialGroup`/本方法成功后，可用 [undoLastGroupChange] 撤销最近一步。
     * `title` 为空时取组内首份材料标题；最多 24 字。
     */
    fun createGroup(
        sessionId: String,
        materialIds: List<String>,
        title: String? = null,
    ): EngineResult<ProductGroup> =
        EngineResult.Err("E_INVALID_ACTION", "当前引擎不支持新建商品组")

    /**
     * 撤销最近一次人工建组/改归属：恢复材料原 groupKey 与 AUTO/MANUAL 来源，并移除本次新建的组。
     *
     * 撤销记录持久化，重启后仍可撤销；只保留最近一步，撤销本身不产生新记录；没有可撤销操作报
     * `E_NOT_FOUND`。报价/订单/履约记录不删除、不改写；空组的 current 报价由读取规则排除。
     */
    fun undoLastGroupChange(sessionId: String): EngineResult<List<ProductGroup>> =
        EngineResult.Err("E_INVALID_ACTION", "当前引擎不支持撤销商品组修改")

    /** 跨组对照表：一列一个商品，缺项 `value` 为 null，不排序、不标红。 */
    fun getGroupTable(sessionId: String): EngineResult<GroupTable> =
        EngineResult.Err("E_INVALID_ACTION", "当前引擎不支持跨组对照")

    /**
     * 改组名：`title` 去空白后 1–24 字，超长截断；未知组报 `E_NOT_FOUND`。
     *
     * 改过的组标成 MANUAL，分组器重算时不会覆盖；未归类（`UNGROUPED`）不能改名。
     */
    fun renameGroup(sessionId: String, groupKey: String, title: String): EngineResult<List<ProductGroup>> =
        EngineResult.Err("E_INVALID_ACTION", "当前引擎不支持改组名")

    // ---- 读 ----

    fun getSessionSummary(sessionId: String): EngineResult<SessionSummary>

    fun getPointDetail(pointId: String): EngineResult<ConfirmPoint>
    fun getPointDetail(sessionId: String, pointId: String): EngineResult<ConfirmPoint> = getPointDetail(pointId)

    /**
     * 本会话的**全部**确认点，按 severity 降序、同 severity 按生成顺序。
     * 给 A 的「查看全部」用：`getSessionSummary` 在 >10 条时只放 3 条，这里不折叠、不分页。
     */
    fun listPoints(sessionId: String): EngineResult<List<ConfirmPoint>>

    /** 本轮的降级线索（L 类）；与 [listPoints] 分开，A 必须单独呈现，不能混进待办。 */
    fun listUnverifiedLeads(sessionId: String): EngineResult<List<UnverifiedLead>>

    /**
     * 提示层：会话级关注维度 + 每个商品的逐项展开。`groupKey` 为空时返回整份。
     *
     * 还没生成过（没配模型 / 模型失败）时返回空 [Precaution]（`groups` 与 `sessionDimensions` 都为空），
     * A 据此显示「尚未生成」，不报错——提示层不阻塞主流程（2026-12-13 定）。
     */
    fun listPrecautions(sessionId: String, groupKey: String? = null): EngineResult<Precaution> =
        EngineResult.Ok(Precaution(sessionId = sessionId, sessionDimensions = emptyList(), groups = emptyList()))

    /**
     * 写入用户用途（最多 100 字 / 5 个标签）；只改输入，不触发生成。
     *
     * 默认实现报「不支持」：错误码表里没有 `E_UNSUPPORTED`，用 `E_INVALID_ACTION`（同一语义：
     * 当前引擎没法执行这个动作）。真正实现了提示层的引擎会覆盖它。
     */
    fun setUseCase(sessionId: String, raw: String, tags: List<String> = emptyList()): EngineResult<PrecautionUseCase> =
        EngineResult.Err("E_INVALID_ACTION", "当前引擎不支持用途输入")

    /**
     * 材料全文。只有 `TEXT` / `A11Y_TREE` 能取（文本或节点树原文），`IMAGE` 报 `E_NO_TEXT`
     * —— 图片的字来自 OCR，要原文用 [getAnchorImage] 看截图。
     */
    fun getMaterialText(materialId: String): EngineResult<String>

    /** box 为 null 时返回整张图（TEXT 材料直接报 E_NO_IMAGE）。 */
    fun getAnchorImage(materialId: String, box: List<Double>?): EngineResult<AnchorImage>

    /**
     * 逐行识别结果 + 位置（审查 A05）。
     *
     * 与 [getMaterialText] 的分工：那里给「全文」，图片一律 `E_NO_TEXT`；这里给「一行字 + 它在图上哪」，
     * A 才能做「点这段字、高亮那块区域」。没分析过的材料回 `E_NOT_FOUND`（提示「先核对一次」），
     * **不现场重跑 OCR**——同一张图两次识别会漂，标出来的框和用户看到的字就对不上。
     */
    fun getMaterialLines(materialId: String): EngineResult<MaterialLines> =
        EngineResult.Err("E_NOT_FOUND", "请先核对材料")

    // ---- 写 ----

    /**
     * A 唯一能写的地方：送料。
     * 立刻返回 jobId，解析进度用 [getJobStatus] 轮询；D 内部仍生成 CaptureBundle（接口①）。
     */
    suspend fun submitMaterials(sessionId: String, items: List<SubmitItem>): EngineResult<String>

    /** 从 [PRODUCT_CAPTURE_HANDOFF] 收一份 C 的 CaptureBundle，返回已归组的材料号。 */
    suspend fun saveProductCapture(sessionId: String, groupKey: String, bundleName: String): EngineResult<String> =
        EngineResult.Err("E_INVALID_ACTION", "当前引擎不支持商品页抓屏")

    /** Analyze already-imported CaptureBundles, preserving original source and coordinates. */
    suspend fun analyzeCapturedMaterials(sessionId: String): EngineResult<String> =
        EngineResult.Err("E_INVALID_ACTION", "当前引擎不支持采集分析")

    suspend fun retryAnalysis(sessionId: String): EngineResult<String> = analyzeCapturedMaterials(sessionId)

    /** 用户对确认点的动作（确认 / 跳过 / 误报 / 补充）。A 只传动作，不传内容结论。 */
    fun recordAction(pointId: String, action: String): EngineResult<ConfirmPoint>
    fun recordAction(sessionId: String, pointId: String, action: String): EngineResult<ConfirmPoint> = recordAction(pointId, action)

    // ---- 省赛：购买旅程（M1—M5；旧实现默认显式“不支持”，不返回空结果伪装成功） ----

    /** 保存本次用途、预算、必需条件和是否使用个人历史。只属于本会话，不生成长期偏好。 */
    fun saveIntent(sessionId: String, draft: IntentDraft): EngineResult<Intent> =
        EngineResult.Err("E_INVALID_ACTION", "当前引擎不支持省赛需求接口")

    /**
     * 确认某个商品组的所选档位，生成或复用报价版本。
     *
     * 缺 selectedSpec 报 `E_OFFER_TIER_REQUIRED`；选择内容没变返回原版本，变了生成下一个 version。
     * 每个 source quote 必须是本会话材料原文的严格子串，核不到报 `E_QUOTE_MISS`。
     */
    fun confirmOffer(sessionId: String, groupKey: String, draft: OfferDraft): EngineResult<Offer> =
        EngineResult.Err("E_INVALID_ACTION", "当前引擎不支持省赛报价接口")

    /** 列出该会话每个 offerId 的当前版本（按 groupKey、offerId 排）。 */
    fun listOffers(sessionId: String): EngineResult<List<Offer>> =
        EngineResult.Err("E_INVALID_ACTION", "当前引擎不支持省赛报价接口")

    /**
     * 当前所选报价（以及可选的本人历史订单行）的决策提醒。
     *
     * 排序：本次硬条件冲突 → 已授权偏好 → 关键差异 → 通用缺项；不截断，hasMore 表示超过默认三条。
     * 收不到 offerId 时用该会话最近修改的 current 报价；没有报价报 `E_OFFER_TIER_REQUIRED`。
     * `purchaseId` 为空也可以调用；有则顺带给出该订单的 comparePaid 结果或拒算原因。
     */
    fun getDecision(
        sessionId: String,
        offerId: String? = null,
        offerVersion: Int? = null,
        purchaseId: String? = null,
    ): EngineResult<Decision> =
        EngineResult.Err("E_INVALID_ACTION", "当前引擎不支持省赛决策接口")

    /**
     * 只拿本人授权的历史实付与本次应付做同口径对照；不涉及市场行情、排名或砍价目标。
     * `purchaseId` 为空时，在本机历史订单里自动挑最近一条同 comparisonKey 的订单。
     * 已结清退款按净实付（`paidMinor − 已结清退款额`）计算；全额退款（净实付 ≤0）拒算。
     */
    fun comparePaid(
        sessionId: String,
        offerId: String,
        offerVersion: Int,
        purchaseId: String? = null,
    ): EngineResult<PriceComparison> =
        EngineResult.Err("E_INVALID_ACTION", "当前引擎不支持省赛价格对照接口")

    /** 用户明确确认实际付款后保存订单；必须引用当前报价版本。相同 requestId 重试返回原 ID。 */
    fun savePurchase(sessionId: String, draft: PurchaseDraft): EngineResult<Purchase> =
        EngineResult.Err("E_INVALID_ACTION", "当前引擎不支持省赛订单接口")

    /**
     * 无会话补录历史旧单（M4）：没有来源会话、报价版本或原文，只保存用户自述的购买快照。
     *
     * 写入同一份 `journey/state.json` 的 `purchases`（`manual=true`、`sessionId=""`、`sourceAvailable=false`），
     * 拿到 `Purchase.purchaseId`；可以像普通订单一样 [getPurchase]、[appendOutcome]、[deletePurchase]，
     * 也参与 [comparePaid] 的同口径历史比价与 [getDecision] 的历史提示。相同 `requestId` 且内容相同
     * 重试返回原单，同 ID 改内容报 `E_INVALID_ACTION`。没有可校验的原文，`evidence` 为空。
     */
    fun recordManualPurchase(draft: ManualPurchaseDraft): EngineResult<Purchase> =
        EngineResult.Err("E_INVALID_ACTION", "当前引擎不支持无会话补录旧单")

    /** 列出全部购买历史（`sessionId` 为空）或某个会话的购买历史。 */
    fun listPurchases(sessionId: String? = null): EngineResult<List<Purchase>> =
        EngineResult.Err("E_INVALID_ACTION", "当前引擎不支持省赛订单接口")

    fun getPurchase(purchaseId: String): EngineResult<Purchase> =
        EngineResult.Err("E_INVALID_ACTION", "当前引擎不支持省赛订单接口")

    /** 追加一条交付核对 / 补交付 / 退款备注事件，原事件与订单快照都保留。 */
    fun appendOutcome(purchaseId: String, draft: OutcomeDraft): EngineResult<OutcomeEvent> =
        EngineResult.Err("E_INVALID_ACTION", "当前引擎不支持省赛履约接口")

    /** 按时间顺序列出某个订单的履约事件。 */
    fun listOutcomes(purchaseId: String): EngineResult<List<OutcomeEvent>> =
        EngineResult.Err("E_INVALID_ACTION", "当前引擎不支持省赛履约接口")

    /** 删除订单，并同步清除它的事件和派生偏好；关联的原会话不删。 */
    fun deletePurchase(purchaseId: String): EngineResult<Unit> =
        EngineResult.Err("E_INVALID_ACTION", "当前引擎不支持省赛订单接口")

    /** 列出本机偏好；默认只给生效中的，includeRevoked=true 可查看已撤销记录。 */
    fun listPreferences(includeRevoked: Boolean = false): EngineResult<List<Preference>> =
        EngineResult.Err("E_INVALID_ACTION", "当前引擎不支持省赛偏好接口")

    /**
     * 保存用户明确授权的长期条件。authorized=false 不落盘；没有来源事件或没有授权都会报错。
     *
     * `sessionId` 可为空串（无会话补录旧单）或原会话已删除；只要 `draft.sourcePurchaseId` /
     * `sourceOutcomeId` 能指回现存来源，仍可保存并从下一次 `getDecision` 生效。
     */
    fun savePreference(sessionId: String, draft: PreferenceDraft): EngineResult<Preference> =
        EngineResult.Err("E_INVALID_ACTION", "当前引擎不支持省赛偏好接口")

    /** 撤销偏好：只改 active=false / revokedAt，不改原事实；撤销后 getDecision 重算提醒。 */
    fun revokePreference(preferenceId: String): EngineResult<Preference> =
        EngineResult.Err("E_INVALID_ACTION", "当前引擎不支持省赛偏好接口")

    // ---- v4.0：会话式多模态整理、端侧 RAG 与异步公开规格补查 ----

    /** 当前已配置模型名称（仅用于前端展示，不含密钥）；未配置返回 null。 */
    fun currentModelName(): String? = null

    /** 将本轮材料一次性送入多模态模型并结合端侧 RAG 历史生成白名单结构化卡片。 */
    suspend fun generateChatCards(
        sessionId: String,
        materialIds: List<String> = emptyList(),
        buyerTarget: String = BuyerTarget.SELF,
    ): EngineResult<ChatReply> =
        EngineResult.Err("E_INVALID_ACTION", "当前引擎不支持会话卡片生成")

    /** 基于端侧本地 RAG 库的全局跨会话问答（支持按购买对象隔离与离线降级）。 */
    suspend fun askGlobalChat(
        question: String,
        previousQuestion: String = "",
        online: Boolean = true,
        buyerTarget: String = BuyerTarget.SELF,
    ): EngineResult<GlobalChatAnswer> =
        EngineResult.Err("E_INVALID_ACTION", "当前引擎不支持全局对话检索")

    /** 读取持久化的全局聊天记录（重启后保留）。 */
    fun listGlobalChatHistory(): EngineResult<List<GlobalChatTurn>> =
        EngineResult.Ok(emptyList())

    /** 清空全局聊天记录（不删除原材料与 RAG 记忆）。 */
    fun clearGlobalChatHistory(): EngineResult<Unit> =
        EngineResult.Ok(Unit)

    /** 列出端侧本地 RAG 知识库条目，供用户查看来源与管理授权。 */
    fun listRagChunks(
        buyerTarget: String? = null,
        includeRevoked: Boolean = true,
    ): EngineResult<List<RagChunkRecord>> =
        EngineResult.Ok(emptyList())

    /** 启用或撤销某条 RAG 记忆的召回授权（撤销后立即可见、不再召回）。 */
    fun setRagChunkAuthorized(chunkId: String, authorized: Boolean): EngineResult<RagChunkRecord> =
        EngineResult.Err("E_INVALID_ACTION", "当前引擎不支持管理 RAG 记忆")

    /** 删除单条 RAG 记忆条目。 */
    fun deleteRagChunk(chunkId: String): EngineResult<Unit> =
        EngineResult.Err("E_INVALID_ACTION", "当前引擎不支持删除 RAG 记忆")

    /** 异步联网补齐缺失的 A 类公开客观参数（自动过滤 B 类商家承诺并写入独立只读缓存）。 */
    suspend fun lookupMissingSpecs(
        sessionId: String,
        requests: List<WebSpecLookupRequest>,
    ): EngineResult<List<SpecPatchEvent>> =
        EngineResult.Ok(emptyList())

    /** 通用端云语音转写（输入标准 WAV 音频字节，返回中文文字；不依赖具体手机厂商语音服务）。 */
    suspend fun transcribeAudio(wavBytes: ByteArray): EngineResult<String> =
        EngineResult.Err("E_INVALID_ACTION", "当前引擎不支持语音转写")

    /** 读取某个购物计划专属聊天会话的多轮「AI 问、用户答」持久化消息流。 */
    fun listSessionChatHistory(sessionId: String): EngineResult<List<SessionChatMessage>> =
        EngineResult.Ok(emptyList())

    /** 在专属聊天会话内继续多轮对话：AI 追问缺失条件、自动更新本会话 Intent 需求摘要，绝不新建第二个会话。 */
    suspend fun sendSessionChat(
        sessionId: String,
        userMessage: String,
        buyerTarget: String = BuyerTarget.SELF,
    ): EngineResult<SessionChatReply> =
        EngineResult.Err("E_INVALID_ACTION", "当前引擎不支持单会话多轮对话")

    // ---- job ----

    fun getJobStatus(jobId: String): EngineResult<JobStatus>
}

/** 端侧隐私与性能只读遥测扩展接口（独立于冻结的 [EngineApi] 方法集，不破坏契约）。 */
interface LocalTelemetryApi {
    /** 获取端侧隐私脱敏与性能实时透明快照（全部来自本机真实统计，不含任何云端数据）。 */
    fun getLocalTelemetry(): EngineResult<LocalTelemetrySnapshot>

    /** 使用本机真实 Redactor 规则预览出站脱敏效果（纯本机只读运算）。 */
    fun previewOutboundMask(sample: String): EngineResult<String>
}

/**
 * AI 结构化商品参数与待问提纯扩展接口（独立于冻结的 [EngineApi] 方法集，不破坏契约）。
 *
 * 原则：不依赖端侧正则硬抠参数，统一将本会话脱敏清洗后的材料与用户需求一次性交给 AI 提取，
 * 端侧仅做真实 `material_id` 引用校验与指纹缓存（材料未变时 0ms 秒开）。
 */
interface StructuredCompareApi {
    /** 0ms 读取本机缓存的 AI 结构化对比快照（不调模型）；若当前会话新增材料则标记 stale=true。 */
    fun getStructuredCompare(sessionId: String): EngineResult<StructuredCompareSnapshot?>

    /** 将本会话有效材料与需求声明一次性交给 AI，提取标准机型、干净参数值、待问清单及真实材料引用。 */
    suspend fun extractStructuredCompare(
        sessionId: String,
        forceRefresh: Boolean = false,
    ): EngineResult<StructuredCompareSnapshot>
}

/** AI 结构化提纯后的整场会话商品对比快照（支持增量合并追踪已处理材料 ID）。 */
data class StructuredCompareSnapshot(
    val sessionId: String,
    val materialFingerprint: String,
    val totalMaterials: Int = 0,
    val ignoredNoiseCount: Int = 0,
    val dimensions: List<String> = emptyList(),
    val products: List<AiComparedProduct> = emptyList(),
    val askQuestions: List<AiAskQuestion> = emptyList(),
    val summaryNote: String = "",
    val generatedAt: Long = 0L,
    val stale: Boolean = false,
    val processedMaterialIds: List<String> = emptyList(),
)

/** AI 归并去噪后的单个标准候选商品及其干净结构化参数。 */
data class AiComparedProduct(
    val productId: String,
    val name: String,
    val priceYuan: Double? = null,
    val priceLabel: String? = null,
    val priceMaterialId: String? = null,
    val priceQuote: String? = null,
    val priceBox: List<Double>? = null,
    val unitBasisQty: Double? = null,
    val unitBasisUnit: String? = null,
    val specs: Map<String, AiSpecEntry> = emptyMap(),
    val materialIds: List<String> = emptyList(),
)

/** 单个结构化参数条目，严格绑定本会话真实 `materialId` 或带出处的联网公开规格。
 *  `status` 取值：`"CAPTURED"`（明确可溯源）/ `"AMBIGUOUS"`（表述偏泛待核实）/ `"MISSING"`（未提及）。 */
data class AiSpecEntry(
    val value: String? = null,
    val status: String = "MISSING",
    val materialId: String? = null,
    val quote: String? = null,
    val box: List<Double>? = null,
    val sourceUrl: String? = null,
    val sourceTitle: String? = null,
    val riskNote: String? = null,
)

/** AI 合并去重生成的待向商家核实问题。 */
data class AiAskQuestion(
    val productName: String = "",
    val question: String,
    val why: String = "",
    val materialId: String? = null,
)

/** 端侧隐私脱敏与性能实时透明快照（全部为真实本机统计，不伪造指标）。 */
data class LocalTelemetrySnapshot(
    val maskedFieldCount: Int = 0,
    val maskedMaterialCount: Int = 0,
    val ragAuthorizedCount: Int = 0,
    val blockedNoiseCount: Int = 0,
    val lastRagSearchMs: Double = 0.0,
    val avgRagSearchMs: Double = 0.0,
    val localDbSizeKb: Long = 0L,
    val cloudUploadedImages: Int = 0,
    val maskSampleIsReal: Boolean = false,
    val maskSampleRaw: String = "",
    val maskSampleMasked: String = "",
)
