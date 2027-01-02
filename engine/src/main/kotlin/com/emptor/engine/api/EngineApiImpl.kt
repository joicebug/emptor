package com.emptor.engine.api

import com.emptor.engine.analyze.PointsDoc
import com.emptor.engine.group.CrossGroupTable
import com.emptor.engine.group.GroupEditJournal
import com.emptor.engine.group.GroupEditService
import com.emptor.engine.group.GroupRecord
import com.emptor.engine.group.GroupStore
import com.emptor.engine.journey.JourneyService
import com.emptor.engine.store.EngineFailure
import com.emptor.engine.store.ErrorCode
import com.emptor.engine.store.Job
import com.emptor.engine.store.JobStore
import com.emptor.engine.store.Material
import com.emptor.engine.store.MaterialStore
import com.emptor.engine.store.SessionStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * 把 A 手上那个 `content://` / `file://` 读成字节。
 *
 * 引擎不碰 `ContentResolver`——那要 `Context`，是 `:app` 的事。:app 侧实现大约三行：
 * ```kotlin
 * UriReader { uri -> context.contentResolver.openInputStream(Uri.parse(uri))?.use { it.readBytes() } }
 * ```
 * 读不到（权限被撤、文件被删）返回 null，不要抛异常。
 */
fun interface UriReader {
    fun read(uri: String): ByteArray?
}

/**
 * 接口④ 的实现。到 2026-11-12 为止真正能用的只有「会话 + 送料 + 材料列表 + 任务」这一段；
 * 确认点相关的四个方法还在等 ②–⑤，探索期**显式报错**，不返回假数据。
 *
 * @param rootDir 引擎自己的私有目录，通常给 `context.filesDir/engine`。结构：
 *   `index.json`（材料）/ `sessions.json` / `jobs.json` / `materials/<session_id>/…`
 * @param uriReader 见 [UriReader]。
 * @param scope 送料任务的执行域；:app 传应用级 scope，传 viewModelScope 会在旋转屏幕时把任务杀掉。
 */
class EngineApiImpl(
    private val rootDir: File,
    private val uriReader: UriReader,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    /**
     * ⑤ 的确认点服务。给 null 时四个确认点方法退回「还没生成」的显式报错，
     * 让 :app 在没有模型配置的机器上也能把前半段跑起来（`local.properties` 没有 key 时就是这样）。
     */
    private val compare: com.emptor.engine.compare.CompareService? = null,
    /**
     * 六步链。给了就在落盘之后接着跑 ②③④⑤；给 null 时 [getJobStatus] 的 `DONE`
     * 只代表「材料全部入库」（2026-11-12 之前的旧口径）。
     */
    private val pipeline: com.emptor.engine.pipeline.Pipeline? = null,
    private val runtimePipeline: (() -> com.emptor.engine.pipeline.Pipeline?)? = null,
    /** 提示层（Precaution）：材料之外还该看什么。null 时 [listPrecautions] 返回空、[setUseCase] 报未启用。 */
    private val precaution: com.emptor.engine.precaution.PrecautionService? = null,
    /**
     * 延迟取提示层实例：生产注入里它随运行时模型配置创建（第一个人工分析任务），
     * 构造本类时可能还没创建。与 [runtimePipeline] 同一个模式。
     */
    private val precautionProvider: (() -> com.emptor.engine.precaution.PrecautionService?)? = null,
    private val modelConfigured: (() -> Boolean)? = null,
    materialStore: MaterialStore? = null,
    private val chatClientProvider: (() -> com.emptor.engine.analyze.ModelClient?)? = null,
    private val chatPrompts: com.emptor.engine.analyze.PromptRepository? = null,
    private val chatFetcher: com.emptor.engine.outbound.PageFetcher? = null,
    private val modelNameProvider: (() -> String?)? = null,
    private val chatAllowRawImages: Boolean = true,
    private val chatMaskingEnabled: Boolean = false,
) : EngineApi, LocalTelemetryApi, StructuredCompareApi {

    private val sessions = SessionStore(rootDir)
    private val materials = materialStore ?: MaterialStore(rootDir, sessions::exists)
    private val jobs = JobStore(rootDir)

    /** 商品组表：`materials/<session>/groups.json`。 */
    private val groups = GroupStore(rootDir)

    private val groupTable = CrossGroupTable(materials, groups, ::loadPoints)
    private val groupEditor = GroupEditService(materials, groups, GroupEditJournal(rootDir))

    /** 省赛 M1—M5：需求、报价、订单、履约与偏好，落 `journey/state.json`。 */
    private val journey by lazy {
        JourneyService(rootDir, materials, groups, { precautionService()?.load(it) })
    }

    /** v4.0 会话式多模态整理、端侧 RAG 与异步公开参数补查编排器。 */
    private val chatOrchestrator: com.emptor.engine.chat.ChatOrchestrator by lazy {
        com.emptor.engine.chat.ChatOrchestrator(
            rootDir = rootDir,
            sessions = sessions,
            materials = materials,
            clientProvider = { chatClientProvider?.invoke() },
            prompts = chatPrompts,
            fetcher = chatFetcher,
            allowRawImages = chatAllowRawImages,
            maskingEnabled = chatMaskingEnabled,
            materialTextOf = { id -> (getMaterialText(id) as? EngineResult.Ok)?.data },
            materialLinesOf = { id -> (getMaterialLines(id) as? EngineResult.Ok)?.data },
            prepareLocalView = { material ->
                sessionLocks.computeIfAbsent(material.sessionId) { Mutex() }.withLock {
                    if (sessions.exists(material.sessionId) &&
                        materials.material(material.materialId)?.state?.let { it != MaterialStore.STATE_DELETED } == true &&
                        getMaterialLines(material.materialId) !is EngineResult.Ok
                    ) pipeline?.prepareLocalView(material)
                }
            },
            intentOf = journey::getSessionIntent,
            saveIntentOf = journey::saveChatIntent,
            offersOf = { sid -> (listOffers(sid) as? EngineResult.Ok)?.data.orEmpty() },
            purchasesOf = { sid -> (listPurchases(sid) as? EngineResult.Ok)?.data.orEmpty() },
            outcomesOf = { pid -> (listOutcomes(pid) as? EngineResult.Ok)?.data.orEmpty() },
            preferencesOf = { inc -> (listPreferences(inc) as? EngineResult.Ok)?.data.orEmpty() },
            pointsOf = { sid -> (listPoints(sid) as? EngineResult.Ok)?.data.orEmpty() },
            structuredCompareOf = { sid -> structuredExtractor.loadCached(sid) },
        )
    }

    /** 极简 AI 结构化商品参数与待问提纯器（替代前端正则硬抠与旧双轨规则）。 */
    private val structuredExtractor: com.emptor.engine.chat.AiStructuredExtractor by lazy {
        com.emptor.engine.chat.AiStructuredExtractor(
            rootDir = rootDir,
            sessions = sessions,
            materials = materials,
            clientProvider = { chatClientProvider?.invoke() },
            maskingEnabled = chatMaskingEnabled,
            materialTextOf = { id -> (getMaterialText(id) as? EngineResult.Ok)?.data },
            materialLinesOf = { id -> (getMaterialLines(id) as? EngineResult.Ok)?.data },
            prepareLocalView = { material ->
                sessionLocks.computeIfAbsent(material.sessionId) { Mutex() }.withLock {
                    if (sessions.exists(material.sessionId) &&
                        materials.material(material.materialId)?.state?.let { it != MaterialStore.STATE_DELETED } == true &&
                        getMaterialLines(material.materialId) !is EngineResult.Ok
                    ) pipeline?.prepareLocalView(material)
                }
            },
            intentOf = journey::getSessionIntent,
            ragStoreProvider = { chatOrchestrator.ragStore },
            buyerTargetOf = { sid ->
                val intent = journey.getSessionIntent(sid)
                if (intent?.usePersonalHistory == false) BuyerTarget.OTHER else BuyerTarget.SELF
            },
        )
    }

    /** 出站是遮过的，A 要看原文：引用在归 A 的那一层回填（P35）。 */
    private val restorer = com.emptor.engine.privacy.QuoteRestorer(rootDir)

    /** ⑤ 的落盘结构 → 给 A 的接口结构；`quote` 顺带从「遮过的」换回原文。 */
    private fun com.emptor.engine.compare.ConfirmedPoint.toApi(): ConfirmPoint = ConfirmPoint(
        pointId = pointId,
        sessionId = sessionId,
        title = title,
        dim = dim,
        risk = risk,
        severity = severity,
        suggestion = suggestion,
        status = status,
        anchors = anchors.map {
            Anchor(
                materialId = it.materialId,
                box = it.box,
                quote = restorer.restore(sessionId, it.materialId, it.quote),
            )
        },
        groupKey = groupKey,
        scope = scope,
    )

    /**
     * 一个会话一把锁：同一会话的材料必须按次序入库（seq、去重、索引都是会话内的），
     * 不同会话互不阻塞。用 [java.util.concurrent.ConcurrentHashMap] 而不是全局 synchronized，
     * 就是为了不让甲会话等乙会话的模型调用。
     */
    private val sessionLocks = ConcurrentHashMap<String, Mutex>()

    init {
        // 上次进程被杀时还挂着的任务，这次启动统一判死，不让 A 一直转圈
        jobs.recoverInterrupted()
    }

    // ---- 会话 ----

    override fun createSession(title: String): EngineResult<String> = guard {
        sessions.create(title).sessionId
    }

    override fun listSessions(): EngineResult<List<SessionInfo>> = guard {
        sessions.all().asReversed().map { session ->
            val rows = materials.bySession(session.sessionId)
            SessionInfo(
                sessionId = session.sessionId,
                title = session.title,
                createdAt = session.createdAt,
                endedAt = session.endedAt,
                groupCount = rows.mapNotNull { it.productKey }.distinct().size,
                pendingCount = pendingCountOf(session.sessionId),
            )
        }
    }

    @Synchronized
    override fun endSession(sessionId: String): EngineResult<Unit> = guard {
        requireSession(sessionId)
        if (jobs.hasActive(sessionId)) throw EngineFailure(ErrorCode.JOB_BUSY, "请等待处理任务完成")
        sessions.end(sessionId)
    }

    @Synchronized
    override fun deleteSession(sessionId: String): EngineResult<Unit> = guard {
        requireSession(sessionId)
        if (jobs.hasActive(sessionId)) throw EngineFailure(ErrorCode.JOB_BUSY, "请等待处理任务完成")
        // 省赛快照先写：失败时材料、会话和其它索引还原样在，重试即可，不留下悬空引用。
        // 成功后再删既有材料/索引；已购订单的过期出处与依赖它们的偏好由 onSessionDeleted 清掉。
        journey.onSessionDeleted(sessionId)
        chatOrchestrator.onSessionDeleted(sessionId)
        jobs.deleteSession(sessionId)
        materials.deleteSession(sessionId)
        deleteSessionArtifacts(sessionId)
        sessions.delete(sessionId)
        Unit
    }

    override fun listJobs(sessionId: String): EngineResult<List<JobStatus>> = guard {
        requireSession(sessionId)
        jobs.forSession(sessionId).asReversed().map { it.toStatus() }
    }

    override fun getAnalysisStatus(sessionId: String): EngineResult<AnalysisStatus> = guard {
        requireSession(sessionId)
        val scan = materials.ingestPending(sessionId)
        val rows = materials.bySession(sessionId)
        // 「待分析材料数」和「待确认点数」是两件事：前者决定 phase（还要不要跑一轮），
        // 后者是界面上的「N 件待确认」。以前把前者塞进 AnalysisStatus.pendingCount，
        // 导致会话页显示「0 待确认」而商品页却有 1 条，用户以为没结果（P80 实测）。
        val needingAnalysis = rows.count { needsAnalysis(it) }
        val pendingPoints = compare?.points(sessionId)?.count { it.status == "PENDING" } ?: 0
        val latest = jobs.forSession(sessionId).lastOrNull()?.toStatus()
        val phase = when {
            jobs.hasActive(sessionId) -> AnalysisPhase.PROCESSING
            scan.failed.isNotEmpty() || latest?.state == JobState.FAILED -> AnalysisPhase.INCOMPLETE
            rows.isEmpty() -> AnalysisPhase.NO_MATERIALS
            modelConfigured?.invoke() == false -> AnalysisPhase.MODEL_REQUIRED
            needingAnalysis > 0 ||
                latest?.skipped?.isNotEmpty() == true || latest?.truncated?.isNotEmpty() == true ||
                latest == null -> AnalysisPhase.INCOMPLETE
            else -> AnalysisPhase.COMPLETE
        }
        AnalysisStatus(phase, rows.size, pendingPoints, latest, sessions.get(sessionId)?.endedAt != null, needingAnalysis)
    }

    private fun needsAnalysis(material: Material): Boolean =
        material.state == "STAGING" || (runtimePipeline != null &&
            !File(File(rootDir, material.rawPath).parentFile, "${material.materialId}.points.json").isFile)

    override fun setScreenRead(sessionId: String, enabled: Boolean): EngineResult<Unit> = guard {
        sessions.setScreenRead(sessionId, enabled)
        Unit
    }

    override fun getMaterials(sessionId: String): EngineResult<List<MaterialInfo>> = guard {
        requireSession(sessionId)
        // A 每次拉清单时顺手把 C 刚写进私有根的 bundle 收进来，这样采集与前端不需要互相通知
        materials.ingestPending(sessionId)
        materials.bySession(sessionId).map {
            MaterialInfo(
                materialId = it.materialId,
                kind = it.sourceKind,
                pageKind = it.pageKind,
                capturedAt = it.capturedAt,
                seq = it.seq,
                state = it.state,
                title = materials.titleOf(it),
                groupKey = it.productKey,
                provenance = it.provenance,
                hasImage = com.emptor.engine.analyze.ImagePrep.hasImage(it),
            )
        }
    }

    // ---- 商品组 ----

    override fun listGroups(sessionId: String): EngineResult<List<ProductGroup>> = guard {
        requireSession(sessionId)
        listGroupsOf(sessionId)
    }

    @Synchronized
    override fun setMaterialGroup(
        sessionId: String,
        materialIds: List<String>,
        groupKey: String?,
    ): EngineResult<List<ProductGroup>> = guard {
        requireSession(sessionId)
        if (materialIds.isEmpty()) return@guard listGroupsOf(sessionId)
        groupEditor.moveMaterials(sessionId, materialIds, groupKey)
        listGroupsOf(sessionId)
    }

    @Synchronized
    override fun createGroup(
        sessionId: String,
        materialIds: List<String>,
        title: String?,
    ): EngineResult<ProductGroup> = guard {
        requireSession(sessionId)
        val outcome = groupEditor.createGroup(sessionId, materialIds, title)
        val key = outcome.groupKey ?: throw EngineFailure(ErrorCode.NOT_FOUND, "新建商品组失败")
        listGroupsOf(sessionId).firstOrNull { it.groupKey == key }
            ?: throw EngineFailure(ErrorCode.NOT_FOUND, "新建商品组不存在：$key")
    }

    @Synchronized
    override fun undoLastGroupChange(sessionId: String): EngineResult<List<ProductGroup>> = guard {
        requireSession(sessionId)
        groupEditor.undoLastGroupChange(sessionId)
        listGroupsOf(sessionId)
    }

    override fun getGroupTable(sessionId: String): EngineResult<GroupTable> = guard {
        requireSession(sessionId)
        groupTable.build(sessionId)
    }

    /** 提示层的取用：构造注入优先，其次运行时 provider（两者指向同一实例）。 */
    private fun precautionService(): com.emptor.engine.precaution.PrecautionService? =
        precaution ?: precautionProvider?.invoke()

    override fun listPrecautions(
        sessionId: String,
        groupKey: String?,
    ): EngineResult<Precaution> = guard {
        requireSession(sessionId)
        val loaded = precautionService()?.load(sessionId)
            ?: return@guard Precaution(
                sessionId = sessionId,
                sessionDimensions = emptyList(),
                groups = emptyList(),
            )
        if (groupKey.isNullOrBlank()) loaded
        else loaded.copy(groups = loaded.groups.filter { it.groupKey == groupKey })
    }

    override fun setUseCase(
        sessionId: String,
        raw: String,
        tags: List<String>,
    ): EngineResult<PrecautionUseCase> = guard {
        requireSession(sessionId)
        val service = precautionService()
            ?: throw EngineFailure(ErrorCode.INVALID_ACTION, "提示层未启用")
        service.setUseCase(sessionId, raw, tags)
    }

    override fun renameGroup(
        sessionId: String,
        groupKey: String,
        title: String,
    ): EngineResult<List<ProductGroup>> = guard {
        requireSession(sessionId)
        val name = title.trim().replace(Regex("\\s+"), " ").take(24)
        if (name.isEmpty()) throw EngineFailure(ErrorCode.INVALID_ACTION, "组名不能为空")
        if (groupKey == GroupStore.UNGROUPED) {
            throw EngineFailure(ErrorCode.INVALID_ACTION, "未归类不支持改名")
        }
        val all = groups.load(sessionId)
        if (all.none { it.groupKey == groupKey }) {
            throw EngineFailure(ErrorCode.NOT_FOUND, "商品组不存在：$groupKey")
        }
        groups.save(
            sessionId,
            all.map {
                if (it.groupKey == groupKey) {
                    it.copy(title = name, source = GroupRecord.SOURCE_MANUAL)
                } else {
                    it
                }
            },
        )
        listGroupsOf(sessionId)
    }

    /** 组表 + 统计；组名以 groups.json 为准，材料改动产生的新组没有组表时用首份材料标题补。 */
    private fun listGroupsOf(sessionId: String): List<ProductGroup> {
        val rows = materials.bySession(sessionId).filter { it.state != MaterialStore.STATE_DELETED }
        val byKey = rows.filter { !it.productKey.isNullOrBlank() }.groupBy { it.productKey!! }
        val stored = groups.load(sessionId)
        val storedByKey = stored.associateBy { it.groupKey }
        val pending = pendingByGroup(sessionId)

        val keys = (stored.map { it.groupKey } + byKey.keys).distinct()
            .sortedBy { it.substringAfterLast('_').toIntOrNull() ?: Int.MAX_VALUE }

        val groups = keys.mapIndexed { index, key ->
            val members = byKey[key].orEmpty()
            ProductGroup(
                groupKey = key,
                title = storedByKey[key]?.title?.takeIf { it.isNotBlank() }
                    ?: members.sortedBy { it.seq }.firstNotNullOfOrNull { materials.titleOf(it) }
                    ?: "待命名 ${index + 1}",
                materialCount = members.size,
                pendingCount = pending[key] ?: 0,
            )
        }
        val ungrouped = rows.count { it.productKey.isNullOrBlank() }
        return if (ungrouped > 0) {
            groups + ProductGroup(GroupStore.UNGROUPED, "未归类", ungrouped, pending[GroupStore.UNGROUPED] ?: 0)
        } else {
            groups
        }
    }

    private fun pendingCountOf(sessionId: String): Int =
        compare?.points(sessionId)?.count { it.status == "PENDING" } ?: 0

    private fun pendingByGroup(sessionId: String): Map<String, Int> {
        val groupOfMaterial = materials.bySession(sessionId).associate { it.materialId to it.productKey }
        return compare?.points(sessionId).orEmpty()
            .filter { it.status == "PENDING" }
            .map { point ->
                // 点没带组号、锚点材料也没归属时，它是「未归类」的待确认，
                // 不能从统计里静默消失（P80：这类点要单独露面）。
                point.groupKey?.takeIf { it.isNotBlank() }
                    ?: point.anchors.firstOrNull()?.materialId?.let { groupOfMaterial[it] }?.takeIf { it.isNotBlank() }
                    ?: GroupStore.UNGROUPED
            }
            .groupingBy { it }
            .eachCount()
    }

    private fun loadPoints(material: Material): PointsDoc? {
        val file = File(File(rootDir, material.rawPath).parentFile, "${material.materialId}.points.json")
        if (!file.isFile) return null
        return runCatching { PointsDoc.parse(file.readText()) }.getOrNull()
    }

    // ---- 读 ----

    override fun getSessionSummary(sessionId: String): EngineResult<SessionSummary> = guard {
        requireSession(sessionId)
        // 还没接 ⑤ 时 EMPTY 是诚实状态；接上之后由盘上的确认点算，不在这里编数字
        val summary = compare?.summary(sessionId) ?: SessionSummary(
            sessionId = sessionId,
            state = SummaryState.EMPTY,
            unconfirmedCount = 0,
            hasMore = false,
            items = emptyList(),
        )
        summary.copy(intent = journey.getSessionIntent(sessionId))
    }

    override fun getPointDetail(pointId: String): EngineResult<ConfirmPoint> = guard {
        val point = compare?.pointDetail(pointId)
            ?: throw EngineFailure(ErrorCode.NOT_FOUND, "确认点不存在：$pointId")
        point.toApi()
    }

    override fun getPointDetail(sessionId: String, pointId: String): EngineResult<ConfirmPoint> = guard {
        requireSession(sessionId)
        compare?.pointDetail(sessionId, pointId)?.toApi()
            ?: throw EngineFailure(ErrorCode.NOT_FOUND, "确认点不存在")
    }

    override fun listPoints(sessionId: String): EngineResult<List<ConfirmPoint>> = guard {
        requireSession(sessionId)
        // 还没跑过 ⑤ 的会话就是空列表，不编数据；A 据此显示「还没有要问的」
        compare?.points(sessionId)?.map { it.toApi() }.orEmpty()
    }

    override fun listUnverifiedLeads(sessionId: String): EngineResult<List<UnverifiedLead>> = guard {
        requireSession(sessionId)
        // 每轮覆盖写；没有就是空列表。A 必须单独呈现，不能并进待确认列表。
        com.emptor.engine.verify.LeadStore(File(rootDir, "materials")).load(sessionId).map { lead ->
            UnverifiedLead(
                leadId = lead.leadId,
                kind = lead.kind,
                hard = lead.hard,
                reason = lead.reason,
                statement = lead.statement,
                impact = lead.impact,
                refs = lead.refs.map { LeadRef(it.materialId, it.quote, it.url) },
                detail = lead.detail,
                scope = lead.scope,
                groupKeys = lead.groupKeys,
                createdAt = lead.createdAt,
            )
        }
    }

    override fun getMaterialText(materialId: String): EngineResult<String> = guard {
        val material = materials.material(materialId)
            ?: throw EngineFailure(ErrorCode.NOT_FOUND, "材料不存在：$materialId")
        when (material.sourceKind) {
            MaterialStore.KIND_TEXT, MaterialStore.KIND_A11Y_TREE -> {
                val raw = File(rootDir, material.rawPath)
                if (!raw.isFile) throw EngineFailure(ErrorCode.NOT_FOUND, "原文件不在了：$materialId")
                raw.readText(Charsets.UTF_8)
            }
            // 图片的字来自 OCR，给原文没有意义；要看得看截图（getAnchorImage）。
            // 注意这里报 `E_NO_TEXT` 而不是 `E_NO_IMAGE`：材料确实有图，只是图里没有可读正文（P36）。
            else -> throw EngineFailure(
                ErrorCode.NO_TEXT,
                "图片材料没有可读原文，请用 getAnchorImage 看截图：$materialId",
            )
        }
    }

    override fun getMaterialLines(materialId: String): EngineResult<MaterialLines> = guard {
        val material = materials.material(materialId)
            ?: throw EngineFailure(ErrorCode.NOT_FOUND, "材料不存在：$materialId")
        val file = File(rootDir, "views/${material.sessionId}/$materialId.view.json")
        if (!file.isFile) {
            // 不现场重跑 OCR：同一张图两次识别的行框会漂，A 标出来的位置和用户看到的字对不上
            throw EngineFailure(ErrorCode.NOT_FOUND, "这份材料还没有识别结果，先核对一次再看逐行对照")
        }
        val view = runCatching { org.json.JSONObject(file.readText(Charsets.UTF_8)) }
            .getOrElse { throw EngineFailure(ErrorCode.SCHEMA_INVALID, "识别结果损坏：$materialId") }
        val items = view.optJSONArray("items") ?: org.json.JSONArray()
        val lines = ArrayList<MaterialLine>(items.length())
        for (i in 0 until items.length()) {
            val row = items.optJSONObject(i) ?: continue
            val box = if (row.isNull("box")) {
                null
            } else {
                row.optJSONArray("box")?.let { arr ->
                    (0 until arr.length()).map { arr.optDouble(it) }
                }
            }
            lines += MaterialLine(
                text = row.optString("text"),
                box = box?.takeIf { it.size >= 4 },
                align = row.optString("align", "LEFT"),
                depth = row.optInt("depth"),
            )
        }
        MaterialLines(
            materialId = materialId,
            kind = view.optString("kind", material.sourceKind),
            width = view.optInt("width"),
            height = view.optInt("height"),
            extractorVersion = view.optString("extractor_version"),
            lines = lines,
        )
    }

    override fun getAnchorImage(materialId: String, box: List<Double>?): EngineResult<AnchorImage> = guard {
        val material = materials.material(materialId)
            ?: throw EngineFailure(ErrorCode.NOT_FOUND, "材料不存在：$materialId")
        val image = when (material.sourceKind) {
            MaterialStore.KIND_TEXT -> throw EngineFailure(ErrorCode.NO_IMAGE, "TEXT 材料没有坐标，直接渲染正文")
            MaterialStore.KIND_A11Y_TREE -> shotOf(material)
                ?: throw EngineFailure(ErrorCode.NO_IMAGE, "节点树材料没有存截图：$materialId")
            else -> File(rootDir, material.rawPath)
        }
        if (!image.isFile) {
            throw EngineFailure(ErrorCode.NO_IMAGE, "图片文件不在了：${material.materialId}")
        }
        AnchorImage(imagePath = image.absolutePath, rect = pixelRect(material, image, box))
    }

    /**
     * 百分比框 → 像素矩形。契约里的 box 是 `[x1,y1,x2,y2]`（0–100，相对**这张图**），
     * 但界面高亮要的是像素，所以换算在这里做：A 不必知道图片真实宽高。
     *
     * 三个退路：box 为空 → null（整图）；宽高未知 → 现场读一次文件头；框不合法
     * （越界、反了、宽或高为 0）→ null。**报错不如退回整图**：用户点了「看原文」，
     * 最差也要能看到那张图。
     */
    private fun pixelRect(
        material: Material,
        image: File,
        box: List<Double>?,
    ): List<Double>? {
        if (box == null || box.size != 4) return null
        val width = material.width?.takeIf { it > 0 } ?: boundsOf(image)?.first ?: return null
        val height = material.height?.takeIf { it > 0 } ?: boundsOf(image)?.second ?: return null
        val x1 = box[0]
        val y1 = box[1]
        val x2 = box[2]
        val y2 = box[3]
        if (!listOf(x1, y1, x2, y2).all { it.isFinite() && it in 0.0..100.0 }) return null
        if (x2 <= x1 || y2 <= y1) return null
        fun px(percent: Double, total: Int) = (percent / 100.0 * total).coerceIn(0.0, total.toDouble())
        return listOf(
            round1(px(x1, width)),
            round1(px(y1, height)),
            round1(px(x2, width)),
            round1(px(y2, height)),
        )
    }

    private fun round1(v: Double): Double = kotlin.math.round(v * 10.0) / 10.0

    /** 只读文件头拿宽高，不解码像素；读不出来返回 null。 */
    private fun boundsOf(image: File): Pair<Int, Int>? = try {
        val options = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(image.absolutePath, options)
        if (options.outWidth > 0 && options.outHeight > 0) options.outWidth to options.outHeight else null
    } catch (t: Throwable) {
        null
    }

    // ---- 写 ----

    /**
     * A 唯一能写的地方。立刻返回 jobId；材料在 [scope] 里落盘，A 用 [getJobStatus] 轮询。
     *
     * `DONE` 的口径（P18，2026-11-22 前移）：接了 [Pipeline] 时 = ②–⑤ 都跑完、确认点可读；
     * 没接时（离线/单测）仍只是「材料全部入库」——两条分支都在 [runIngestLocked] 里。
     */
    override suspend fun submitMaterials(sessionId: String, items: List<SubmitItem>): EngineResult<String> {
        val job = try {
            requireWritableSession(sessionId)
            if (items.isEmpty()) {
                throw EngineFailure(ErrorCode.INVALID_ACTION, "没有要送的材料")
            }
            if (items.any { it.stageOnly } && !items.all { it.stageOnly }) {
                throw EngineFailure(ErrorCode.INVALID_ACTION, "待发材料和立即核对的材料请分开提交")
            }
            // B02：商品级补料直接落组。逐项校验，避免任务建好后材料才落进不存在的组；
            // 校验放在 ingestPending 之前，校验不过时连采集侧待收材料也不动。
            val knownGroups = groups.load(sessionId).map { it.groupKey }.toSet()
            items.forEach { item ->
                val groupKey = item.groupKey ?: return@forEach
                if (groupKey.isBlank()) {
                    throw EngineFailure(ErrorCode.INVALID_ACTION, "groupKey 不能是空字符串")
                }
                if (groupKey !in knownGroups) {
                    throw EngineFailure(ErrorCode.NOT_FOUND, "商品组不存在：$groupKey")
                }
            }
            // 先把 C 已经写进私有根的材料收进来，A 这一批与采集侧的料在同一份索引里
            materials.ingestPending(sessionId)
            createSubmissionJob(sessionId)
        } catch (failure: EngineFailure) {
            return EngineResult.Err(failure.code, failure.message.orEmpty())
        } catch (throwable: Throwable) {
            return EngineResult.Err(ErrorCode.INVALID_ACTION, throwable.message ?: "任务没能创建")
        }
        scope.launch { runIngest(job, sessionId, items) }
        return EngineResult.Ok(job.jobId)
    }

    override fun recordAction(pointId: String, action: String): EngineResult<ConfirmPoint> =
        when (val point = getPointDetail(pointId)) {
            is EngineResult.Ok -> recordAction(point.data.sessionId, pointId, action)
            is EngineResult.Err -> point
        }

    @Synchronized
    override fun recordAction(sessionId: String, pointId: String, action: String): EngineResult<ConfirmPoint> = guard {
        requireWritableSession(sessionId)
        if (jobs.hasActive(sessionId)) throw EngineFailure(ErrorCode.JOB_BUSY, "请等待本轮核对完成")
        compare?.recordAction(sessionId, pointId, action)?.toApi()
            ?: throw EngineFailure(ErrorCode.NOT_FOUND, "确认点不存在")
    }

    // ---- 省赛：购买旅程（M1—M5） ----

    override fun saveIntent(sessionId: String, draft: IntentDraft): EngineResult<Intent> = guard {
        requireSession(sessionId)
        journey.saveIntent(sessionId, draft)
    }

    override fun confirmOffer(sessionId: String, groupKey: String, draft: OfferDraft): EngineResult<Offer> = guard {
        requireSession(sessionId)
        journey.confirmOffer(sessionId, groupKey, draft)
    }

    override fun listOffers(sessionId: String): EngineResult<List<Offer>> = guard {
        requireSession(sessionId)
        journey.listOffers(sessionId)
    }

    override fun getDecision(
        sessionId: String,
        offerId: String?,
        offerVersion: Int?,
        purchaseId: String?,
    ): EngineResult<Decision> = guard {
        requireSession(sessionId)
        journey.getDecision(sessionId, offerId, offerVersion, purchaseId)
    }

    override fun comparePaid(
        sessionId: String,
        offerId: String,
        offerVersion: Int,
        purchaseId: String?,
    ): EngineResult<PriceComparison> = guard {
        requireSession(sessionId)
        journey.comparePaid(sessionId, offerId, offerVersion, purchaseId)
    }

    override fun savePurchase(sessionId: String, draft: PurchaseDraft): EngineResult<Purchase> = guard {
        requireSession(sessionId)
        journey.savePurchase(sessionId, draft).also { chatOrchestrator.onPurchaseSaved(it) }
    }

    override fun recordManualPurchase(draft: ManualPurchaseDraft): EngineResult<Purchase> = guard {
        journey.recordManualPurchase(draft).also { chatOrchestrator.onPurchaseSaved(it) }
    }

    override fun listPurchases(sessionId: String?): EngineResult<List<Purchase>> = guard {
        if (sessionId != null) requireSession(sessionId)
        journey.listPurchases(sessionId)
    }

    override fun getPurchase(purchaseId: String): EngineResult<Purchase> = guard {
        journey.getPurchase(purchaseId)
    }

    override fun appendOutcome(purchaseId: String, draft: OutcomeDraft): EngineResult<OutcomeEvent> = guard {
        journey.appendOutcome(purchaseId, draft).also { chatOrchestrator.onOutcomeAppended(purchaseId, it) }
    }

    override fun listOutcomes(purchaseId: String): EngineResult<List<OutcomeEvent>> = guard {
        journey.listOutcomes(purchaseId)
    }

    override fun deletePurchase(purchaseId: String): EngineResult<Unit> = guard {
        journey.deletePurchase(purchaseId)
        chatOrchestrator.onPurchaseDeleted(purchaseId)
    }

    override fun listPreferences(includeRevoked: Boolean): EngineResult<List<Preference>> = guard {
        journey.listPreferences(includeRevoked)
    }

    override fun savePreference(sessionId: String, draft: PreferenceDraft): EngineResult<Preference> = guard {
        // 无会话补录旧单（sessionId=""）与原会话已删除的旧单：A 会把 purchase.sessionId
        // 原样传进来；只要 draft 能指回一个现存订单/事件就放行，由 JourneyService 校验来源。
        // 既没有有效会话、又没有来源的调用仍保持原来的 E_SESSION_MISSING。
        if (sessionId.isBlank() || !sessions.exists(sessionId)) {
            val hasSource = !draft.sourcePurchaseId.isNullOrBlank() || !draft.sourceOutcomeId.isNullOrBlank()
            if (!hasSource) requireSession(sessionId)
        }
        journey.savePreference(sessionId, draft).also { chatOrchestrator.onPreferenceSaved(it) }
    }

    override fun revokePreference(preferenceId: String): EngineResult<Preference> = guard {
        journey.revokePreference(preferenceId).also { chatOrchestrator.onPreferenceRevoked(it) }
    }

    // ---- v4.0：会话式多模态整理、端侧 RAG 与异步公开规格补查 ----

    override fun currentModelName(): String? = modelNameProvider?.invoke()?.takeIf { it.isNotBlank() }

    override suspend fun generateChatCards(
        sessionId: String,
        materialIds: List<String>,
        buyerTarget: String,
    ): EngineResult<ChatReply> = try {
        requireSession(sessionId)
        materials.ingestPending(sessionId)
        EngineResult.Ok(chatOrchestrator.generateCards(sessionId, materialIds, buyerTarget))
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (failure: EngineFailure) {
        EngineResult.Err(failure.code, failure.message.orEmpty())
    } catch (throwable: Throwable) {
        EngineResult.Err(ErrorCode.INVALID_ACTION, throwable.message ?: "生成会话卡片失败")
    }

    override suspend fun askGlobalChat(
        question: String,
        previousQuestion: String,
        online: Boolean,
        buyerTarget: String,
    ): EngineResult<GlobalChatAnswer> = try {
        EngineResult.Ok(chatOrchestrator.askGlobal(question, previousQuestion, online, buyerTarget))
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (failure: EngineFailure) {
        EngineResult.Err(failure.code, failure.message.orEmpty())
    } catch (throwable: Throwable) {
        EngineResult.Err(ErrorCode.INVALID_ACTION, throwable.message ?: "全局检索失败")
    }

    override fun listGlobalChatHistory(): EngineResult<List<GlobalChatTurn>> = guard {
        chatOrchestrator.listGlobalHistory()
    }

    override fun clearGlobalChatHistory(): EngineResult<Unit> = guard {
        chatOrchestrator.clearGlobalHistory()
    }

    override fun listRagChunks(buyerTarget: String?, includeRevoked: Boolean): EngineResult<List<RagChunkRecord>> = guard {
        chatOrchestrator.listRagChunks(buyerTarget, includeRevoked)
    }

    override fun setRagChunkAuthorized(chunkId: String, authorized: Boolean): EngineResult<RagChunkRecord> = guard {
        chatOrchestrator.setRagChunkAuthorized(chunkId, authorized)
    }

    override fun deleteRagChunk(chunkId: String): EngineResult<Unit> = guard {
        if (!chatOrchestrator.deleteRagChunk(chunkId)) {
            throw EngineFailure(ErrorCode.NOT_FOUND, "记忆条目不存在：$chunkId")
        }
    }

    override suspend fun lookupMissingSpecs(
        sessionId: String,
        requests: List<WebSpecLookupRequest>,
    ): EngineResult<List<SpecPatchEvent>> = try {
        requireSession(sessionId)
        EngineResult.Ok(chatOrchestrator.lookupMissingSpecs(sessionId, requests))
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (failure: EngineFailure) {
        EngineResult.Err(failure.code, failure.message.orEmpty())
    } catch (throwable: Throwable) {
        EngineResult.Err(ErrorCode.INVALID_ACTION, throwable.message ?: "外部参数补查失败")
    }

    override suspend fun transcribeAudio(wavBytes: ByteArray): EngineResult<String> = try {
        EngineResult.Ok(chatOrchestrator.transcribeAudio(wavBytes))
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (failure: EngineFailure) {
        EngineResult.Err(failure.code, failure.message.orEmpty())
    } catch (throwable: Throwable) {
        EngineResult.Err(ErrorCode.INVALID_ACTION, throwable.message ?: "语音转写失败")
    }

    override fun listSessionChatHistory(sessionId: String): EngineResult<List<SessionChatMessage>> = guard {
        requireSession(sessionId)
        chatOrchestrator.listSessionChatHistory(sessionId)
    }

    override fun getLocalTelemetry(): EngineResult<LocalTelemetrySnapshot> = guard {
        chatOrchestrator.localTelemetry()
    }

    override fun previewOutboundMask(sample: String): EngineResult<String> = guard {
        com.emptor.engine.privacy.Redactor.redact(sample)
    }

    override fun getStructuredCompare(sessionId: String): EngineResult<StructuredCompareSnapshot?> = guard {
        requireSession(sessionId)
        structuredExtractor.loadCached(sessionId)
    }

    override suspend fun extractStructuredCompare(
        sessionId: String,
        forceRefresh: Boolean,
    ): EngineResult<StructuredCompareSnapshot> = try {
        requireSession(sessionId)
        materials.ingestPending(sessionId)
        EngineResult.Ok(structuredExtractor.extract(sessionId, forceRefresh))
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (failure: EngineFailure) {
        EngineResult.Err(failure.code, failure.message.orEmpty())
    } catch (throwable: Throwable) {
        EngineResult.Err(ErrorCode.INVALID_ACTION, throwable.message ?: "AI 结构化参数提取失败")
    }

    override suspend fun sendSessionChat(
        sessionId: String,
        userMessage: String,
        buyerTarget: String,
    ): EngineResult<SessionChatReply> = try {
        requireSession(sessionId)
        EngineResult.Ok(chatOrchestrator.sendSessionChat(sessionId, userMessage, buyerTarget))
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (failure: EngineFailure) {
        EngineResult.Err(failure.code, failure.message.orEmpty())
    } catch (throwable: Throwable) {
        EngineResult.Err(ErrorCode.INVALID_ACTION, throwable.message ?: "会话对话失败")
    }

    override suspend fun analyzeCapturedMaterials(sessionId: String): EngineResult<String> = submitCaptured(sessionId, false)

    override suspend fun saveProductCapture(
        sessionId: String,
        groupKey: String,
        bundleName: String,
    ): EngineResult<String> {
        val lock = sessionLocks.computeIfAbsent(sessionId) { Mutex() }
        if (!lock.tryLock()) return EngineResult.Err(ErrorCode.JOB_BUSY, "请等待本轮核对完成")
        return try {
            synchronized(this) {
                guard {
                    requireWritableSession(sessionId)
                    if (jobs.hasActive(sessionId)) throw EngineFailure(ErrorCode.JOB_BUSY, "请等待本轮核对完成")
                    if (groups.load(sessionId).none { it.groupKey == groupKey }) {
                        throw EngineFailure(ErrorCode.NOT_FOUND, "原商品组已不存在，请返回目录后重试")
                    }
                    if (!productCaptureName.matches(bundleName)) {
                        throw EngineFailure(ErrorCode.INVALID_ACTION, "无效的抓屏采集包名")
                    }
                    val bundle = File(rootDir, "$PRODUCT_CAPTURE_HANDOFF/materials/$sessionId/$bundleName")
                    materials.ingestProductCapture(bundle, sessionId, groupKey).materialId
                }
            }
        } finally {
            lock.unlock()
        }
    }

    override suspend fun retryAnalysis(sessionId: String): EngineResult<String> = submitCaptured(sessionId, true)

    private fun submitCaptured(sessionId: String, force: Boolean): EngineResult<String> {
        val job = try {
            createSubmissionJob(sessionId)
        } catch (failure: EngineFailure) {
            return EngineResult.Err(failure.code, failure.message.orEmpty())
        } catch (_: Exception) {
            return EngineResult.Err(ErrorCode.INVALID_ACTION, "任务没能创建")
        }
        scope.launch { runIngest(job, sessionId, emptyList(), force) }
        return EngineResult.Ok(job.jobId)
    }

    // ---- job ----

    override fun getJobStatus(jobId: String): EngineResult<JobStatus> = guard {
        val job = jobs.get(jobId) ?: throw EngineFailure(ErrorCode.NOT_FOUND, "任务不存在：$jobId")
        job.toStatus()
    }

    private fun Job.toStatus(): JobStatus {
        val parsed = skipped.map { splitSkip(it) }
        // E06：同一份材料可能同时有「没配 OCR」和「还没出点」两条原因。
        // 明细照旧逐条给（A 可以展开），但抬头要有聚合口径：
        // 「7 份材料，8 条原因」——不是「8 份材料」，也不是「7 条原因」。
        //
        // P77（真机验收）：`skipped` 里原来还混着「查证丢弃 1 条候选（2 处出处）」
        // 这类全局提示，它没有材料号。混在一起时 UI 会显示「有材料未完整分析」，
        // 而实际每份材料都分析完了。全局提示单列到 `notices`，`skipped` 只留材料级。
        val materialSkips = parsed.filter { it.materialId.isNotEmpty() }
        val notices = parsed.filter { it.materialId.isEmpty() }.map { it.reason }
        val materials = (materialSkips.map { it.materialId } + truncated)
            .filter { it.isNotEmpty() }
            .distinct()
        return JobStatus(
            jobId = jobId,
            state = JobState.valueOf(state),
            error = error,
            skipped = materialSkips,
            notices = notices,
            truncated = truncated,
            duplicates = duplicates,
            problemMaterials = materials.size,
            problemReasons = materialSkips.size + truncated.size,
            groupingSource = groupingSource,
        )
    }

    /** `mt_0002: 原因` → (mt_0002, "原因")；前缀不是材料号的整行都当信息行，`materialId` 留空。 */
    private fun splitSkip(line: String): JobSkip {
        val at = line.indexOf('：').takeIf { it > 0 } ?: line.indexOf(':').takeIf { it > 0 }
        if (at == null) return JobSkip(materialId = "", reason = line)
        val head = line.substring(0, at).trim()
        // 「查证丢弃 3 条候选…」这类整条信息没有材料号，别把前半句当 materialId（P38）
        if (!head.matches(Regex("""mt_\d{4,}"""))) {
            return JobSkip(materialId = "", reason = line)
        }
        return JobSkip(materialId = head, reason = line.substring(at + 1).trim())
    }

    // ---- 内部 ----

    private suspend fun runIngest(job: Job, sessionId: String, items: List<SubmitItem>, force: Boolean = false) {
        val lock = sessionLocks.computeIfAbsent(sessionId) { Mutex() }
        lock.withLock { runIngestLocked(job, sessionId, items, force) }
    }

    private suspend fun runIngestLocked(job: Job, sessionId: String, items: List<SubmitItem>, force: Boolean) {
        jobs.running(job.jobId)
        // C02：本批次里「字节已存在」的材料。它**不算 skipped**（没被跳过分析），
        // 是这次没有重复入库；而且它们不进 `ingested`，所以不会为同一张图再跑一遍模型
        // —— 这是「重复提交会不会重复计费」的直接修复（报告 C02 / 风险 R06）。
        val duplicates = mutableListOf<String>()
        try {
            val ingested = if (items.isEmpty()) {
                val scan = materials.ingestPending(sessionId)
                if (scan.failed.isNotEmpty()) throw EngineFailure(ErrorCode.SCHEMA_INVALID, "采集包入库失败")
                materials.bySession(sessionId).filter { force || needsAnalysis(it) }.map { it.materialId }
            } else {
                val added = items.mapNotNull { item ->
                    val (material, isDuplicate) = ingestItem(sessionId, item)
                    if (isDuplicate) {
                        duplicates += material.materialId
                        null
                    } else {
                        material.materialId
                    }
                }
                if (items.first().stageOnly) {
                    jobs.done(job.jobId, duplicates = duplicates)
                    return
                }
                if (runtimePipeline != null) (added + materials.bySession(sessionId).filter(::needsAnalysis).map { it.materialId }).distinct()
                else added
            }
            if (ingested.isEmpty()) {
                if (force) throw EngineFailure(ErrorCode.NOT_FOUND, "没有可核对的材料")
                val previous = jobs.forSession(sessionId).filterNot { it.jobId == job.jobId }.lastOrNull()
                if (previous?.state == "FAILED") {
                    jobs.failed(
                        job.jobId,
                        previous.error ?: ErrorCode.INVALID_ACTION,
                        groupingSource = previous.groupingSource,
                    )
                } else {
                    jobs.done(
                        job.jobId,
                        skipped = previous?.skipped.orEmpty(),
                        truncated = previous?.truncated.orEmpty(),
                        duplicates = duplicates,
                        groupingSource = previous?.groupingSource,
                    )
                }
                return
            }
            val chain = if (runtimePipeline != null) runtimePipeline.invoke() else pipeline
            if (runtimePipeline != null && chain == null) {
                val report = pipeline?.run(sessionId, job.jobId, ingested)
                if (report != null && !report.ok) {
                    jobs.failed(job.jobId, codeOf(report.failures.first()), report.groupingSource)
                } else {
                    jobs.done(
                        job.jobId,
                        skipped = report?.skipped.orEmpty() + ingested.map { "$it: 尚未配置模型，原始材料已保存" },
                        truncated = report?.truncated.orEmpty(),
                        duplicates = duplicates,
                        groupingSource = report?.groupingSource,
                    )
                }
                return
            }
            if (chain == null) {
                jobs.done(job.jobId, duplicates = duplicates)
                return
            }
            val report = chain.run(sessionId, job.jobId, ingested)
            if (report.ok) {
                // ② 建出 View、③ 出了点、整条链没失败：这份材料这才算「能当出处」
                val missed = report.skipped.map { splitSkip(it).materialId }.toSet()
                ingested.filterNot { it in missed }.forEach { id -> materials.promote(id) }
                // DONE 也要把这些带回去：跑完 ≠ 每份都分析到了
                jobs.done(
                    job.jobId,
                    skipped = report.skipped,
                    truncated = report.truncated,
                    duplicates = duplicates,
                    groupingSource = report.groupingSource,
                )
            } else {
                // 失败码从第一条例外里捞：report 里存的是给人看的「材料号: 码 消息」
                jobs.failed(job.jobId, codeOf(report.failures.first()), report.groupingSource)
            }
        } catch (failure: EngineFailure) {
            jobs.failed(job.jobId, failure.code)
        } catch (throwable: Throwable) {
            // 兜底也要落成 FAILED，不能让任务永远停在 RUNNING
            jobs.failed(job.jobId, ErrorCode.INVALID_ACTION)
        }
    }

    /** `mt_0001: E_SCHEMA_INVALID 已试 2 次…` → `E_SCHEMA_INVALID`；认不出就当内部错误。 */
    private fun codeOf(failure: String): String =
        Regex("(E_[A-Z_]+)").find(failure)?.groupValues?.get(1) ?: ErrorCode.INVALID_ACTION

    private fun ingestItem(sessionId: String, item: SubmitItem): Pair<Material, Boolean> {
        return when (item.kind.uppercase(Locale.ROOT)) {
            "TEXT" -> {
                val text = item.text?.takeIf { it.isNotBlank() }
                    ?: throw EngineFailure(ErrorCode.INVALID_ACTION, "TEXT 材料必须有 text")
                materials.stageTextTracked(
                    sessionId, SOURCE_APP_SELF, text, item.trigger, provenance = item.provenance,
                    productKey = item.groupKey,
                )
            }

            "IMAGE" -> {
                val uri = item.uri ?: throw EngineFailure(ErrorCode.INVALID_ACTION, "IMAGE 材料必须有 uri")
                val bytes = uriReader.read(uri)
                    ?: throw EngineFailure(ErrorCode.NOT_FOUND, "读不到图片：$uri")
                materials.stageImageTracked(
                    sessionId, SOURCE_APP_SELF, bytes, item.trigger, provenance = item.provenance,
                    productKey = item.groupKey,
                )
            }

            else -> throw EngineFailure(
                ErrorCode.INVALID_ACTION,
                "A 只能送 IMAGE / TEXT，A11Y_TREE 只由 C 采集产生：${item.kind}",
            )
        }
    }

    private fun requireSession(sessionId: String) {
        if (sessionId.isBlank() || !sessions.exists(sessionId)) {
            throw EngineFailure(ErrorCode.SESSION_MISSING, "会话不存在：$sessionId；会话只能由 createSession 建立")
        }
    }

    /**
     * 删除会话时清理不在 `materials/<session_id>` 目录里的会话级文件：
     * 视图、流水线报告、提示层报告，以及 C 的生产抓屏交接包。
     * 材料原文、索引、任务与元数据由 `materials.deleteSession` / `jobs.deleteSession` 负责。
     */
    private fun deleteSessionArtifacts(sessionId: String) {
        listOf(
            "views/$sessionId",
            "reports/materials/$sessionId",
            "$PRODUCT_CAPTURE_HANDOFF/materials/$sessionId",
        ).forEach { relative ->
            val dir = File(rootDir, relative)
            if (dir.exists() && !dir.deleteRecursively()) {
                throw EngineFailure(ErrorCode.INVALID_ACTION, "会话文件清理失败：$relative")
            }
        }
        listOf(
            "reports/precautions/$sessionId.json",
            "reports/precautions/$sessionId.use_case.json",
        ).forEach { relative ->
            val file = File(rootDir, relative)
            if (file.exists() && !file.delete()) {
                throw EngineFailure(ErrorCode.INVALID_ACTION, "会话文件清理失败：$relative")
            }
        }
    }

    private val productCaptureName = Regex("""cap_[0-9a-f-]{36}\.bundle\.json""")

    private fun requireWritableSession(sessionId: String) {
        requireSession(sessionId)
        if (sessions.get(sessionId)?.endedAt != null) throw EngineFailure(ErrorCode.SESSION_ENDED, "交易已结束")
    }

    @Synchronized
    private fun createSubmissionJob(sessionId: String): Job {
        requireWritableSession(sessionId)
        if (jobs.hasActive()) throw EngineFailure(ErrorCode.JOB_BUSY, "已有任务正在处理")
        return jobs.create(sessionId)
    }

    /** 节点树材料入库时另存了一份截图，命名 `<material_id>.shot.<ext>`。 */
    private fun shotOf(material: Material): File? {
        val raw = File(rootDir, material.rawPath)
        val dir = raw.parentFile ?: return null
        return dir.listFiles { file -> file.isFile && file.name.startsWith("${material.materialId}.shot.") }
            ?.minByOrNull { it.name }
    }

    private inline fun <T> guard(block: () -> T): EngineResult<T> = try {
        EngineResult.Ok(block())
    } catch (failure: EngineFailure) {
        EngineResult.Err(failure.code, failure.message.orEmpty())
    } catch (throwable: Throwable) {
        // 引擎内部 bug 也不许把异常抛给 A；错误码只有十个，这里用最接近的
        EngineResult.Err(ErrorCode.INVALID_ACTION, throwable.message ?: "引擎内部错误")
    }

    private companion object {
        /** A 送来的材料没有第三方来源包名，统一记成自己的包名，C 的采集不填这个值。 */
        const val SOURCE_APP_SELF = "com.emptor.app"
    }
}

/** ⑤ 的落盘结构 → 给 A 的接口结构。实现在 [EngineApiImpl] 里（要读遮盖对照表回填原文）。 */
