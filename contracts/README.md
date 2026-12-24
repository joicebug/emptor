# 契约（四个接口）

四个区之间**只**传这四样东西。格式只在这里写一遍，别处不再另立；改了这里等于改四个人的活。

- 效力：`docs/plan/项目约定.docx` §4 是文字版，本目录是机器可校验版；两者冲突以 docx 为准，并把差异记到 `docs/plan/待决问题.md`。
- 机器校验：`python tools/check_contracts.py`（在仓库根目录跑），必须输出 `OK: 契约与 fixture 自洽`。

## 1. 四个接口

| # | 接口 | 方向 | 形态 | 格式谁定 | 谁读 |
|---|---|---|---|---|---|
| ① | CaptureBundle | C → D（A 送料同格式） | `.json` 节点树 ＋ `.png`，或 `.txt`；元数据随文件走 | D | D |
| ② | View | D → B（模型输入） | `materials[]`（一次可含本会话多份 View，按 `seq`；单份 `items[{text, box, align, depth, vid}]`） | D | B、D |
| ③ | point JSON | B → D（模型输出） | `points[{dim, state, value_raw, quote, box}]` | schema 由 D 定，内容由 B 填 | D |
| ④ | ConfirmPoint | D → A | 结论 ＋ 锚点 ＋ 风险等级 ＋ 状态 | D | A |

`finding` 是 D 内部结构（不跨区），放在这里只是为了让校验脚本能一起验。

另有一条 **D → A 的提示层数据 `Precaution`**（会话级参数清单 + 每组逐项展开：写了什么 / 没写什么 / 有什么问题），**不属于上述四个判定接口**：不进 `findings`、不产生 `ABSENCE`、不计入未确认条数，A 单独一栏展示。格式见 §12。

- 接口④（D → A）的全量清单见 §3；《分工》v0.6 起（v0.5 已定，v0.6 沿用）不再写死函数个数，新增或删除函数以本节表格为准。
- 测试期口径（2026-12-08 起）：出站不遮盖（`ProductionEngine` 构造处 `masker` 置空），字段与 schema 不变；补遮盖时也只改这一处，不动四个接口的格式。见《分工》§8。
- 接口②自 2026-12-08 起按会话送全量：一次调用是 View 数组（本会话全部材料，按 `seq`），每份仍符合 `view.schema.json`；模型返回的每条线索必须带 `material_id`，D 按它回锚。单份 schema 不升版；读屏材料截图必送、图片材料附原图，图片作为请求附件随行，发请求前压到长边 1024 以内，不改变 JSON 结构；多材料 points 的拆分落盘待契约升版。见《分工》§2。

## 2. schema 清单

| 文件 | 对应 | 说明 |
|---|---|---|
| `schemas/capture_bundle.schema.json` | ① | C 给 8 个必填字段；`sha256 / raw_bytes / width / height / seq / state` 由 D 补；可选 `file_created_at`、`screenshot_path`（节点树材料的截图，见 P10）。**`schema_version=1.2` 起 `provenance` 必填**（B04），1.0 / 1.1 的旧材料 D 按 `OBSERVED` 处理 |
| `schemas/view.schema.json` | ② | `kind=TEXT` 时 `box` 恒为 null（P1）；可选 `page_kind`，由 D 从 ① 带过来，省得模型自己猜；可选 `provenance`，缺省 `OBSERVED`，由 D 从 ① 同名字段带过来（B04） |
| `schemas/points.schema.json` | ③ | 单材料结构；点 `state=MISSING` 时 `quote`、`box` 必须为 null；其余 `value_raw` 不许为空；`unreadable[].box` 允许 null（TEXT）。一次返回多材料 points 需按 `material_id` 拆分落盘，契约未升版 |
| `schemas/confirm_point.schema.json` | ④ | `anchors` 1–3 条，`quote` 必须逐字可核；`status` 必填 |
| `schemas/session_summary.schema.json` | ④ | `getSessionSummary` 的返回；`has_more` 表示首屏是否被折叠 |
| `schemas/finding.schema.json` | D 内部 | 比对结论，`refs` 支持材料与网页两种出处 |
| `schemas/precaution.schema.json` | 提示层（D → A） | 会话级参数清单 + 各组逐项展开；**不计入 `has_more`、不进 `findings`**，见 §12；fixture 样例 `fixtures/used-camera/precaution.json` |
| `schemas/intent.schema.json` | 省赛 M1（D → A） | 本次用途、预算、必需条件、是否使用个人历史，见 §13 |
| `schemas/offer.schema.json` | 省赛 M2（D → A） | 按 `offer_id + version` 保留的报价；`current` 只标最新，见 §13 |
| `schemas/purchase.schema.json` | 省赛 M4（D → A） | 用户确认已购后的订单与报价快照，见 §13 |
| `schemas/outcome.schema.json` | 省赛 M4（D → A） | 履约事件（待核对 / 已兑现 / 有差异 / 补交付），见 §13 |
| `schemas/preference.schema.json` | 省赛 M5（D → A） | 用户明确授权的长期条件，见 §13 |
| `schemas/decision.schema.json` | 省赛 M3（D → A） | 排序后的决策提醒，带来源或 `preference_id`，见 §13 |
| `schemas/price_comparison.schema.json` | 省赛 M3（D → A） | 本人同口径单位价比对照；拒算时只给 `reasons`，见 §13 |

## 3. A 侧接口（`engine/.../api/EngineApi.kt`）

| 函数 | 入参 | 返回 | 用在哪 |
|---|---|---|---|
| `createSession(title)` | 会话标题 | `sessionId` | 首屏「新建会话」 |
| `setScreenRead(sessionId, enabled)` | 会话 ID ＋ 开关 | `Unit` | 读屏开关（默认关，每会话显式打开） |
| `getMaterials(sessionId)` | 会话 ID | `List<MaterialInfo>` | 材料列表 |
| `getSessionSummary(sessionId)` | 会话 ID | `SessionSummary`：未确认条数 ＋ 每条一句话标题 ＋ `has_more` | 首屏 |
| `getPointDetail(pointId)` | 确认点 ID | `ConfirmPoint` 全文 | 详情页 |
| `listPoints(sessionId)` | 会话 ID | `List<ConfirmPoint>`：**全部**，不折叠、不分页 | 「查看全部 N 条」 |
| `getMaterialText(materialId)` | 材料 ID | `String` 原文；`TEXT`/`A11Y_TREE` 可用，`IMAGE` 回 `E_NO_TEXT` | 「看全文」 |
| `getAnchorImage(materialId, box?)` | 材料 ID ＋ 框（可空） | `AnchorImage(imagePath, rect?)` | 点开原文；`box` 是 0–100 的百分比，`rect` 由 D 按图片真实宽高换成**像素** `[left, top, right, bottom]`，框缺失或不合法时 `rect = null`（整图） |
| `getMaterialLines(materialId)` | 材料 ID | `MaterialLines{kind, width, height, extractorVersion, lines[]}`，每行 `text` ＋ `box`（百分比，TEXT 为 null）＋ `align` ＋ `depth` | 图片逐行对照：点识别文字高亮对应区域。没分析过的材料回 `E_NOT_FOUND`，不现场重跑 OCR |
| `listUnverifiedLeads(sessionId)` | 会话 ID | `List<UnverifiedLead>`：本轮没通过校验的候选（`kind`=SPEC/WEB，`hard`=HARD/SOFT，`scope`=IN_GROUP/UNGROUPED/CROSS_GROUP，`refs[]` 带材料/引文/网页地址）。每轮覆盖，**不进确认点、不计入 `has_more`** | 「未核实线索」区：A 单独展示、可展开看出处 |
| `submitMaterials(sessionId, items)` | 会话 ID ＋ `List<SubmitItem>`（可带 `groupKey`） | `jobId`（立刻返回，解析异步） | 用户送料 |
| `recordAction(pointId, action)` | 确认点 ID ＋ 动作 | 更新后的 `ConfirmPoint` | 确认 / 跳过 / 误报 / 补充 |
| `getJobStatus(jobId)` | job ID | `JobStatus{state, error?, skipped[], notices[], truncated[], duplicates[], problemMaterials, problemReasons, groupingSource?}`；`duplicates` 是「字节已存在、没重复入库」（≠ skipped）；`notices[]` 是全局提示（如「查证丢弃 1 条候选」），**不属于任何材料**，不能算成「材料未分析」；`problemMaterials` / `problemReasons` 是抬头口径（N 份材料、M 条原因）；`groupingSource` 是 `AI` / `RULE_FALLBACK` / `RULE_UNKNOWN` / `RULE_ONLY` / `NONE`（无 pipeline 报告时为 null），`RULE_FALLBACK` 表示本轮用本地规则分组；`error` 可为 P1-05 四个 `E_MODEL_*` 或 `E_SCHEMA_INVALID` | 送料进度、失败提示与规则回退提示 |
| `listSessions()` / `endSession(sessionId)` | 无 / 会话 ID | 历史会话及结束时间 / Unit | 交易历史与只读归档；`SessionInfo` 带 `groupCount` / `pendingCount` 供首页目录直接显示 |
| `deleteSession(sessionId)` | 会话 ID | `Unit` | 用户主动删除整笔交易：硬删会话行、材料索引与原文、任务行、视图、核对报告与抓屏交接包；有处理中任务回 `E_JOB_BUSY`，不存在回 `E_SESSION_MISSING`，不可恢复 |
| `listGroups(sessionId)` / `setMaterialGroup(sessionId, materialIds, groupKey?)` | 会话 ID（＋材料列表与目标组；`groupKey` 空 = 未归类） | `List<ProductGroup>`（含 `materialCount` / `pendingCount`，未归类以 `UNGROUPED` 行返回）/ 更新后的 `List<ProductGroup>` | 商品目录、改归属；未知组或跨会话材料 `E_NOT_FOUND`；成功调用记录最近一步撤销 |
| `createGroup(sessionId, materialIds, title?)` | 会话 ID ＋ 材料列表 ＋ 可选组名（≤24 字，空则取首份材料标题） | `ProductGroup`（引擎分配的新 `groupKey`，不靠前端编造） | 从已有组/未归类材料人工拆出独立组；空材料 `E_INVALID_ACTION`，跨会话/无效材料 `E_NOT_FOUND`；相同材料集顺序无关幂等 |
| `undoLastGroupChange(sessionId)` | 会话 ID | 恢复后的 `List<ProductGroup>` | 撤销最近一次人工建组/改归属（恢复 groupKey 与 AUTO/MANUAL 来源）；记录持久化，撤销不产生新记录；没有记录 `E_NOT_FOUND` |
| `getGroupTable(sessionId)` | 会话 ID | `GroupTable`：`groupKeys` / `titles` / `rows`（六行，`cells` 与 `groupKeys` 同序；每格带 `status`，空值分 `ABSENT`「没写」与 `UNANALYZED`「未分析」两种） | 横向对照页 |
| `getAnalysisStatus(sessionId)` | 会话 ID | AnalysisStatus（材料数、待分析数、状态、最近任务、是否结束） | 区分未添加、未配置、处理中、不完整、已完成 |
| `listJobs(sessionId)` | 会话 ID | List<JobStatus> | 从 D 恢复任务和近期记录 |
| `analyzeCapturedMaterials(sessionId)` / `retryAnalysis(sessionId)` | 会话 ID | jobId | 已入库采集包分析 / 用户主动重新核对 |
| `getPointDetail(sessionId, pointId)` / `recordAction(sessionId, pointId, action)` | 会话 ID + 确认点 ID | ConfirmPoint | A 必须使用会话限定版本；旧单 ID 版本仅兼容唯一匹配 |
| `listPrecautions(sessionId, groupKey?)` | 会话 ID ＋ 可选组键 | `Precaution`：会话级参数清单 + 各组逐项展开（写了什么 / 没写什么 / 有什么问题）；**不计入未确认条数、不影响首屏排序** | 会话页「这类商品该看什么」、商品页「本品还缺的参数」 |
| `setUseCase(sessionId, raw, tags?)` | 会话 ID ＋ 用途原文 ＋ 可选标签 | `Unit`；已分析过的组触发一次门槛重算，失败不阻塞 | 会话页用途输入（自由文本 + 快捷标签） |

- 全部返回 `EngineResult<T>`：`Ok(data)` 或 `Err(code, message)`；A 不接异常、不做 try/catch 兜底。
- `SubmitItem{kind, uri?, text?, trigger, provenance?, groupKey?}`：粘贴走 `text`，选图/分享走 `uri`，两者必居其一；**落盘、sha256、去重全在 D**（D 自己实现，不调 C 的类），A 不写文件。`provenance` 缺省 `USER_NOTE`（用户手输的说明），分享/粘贴对方原文时由 A 显式传 `OBSERVED` / `SHARED`。`groupKey` 非空表示这份材料直接落该商品组（见 §11），空/缺省表示照旧交给分组器。
- `UnverifiedLead` 是「有据可查但没过校验」的候选，**不是结论**：`QUOTE_MISS`（引文对不上原文）与 `WEB_QUOTE_MISS`（网页快照变了）是 SOFT；结构不合规、材料不存在、坐标越界仍整条丢弃（只进 `notices` 计数），不在这里。`scope=CROSS_GROUP` 表示锚点横跨两个商品，A 默认折叠、展开才看。
- `box=null` 表示要整张图；TEXT 材料没有图，D 回 `E_NO_IMAGE`。
- 状态枚举只有四个：`LOADING / EMPTY / ERROR / READY`，A 不许自编第五个。
- `has_more=true`：首屏被折叠（>10 条只给前 3 条），A 显示「查看全部 N 条」，点进去调 `listPoints`。
- **重跑不重号**：用户补一份材料重跑 ⑤ 时，同一个问题（`dim` ＋ 首个锚点引用相同）沿用原来的 `cp_` 号，A 打开着的详情页不会突然 404；已经处理过（非 `PENDING`）的点原样保留，重跑不会把它变回未答。`cp_` 号只在出现**新问题**时往后发。
- `JobStatus.state=DONE` **只代表没失败**：`skipped[]`（`{materialId, reason}`）是没分析到的材料，`truncated[]` 是读屏树被截断、结论可能漏看的材料；两者都空才是「全都分析到且没漏看」。
- A 不直接读数据库、不改结论字段；材料和重跑通过 D 任务接口，会话结束保留原始材料和历史记录；用户主动删除整笔交易除外（`deleteSession` 硬删、不可恢复）。任务串行受理，忙时明确拒绝，不静默取消。
- 模型未配置时只做本地入库与 View 构建，材料留在待分析状态；任务状态附 skipped，配置保存后下一任务取运行期快照，可主动重新核对。确认点与材料的 JSON Schema 不变。

## 4. 四条共用格式约定

1. **时间**：一律毫秒时间戳（整数），不用字符串、不用本地时间。
2. **缺失**：显式写 `MISSING`，禁止空串；`null` 只表示「这里没有坐标 / 没有原话」，不表示「有值但不知道」。
3. **坐标**：百分比，`[x1, y1, x2, y2]`，两位小数，原点左上，依据原图宽高换算（`normalized = px / width * 100`）。
   - 读屏材料带截图时，`items[].box` 与 `screenshot_path` 必须同源：节点框相对该截图左上角、按截图实际宽高归一化；Android 11–13 的截图若裁掉系统栏，节点框也要在同一裁剪范围内。
   - `View.width/height` 是「原图宽高」；读屏材料目前不写 bundle 宽高，D 按 0 记。百分比坐标自包含，A 展示时用截图实际 bounds 换算即可；不要为了填这两个字段去读图头。
4. **引用**：`material_id + box + quote` 三件套；`quote` 必须逐字来自 `View.items[].text`，归一化只允许「去空白、全半角统一」，之后**严格子串**命中，不做编辑距离。

## 5. 枚举（不许自创）

| 字段 | 取值 |
|---|---|
| `source_kind` / `View.kind` | `IMAGE` / `TEXT` / `A11Y_TREE` |
| `trigger` | `USER_SHARE` / `USER_CAPTURE` / `USER_PASTE` / `AUTO_OBSERVE` / `AUTO_CAPTURE` |
| `provenance` | `USER_NOTE` / `OBSERVED` / `SHARED` —— 内容是谁给的，与 `trigger` 不重叠（B04） |
| `page_kind` | `PRODUCT` / `CHAT` / `PAYMENT` / `OTHER` |
| `material.state` | `STAGING` / `PROMOTED` / `DELETED` |
| `dim` | `WHO` / `WHAT` / `COND` / `UNTIL` / `MONEY` / `BASIS` |
| 点形态 `state` | `VALUE` / `NONE` / `MISSING` / `UNVERIFIABLE` |
| `align` | `LEFT` / `RIGHT` / `CENTER` |
| `finding.type` | `CONTRADICTION` / `ABSENCE` / `DEVIATION` / `MISMATCH` |
| `finding.state` | `ACTIVE` / `SUPERSEDED` / `EXCLUDED` |
| `risk` / `impact` | `USAGE` / `MONEY` / `REFUND` / `PRIVACY` |
| 确认点 `status` | `PENDING` / `CONFIRMED` / `SKIPPED` / `FALSE_POSITIVE` / `SUPPLEMENTED`（只有 `PENDING` 计入未确认条数） |
| job `state` | `QUEUED` / `RUNNING` / `DONE` / `FAILED` |
| 界面状态 | `LOADING` / `EMPTY` / `ERROR` / `READY` |
| `evidence_ring` | `R1` 谁 / `R2` 买什么 / `R3` 答应什么 / `R4` 付多少 / `R5` 怎么交付 / `R6` 哪里不对 / `R7` 怎么交涉 / `R8` 依据是什么 |
| `Precaution.dimension.dim_id` | `sd_0001` …（D 发号，`session_dimensions` 与各组 `checks` 用同一套号） |
| `Precaution.dimension.source.kind` | `SEARCHED` / `UNVERIFIED` / `COMMON` |
| `Precaution.dimension.source.tier` | `OFFICIAL` / `THIRD_PARTY`（仅 `SEARCHED` 有意义；第三方不得写「官方推荐」） |
| `Precaution.check.status` | `PRESENT`（材料已写）/ `ABSENT`（没写）/ `UNVERIFIABLE`（核不上） |
| `Precaution.check.requirement.verdict` | `MEETS` / `BELOW` / `UNKNOWN` |

## 6. 错误码

| 错误码 | 含义 | 在哪一步抛 |
|---|---|---|
| `E_SESSION_MISSING` | 没有会话，或 `session_id` 为空 | 入库前 |
| `E_TOO_LARGE` | 单文件超过 20 MB | 落盘前 |
| `E_HASH_MISMATCH` | 写盘后重算 sha256 与记录不一致 | 落盘后 |
| `E_TRUNCATED` | 正文类材料（`TEXT`）标了 `truncated: true`：原文不完整，不能当出处 | 入库时（`MaterialStore.register`）。节点树超限**不报**此错，只写 `truncated` 并往下传 |
| `E_MASK_INCOMPLETE` | 两种情况：① 标了 `masked: 1` 却没给 `masked_path`（声称遮过而拿不出遮盖件）；② 出站前 L3 扫描仍发现敏感串（遮盖规则漏了） | 入库时（`MaterialStore.register`）／发模型请求前（`OutboundMasker.assertClean`） |
| `E_QUOTE_MISS` | `quote` 在 View 里核不上 | 校验时，计入丢弃率 |
| `E_SCHEMA_INVALID` | 模型输出不合 ③ 的结构 | 解析时，重试一次后丢弃 |
| `E_NOT_FOUND` | 会话 / 确认点 / 材料不存在 | 查询时，回给 A 显示 ERROR 态 |
| `E_NO_IMAGE` | 对 TEXT 材料要图，或图片已删 | `getAnchorImage` |
| `E_NO_TEXT` | 对图片（OCR）材料要原文：它没有可读全文，让用户自己看截图 | `getMaterialText` |
| `E_IMAGE_BROKEN` | 图片字节损坏 / 截断 / 空文件 / 根本不是有效图片：换一份即可，与环境无关 | ② 建 View 时（`MlKitOcrEngine`） |
| `E_OCR_UNAVAILABLE` | 图片能解开，但识别服务这一步失败（ML Kit 初始化 / 推理报错） | ② 建 View 时（`MlKitOcrEngine`） |
| `E_INVALID_ACTION` | 动作不在枚举内，或该点已关闭（已 `SKIPPED`/`CONFIRMED` 的点不能直接改别的状态，要改先撤销） | `recordAction` |
| `E_JOB_BUSY` | 当前已有核对任务，不能重复提交或结束正在核对的会话 | 提交、重跑、反馈、结束会话 |
| `E_SESSION_ENDED` | 会话已结束，历史仅可读 | 提交、读屏、反馈 |
| `E_OFFER_TIER_REQUIRED` | 还没有选具体档位，或会话没有可用的 current 报价 | `confirmOffer` / `getDecision` |
| `E_OFFER_CHANGED` | 所选 `offer_id + version` 已是旧版：不能拿旧价下单或继续对照 | `savePurchase` / `getDecision` / `comparePaid` |
| `E_PREFERENCE_UNAUTHORIZED` | 用户没有明确选择「以后提醒」，不能保存长期偏好 | `savePreference` |
| `E_STORAGE_FAILED` | 省赛快照写入失败；旧快照仍在，可重试 | `JourneyStore` 写盘 |
| `E_MODEL_NETWORK` | 连不上模型服务（DNS/TLS/连接失败）或其它非 2xx（5xx 等，message 带 HTTP 状态码） | `HttpModelClient` → `Pipeline` → `JobStatus.error` |
| `E_MODEL_TIMEOUT` | 模型调用超时（连接/读取/整体 timeout；HTTP 408/504） | 同上 |
| `E_MODEL_AUTH` | 模型鉴权失败（HTTP 401/403：key 错误、过期、无权限） | 同上 |
| `E_MODEL_QUOTA` | 模型余额/额度不足或被限流（HTTP 402/429） | 同上 |

`E_SCHEMA_INVALID` 仍只表示模型**输出**不合结构（含空内容、`finish_reason=length` 重试后仍截断）。
`HttpModelClient` 按上面的表把异常翻成 `EngineFailure(code)`；`Analyzer` / `SessionExtractionService`
把 `e.code` 原样写进 failure，`PipelineReport.failures` → `EngineApiImpl.codeOf` → `JobStatus.error`。
失败材料原文保留；恢复后 `retryAnalysis` 只重跑分析，不重复入库。

## 7. fixture（并行的前提）

`fixtures/used-camera/` 是一组完整**示例**数据：二手相机、个人卖家、三份材料（聊天树 / 商品页截图 / 卖家文字）。产品本身不限品类，选这台相机只是因为三份材料能演示「对不上」，换课程报价或装修报价同样成立。

| 文件 | 给谁用 |
|---|---|
| `session.json` | D、A：会话元数据 |
| `materials/*.bundle.json` | C：照这个写；D：读这个 |
| `views/*.view.json` | B：三份 View 样本，调提示词用 |
| `points/*.points.json` | B：期望输出的形状；D：解析与校验 |
| `findings.json` / `confirm_points.json` | D：比对与减法；A：详情页 |
| `summaries/ready.json`、`empty.json` | A：首屏两种状态 |
| `images/*.png`、`texts/*.txt` | A：`getAnchorImage` 与高亮 |

> `raw_path` 的写法有两种，别混：**运行期**一律是 `materials/<session_id>/<material_id>.<ext>`（相对引擎私有根，见 `docs/plan/待决问题.md` P18）；**fixture 里**是相对 `fixtures/used-camera/` 的路径（`texts/mt_0003.txt`、`images/mt_0001.png`），因为 fixture 是回放数据、没有会话目录。D 的 `ingest` 先按私有根解析、再按 bundle 所在目录解析，两种写法都能读；schema 只约束「非空字符串」。
>
> fixture 里的 `sha256` 是**占位串**（如 `c3d4e5f6…` 循环），不是真实字节的哈希。直接回放会被 `ingest` 判 `E_HASH_MISMATCH`——回放前删掉该字段，或干脆拿它当「哈希不符」的用例；真实哈希只在运行期由 D 算。

规矩：

- fixture **定版后不许随手改**；要改先改 schema，再改 fixture，再跑校验。
- fixture 里的 `sha256` 是形状占位，不是真实文件哈希；真实哈希由 D 在入库时算。
- 图片是脚本生成的占位图（`tools/make_fixture_images.py`），只为验证坐标与高亮，不是真实截图。

## 8. 改契约的流程

1. 改 schema（必要时升 `schema_version`）→ 2. 改 fixture → 3. 跑 `python tools/check_contracts.py` → 4. 当天通知下游：

| 改了什么 | 通知谁 |
|---|---|
| CaptureBundle | D |
| View | B（提示词吃的就是它） |
| point JSON | B 与 D |
| ConfirmPoint | A |

破坏性改动（删字段、改字段名、改枚举取值、改坐标基准、改必填性）**提前一周**说；加可选字段、加错误码、改文案当天说即可。

## 9. 校验脚本查什么

- 所有 JSON 能被对应 schema 校验通过；
- `View.material_id`、`points.material_id`、`confirm_point.anchors[].material_id`、`finding.refs[].material_id` 都能在 `materials/` 里找到；
- `quote` 是该材料 View 某个 `item.text` 的严格子串（归一化后）；
- `View.page_kind` 若填了，必须与材料的 `page_kind` 一致；
- `View.provenance` 缺省按 `OBSERVED`，填了必须与材料的 `provenance` 一致（B04）；
- 每个 `box` 在 0–100、面积 > 0；`kind=TEXT` 的 box 必须为 null；
- `summary.unconfirmed_count` 等于对应会话 `status=PENDING` 的条数；`has_more=true` 时必须大于 `items` 长度，否则必须相等；
- 摘要里的 `point_id` 都能在 `confirm_points.json` 找到，且状态为 `PENDING`；
- `anchors` 不超过 3 条，`severity / risk` 与对应 ConfirmPoint 一致。

## 10. schema v1.1（2026-11-30 定稿，实施中）

一个会话里放多个商品（`docs/plan/待决问题.md` P66；流程见 [`docs/plan/多商品分组与横向对照_功能流程_20261130.md`](../docs/plan/多商品分组与横向对照_功能流程_20261130.md)）落地为 **v1.1**。新增字段**全部可选**，旧数据不填照跑。

**JSON 契约三处**：

| 文件 | 新增字段 | 类型 | 缺省 | 说明 |
|---|---|---|---|---|
| `materials/index.json` | `product_key` | string，≤40，可空 | `UNGROUPED` | 材料归到哪个商品组 |
| `finding.schema.json` | `scope` | `INTRA` / `CROSS` | `INTRA` | 组内比对 / 跨组对照 |
| `confirm_point.schema.json` | `group_key` | string，≤40，可空 | 空 | 该确认点属于哪个组；空 = 未归类或跨组点 |
| `confirm_point.schema.json` | `scope` | `IN_GROUP` / `UNGROUPED` | `IN_GROUP` | 这条点的核对范围（P80）。`UNGROUPED` = 锚点全在未归类材料上，**没有分组约束**，A 必须显式标出；不拒绝不等于可以混进普通待办 |

**接口层两处**（不在 JSON schema 里，A 直接消费）：

- `MaterialInfo` 增 `title: String?`（组名展示用）、`groupKey: String?`（当前归属）；
- `ConfirmPoint` 增 `groupKey: String?`（空 = 未归类或跨组点；A 用来按商品分区待确认）；
- `ConfirmPoint` 增 `scope: String`（`IN_GROUP` / `UNGROUPED`）：锚点全落在未归类材料上时为 `UNGROUPED`。这类点**没有分组约束**，跨商品误报最容易从这里漏出来，A 要单独标出来（例如列表顶部一条「以下 N 条未归入商品，跨商品比较需人工复核」），不能混在普通待办里；
- `EngineApi` 增 `listGroups(sessionId)`、`setMaterialGroup(sessionId, materialIds, groupKey?)`（**批量**，`materialIds` 列表；`groupKey` 空 = 移入未归类）、`getGroupTable(sessionId)`。
- `ProductGroup` 必须是**带统计**的返回，否则三层目录的每一行都要额外查询：

  ```kotlin
  data class ProductGroup(
      val groupKey: String,          // 未归类固定 "UNGROUPED"，由 listGroups 追加在末尾
      val title: String,
      val materialCount: Int,        // 目录行「18 份材料」
      val pendingCount: Int,         // 目录行「2 件待确认」；未归类恒 0
  )
  ```

- `getGroupTable` 返回 `GroupTable`，六行固定顺序 `PRICE/SHIPPING/WARRANTY/RETURNS/DISPATCH/INVOICE`，每行 `cells` 与 `groupKeys` 同序。**空格子必须说清为什么空**：`value = null` 有两种完全不同的含义，混在一起就是事实错误（审查条目 E03）：

  | `status` | 含义 | A 的渲染 |
  |---|---|---|
  | `PRESENT` | 命中原文，`value` / `materialId` / `quote` 均非空 | 显示值，可点回原文 |
  | `ABSENT` | 这组材料**跑过分析**，但这一维确实没写 | 「材料里未见」 |
  | `UNANALYZED` | 这组材料**一份可用的 points 都没有**（模型还没跑） | 「未分析」，不可点 |

  `PRESENT` 的格子还带 `box`（`[l,t,r,b]` 百分比，与 points 同基准，E-01）：有坐标时 A 在证据页画出引用框；`null`（TEXT 材料，或模型没给坐标）时只显示文字、不画框。

  ```kotlin
  enum class CellStatus { PRESENT, ABSENT, UNANALYZED }

  data class GroupTable(
      val groupKeys: List<String>,
      val titles: List<String>,
      val rows: List<GroupTableRow>,
  )
  data class GroupTableRow(val dim: String, val cells: List<GroupTableCell>)
  data class GroupTableCell(
      val value: String?,        // PRESENT 时是该组写的原文值，其余为 null
      val materialId: String?,   // 出处材料，点格子回原文用
      val quote: String?,
      val box: List<Double>? = null,   // E-01：引用位置 [l,t,r,b]；null = 无精确坐标，别画框
      val status: CellStatus = CellStatus.UNANALYZED,  // 默认保守：漏传时说「未分析」，不误报「没写」
  )
  ```

  落盘/样例形式见 `schemas/group_table.schema.json` 与 `fixtures/used-camera/group_table.json`（snake_case），由 `tools/check_contracts.py` 交叉校验三件事：`PRESENT` 的 `quote` 必须真在该材料的 points 里、`box` 若非空必须与该处 points 的坐标一致；`ABSENT` / `UNANALYZED` 必须四项全空。

- `SessionInfo` 增两个带默认值的字段，首页会话目录据此显示「2 个商品 · 3 件待确认」，避免 A 对每个会话再调一次 `getAnalysisStatus`：

  ```kotlin
  data class SessionInfo(
      val sessionId: String,
      val title: String,
      val createdAt: Long,
      val endedAt: Long? = null,
      val groupCount: Int = 0,       // 商品组数，未归类不计
      val pendingCount: Int = 0,     // 待处理确认点总数
  )
  ```

**缓议**：P66 原计划的 `CaptureBundle.page_title`（C 填窗口标题）**本轮不加**——`AccessibilityTreeReader` 只读节点树，拿不到可靠窗口标题，树内标题由 engine 自己取；后续要加再走 §8。记入 `待决问题.md` P68。2026-12-03 复核：组名「全是商品」已按「engine 从树里抽标题」解决（`MaterialStore.titleOf` 现算，见 `待决问题.md` P71），`page_title` 仍不加。

**组名的口径（2026-12-03 补）**：`ProductGroup.title` / `GroupTable.titles` 是**展示用字符串**，由 engine 每次重算时从材料原文现算，**不落盘成独立契约字段、不参与校验**；`MaterialInfo.title` 同理。新增的 `EngineApi.renameGroup(sessionId, groupKey, title)` 只改 `groups.json` 里该组的 `title` 与 `source=MANUAL`，不改任何 schema，故 `schema_version` 不动。空标题时 A 显示「待命名 N」，不是「商品」。

**模型判组的结果也不是契约（2026-12-03 补）**：模型返回的 `{"groups":[{"title","material_ids"}],"ungrouped":[]}` 只在 D 内部流转，由 `engine/.../group/GroupingOutput` 解析校验后直接写 `index.json` 的 `product_key`；它没有 schema 文件、不进 `contracts/schemas/`，因此不升 `schema_version`。对外可见的仍然只有 `ProductGroup` / `GroupTable` 这两个已有结构。

落地硬要求：**旧数据必须照跑**（没有 `product_key` 就按 `UNGROUPED` 处理，不报错）；`check_contracts.py` 要对新字段做缺失与越界两类检查；`schema_version` 的 `const "1.0"` 改成 `enum ["1.0","1.1"]`，新旧双方都能读；按 §8 当天通知 B / C / D / A。

## 11. `SubmitItem.groupKey`（2026-12-08，不改 `schema_version`）

**这是 A 侧接口字段，不是 `CaptureBundle` 字段**：只在 `submitMaterials` 的入参里出现，不进 `contracts/schemas/`，fixture 与 `schema_version=1.2` 都不动。

- **语义**：`groupKey` 为 `null` / 空串＝会话级材料，照旧交给分组器（模型判组或规则兜底）；非空＝这份材料**直接落该商品组**，写 `index.json` 的 `product_key`、`product_key_source=MANUAL`，跳过分组器，也不覆盖已有组名。
- **按 item 生效**：同一批 `SubmitItem` 可以混合（有的带组、有的不带）；带多个不同 `groupKey` 也允许，各自落各自的组，不做「一个任务只能一个组」的限制。
- **建任务前逐项校验**：组不存在 → `E_NOT_FOUND`；`groupKey` 只有空白 → `E_INVALID_ACTION`。整批拒绝，不落库、不建任务。
- **重复材料**：同一份材料再次提交到同一组＝幂等复用；提交到另一组 → `E_INVALID_ACTION`（由 `MaterialStore.registerTracked` 直接抛）。
- **A 侧对应入口**：商品详情页「补充材料」；文字按 `USER_NOTE`、选图按 `OBSERVED` 传 provenance，并带上当前 `groupKey`。`EntryPoint` 的分享/选图/粘贴也分别显式传 `SHARED` / `OBSERVED` / `USER_NOTE`（B02 修复，2026-12-08）。
- **D 侧配套**：`VerifyPayload` 只把 `state=VALUE` 的点发给查证模型（`provenance=USER_NOTE` 的转述因此不会冒充对方承诺）；`session_groups.known` 也只由 `state=VALUE` 的格子生成（`CrossGroupTable.build(..., valueOnly=true)`）；`UNVERIFIABLE` / `MISSING` / `NONE` 不进查证输入。
- **提示词配套**：`prompts/extract.md` v1.11（USER_NOTE 照抽但降级，不整份返回空点）、`prompts/verify.md` v1.9（空 points 不表示「没写」）。
- **谁受影响**：A 要传 `provenance` 与 `groupKey`；B 只改提示词、无结构变化；C 不涉及。

## 12. Precaution 提示层（2026-12-13，不改四个接口、不动 `schema_version=1.2`）

`schemas/precaution.schema.json` 是 D → A 的提示层，回答两件事：**本次交易这类商品该看什么参数**（会话级 `session_dimensions`）＋ **本商品在这些参数上写了什么、没写什么、有什么问题**（每组 `groups[].checks`）。它**不是第五个判定接口**：

- 不进 `findings`、不产生 `CONTRADICTION`/`ABSENCE`，**不指控材料**（《项目约定》§3.7 补充）；
- 不计入 `has_more`、不影响首屏排序与「还有 N 件没确认」；
- A 单独一栏展示，与「待确认」视觉分开。

**结构**：

| 层 | 字段 | 内容 |
|---|---|---|
| 会话级 | `session_dimensions[]` | 本次交易这类商品该看的 3–5 个参数：`dim_id`（D 发号 `sd_0001`）、`name`、`why`（为什么看）、`ask?`（怎么问）、`source`（三档） |
| 商品级 | `groups[].checks[]` | 每个参数一条，`dim_id` 与 `session_dimensions` **一一对应**（D 校验器检查，schema 只约束 3–5 条）：`status`（`PRESENT` 材料已写 / `ABSENT` 没写 / `UNVERIFIABLE` 核不上）、`material_id`+`quote`（`PRESENT` 必填）、`box`（可空，D 按 quote 回查 points 补）、`actual_value`、`issue?`（有什么问题）、`requirement?`（用途门槛）、`external?`（按商品名搜到的外部标称，见下） |
| 商品级 | `groups[].checks[].external` | D 第二次调用（`task=external_params`，按商品名搜本品参数）得到的一条标称值：`value`（1–50 字）、`match`（`EXACT` 同型号 / `SERIES` 同系列）、`matched_title`（搜到的商品标题，1–60 字）、`source`（只允许 `SEARCHED`/`UNVERIFIED`，**禁 `COMMON`**）、`note?`。只展示「外部标称」，不覆盖材料值、不判矛盾、不进发现；对不上型号/系列的条目不生成 |
| 商品级 | `groups[].extra_checks[]` | 0–2 条本品特有参数（会话级清单里没有的，如接口型号、发票），带 `name`/`why`/`source` |

`groups[]` 与 `listGroups` 的组一一对应；「未归类」组只显示会话级清单、不展开商品级。

**模型输出与发号**：模型只给 `name`（会话级）与 `dim_name`（商品级，逐字等于 `session_dimensions[].name`）；`dim_id` 由 D 映射后发号（`sd_0001` 起），模型不写 `dim_id`。D 同时校验每组 `checks` 覆盖全部 `dim_id`，漏项丢弃该组。

**生成时机**：分析完成后两次调用。第一次全会话（会话级 `session_dimensions` + 各组材料覆盖）；第二次每组一次 `external_params`（先按组内材料认商品身份——品牌/系列/型号——再搜本品标称参数，映射回 `checks[].external`）。用途变更时重算。任一次搜索/抓取失败只降级（`source` 降 `COMMON`/`UNVERIFIED`、`external` 留空），不阻塞主流程。

**来源分三级**（对齐《项目约定》§8.1）：

| `source.kind` | 条件 | 展示 |
|---|---|---|
| `SEARCHED` | D 用 `/v1/tools/fetch` 抓到正文，且模型给的 `quote` 在正文里严格子串命中 | 「已核验」+ 链接 + 抓取时间 |
| `UNVERIFIED` | 有 URL，但正文没抓到 / quote 没命中 | 「未核验」+ 链接 |
| `COMMON` | 无 URL，模型常识 | 「模型常识」 |

`SEARCHED` 再分 `tier`：`OFFICIAL` 可写「官方要求/官方推荐」；`THIRD_PARTY` 只能写「有第三方资料称」，**不得冒充官方**。

**逐项展开的规则**：

- `checks` 必须覆盖 `session_dimensions` 的每个 `dim_id`，不能漏；材料完全没提也要给一条 `status=ABSENT`。
- `PRESENT` 必须带 `material_id` + `quote`：`quote` **只能从 `covered[].quote` 原样抄**（covered 由 D 从 points 带出，points 的 quote 已对 View 做过严格子串校验），D 再次核该材料 `View.items[].text` 的严格子串；`box` 可空，D 按 quote 回查 points 补坐标；核不上降 `UNVERIFIABLE`，A 按「没写」显示，不冤枉材料。
- `issue` 只写客观问题（「无发票，保修凭证可能不完整」），不写「别买」「这卖家不靠谱」。
- `extra_checks` 只在会话级参数没覆盖、但本品确有必看项时出现（如二手相机的接口型号）；条目也要带 `source`。

**外部标称（`check.external`）**：

- 先判断商品身份：模型从组内材料（`materials`：标题 + 原文开头）认品牌/系列/型号，再搜对应的规格页。
- 来源只能 `SEARCHED` 或 `UNVERIFIED`：`SEARCHED` 要 D 抓正文命中；核不上降 `UNVERIFIED`；无 URL 的 `COMMON` 一律丢弃（模型常识不能当「外部标称」展示）。
- 每条必须带 `match` 与 `matched_title`：有具体型号 → `EXACT`；只有系列 → `SERIES` 并在 `note?` 写「系列级，未确认具体版本」；材料里看不出品牌/型号 → **不输出**，宁可空着。
- 对不上具体型号/系列的条目（如别的品牌也叫 T5、品牌通用描述来自 G22 等其他型号）一律丢弃；空组在界面上提示「没有找到与本品型号/系列对得上的规格页」，不硬凑。
- `value` 只写搜索到的标称值（如「官方标称寿命 50 万次」），≤50 字；同款不同版本/批量差异写进 `note?`，并要求 `UNVERIFIED`。
- 展示位置在对应参数下（「外部标称 · …」+「同型号/同系列」标签 + 搜到的标题 + 来源标签），与「材料值」并列；**不替换材料值、不判矛盾、不进发现**。

**用途门槛**（`check.requirement`）：

- 输入是会话级 `use_case`（自由文本 + ≤5 个标签），空则不判；
- `required_*` 来自 `source`（官方优先，第三方也收，措辞随 `tier` 变）；
- `actual_*` **只取材料**（`status=PRESENT` 且带 `quote`）；材料没写 → `actual=null`、`verdict=UNKNOWN`；
- 结论只说「低于参考要求，可能不足以满足该用途」，**不说「别买」「建议买 X」**。

**落盘**：`reports/precautions/<session_id>.json`（一个会话一份，含会话级清单与各组展开）；不进判定链。`check_contracts.py` 已读 `precaution.json`（2026-12-13，d-engine 分支，待随代码合入 main）：schema 校验、`checks` 覆盖 `session_dimensions`、`PRESENT` 的 quote 子在对应 View、`box` 合法、`MEETS`/`BELOW` 必带 `actual_num`。

**谁受影响**：D 生成与接口；B 的 `insight.md`；A 两处界面；C 不涉及。

## 13. 省赛购买旅程 M1—M5（2026-12-22 落地，d-engine）

新数据只经 `EngineApi` 的 `JourneyModels.kt` 数据类交给 A；落盘在应用私有的
`journey/state.json`（`schema_version=1`），不把文件路径或 JSON 交给 A。不改既有接口①②③④的
schema 与版本。合成样例：
`fixtures/provincial/t1-course.json`（T1 网课闭环）、`fixtures/provincial/t2-unit-price.json`（T2 同口径比价、
无会话补录旧单与退款结清样例）、`t3-recharge.json`（T3 到账/首充待核）、`t4-pass.json`（T4 次卡周频次及缺日期反例）、
`m1-history-hint.json`（M1 购物前权益/重复提示及关闭历史反例）；`tools/check_contracts.py` 会验证 schema 与这些样例的数字/引用关系。

**同款多档先拆组。** `confirmOffer` 的版本链按 `(sessionId, groupKey)` 维护：同一个 `groupKey` 再选别的档位
只是同一 `offerId` 的新 `version`（旧版 `current=false`，不再参与并列差异）。所以要让 `getDecision` 里出现
「基础班 vs 进阶班」的 `DIFFERENCE`，两档必须分别是两个 `groupKey`（如 T1 样例的 `g_0001`/`g_0002`），
不能把同一商品组的两个档位当成两个候选。A 选档时先决定 group 归属，再调 `confirmOffer`。

### 方法与返回

| 方法 | 入参 → 返回 | 关键语义 |
| --- | --- | --- |
| `saveIntent(sessionId, IntentDraft)` | → `Intent` | 一个会话一份本次需求（用途/预算/必需条件/是否用个人历史）。只属于本次，不生成偏好。空用途或空预算可保存（用户跳过）。 |
| `confirmOffer(sessionId, groupKey, OfferDraft)` | → `Offer` | 没选 `selectedSpec` 报 `E_OFFER_TIER_REQUIRED`；同内容重叫返回原 `offer_id + version`；内容变了 version+1，旧版 `current=false` 仍保留。`sources[].quote` 必须是本会话材料原文的严格子串（`E_QUOTE_MISS`）。 |
| `listOffers(sessionId)` | → `List<Offer>` | 只列每个 `offer_id` 的 current 版本。 |
| `getDecision(sessionId, offerId?, offerVersion?, purchaseId?)` | → `Decision` | 不给 `offerId` 用该会话最近修改的 current 报价；没有报价报 `E_OFFER_TIER_REQUIRED`。`purchaseId` 有值时把 `comparePaid` 的结果或拒算原因放进 `comparison`。差异只拿**不同 `groupKey`** 的 current 报价比。`usePersonalHistory != false` 时追加 `ACTIVE_BENEFIT` / `REPEAT_PURCHASE` 历史提示；`deliveryKind=RECHARGE` 时追加 `RECHARGE_CREDIT` / `RECHARGE_BONUS_PENDING`；报价带 `passPlan` 时 `passEstimate` 给 T4 估算或拒算原因。 |
| `comparePaid(sessionId, offerId, offerVersion, purchaseId?)` | → `PriceComparison` | 只比本人授权历史实付与本次应付。`purchaseId` 为空时只自动找最近一条同 `comparisonKey` 的订单（含无会话补录旧单）；找不到返回 `暂无同口径历史订单`，不会拿无关品类订单兜底。金额用分；同币种、同可换算单位维度、同 `comparisonKey` 才计算，否则 `comparable=false` 且 `reasons` 非空、单位价字段全 null。仅当最后一条与退款有关的事件为 `refundMinor>0` 且 `refundSettled=false`（未结清）时拒算；已结清后按**净实付** `paidMinor − settledRefundMinor` 计算上次总价、单位价、总价差与涨跌幅，`previousTotalMinor` 也是净实付；净实付 ≤ 0 时拒算并写「该订单已全额退款，不能再比较单位价」。`settledRefundMinor` 取最后一条带 `refundMinor>0` 的退款事件金额（多次退款在新事件里填累计额，不累加旧事件）。 |
| `savePurchase(sessionId, PurchaseDraft)` | → `Purchase` | 只有用户明确确认已购才调用。必须引用 **current** 的 `offerId + offerVersion`（过期报 `E_OFFER_CHANGED`）。`requestId` 必填，同请求重试返回原 `purchase_id`；同 ID 改实付/报价版本报 `E_INVALID_ACTION`。 |
| `recordManualPurchase(ManualPurchaseDraft)` | → `Purchase` | M4 无会话补录旧单：`requestId` 必填幂等；`title` 必填（≤120 字），`paidMinor≥0`、`deliveryKind` 同枚举、`currency` 默认 CNY、数量/同口径键/期限/备注可选。落进同一份 `journey/state.json` 的 `purchases`：`manual=true`、`sessionId=""`、`offerSnapshot.groupKey="MANUAL"`、`sourceAvailable=false`、`evidence=[]`，`offerSnapshot` 由补录字段生成（`offerId` 不占正式报价号）。可 `getPurchase` / `appendOutcome` / `deletePurchase`、参与 `comparePaid` 与历史提示；删除时事件与派生偏好一并清理。同 `requestId` 改内容报 `E_INVALID_ACTION`。 |
| `listPurchases(sessionId? = null)` / `getPurchase(purchaseId)` | → `List<Purchase>` / `Purchase` | `sessionId=null` 列全部本人历史；默认按 `purchasedAt` 降序。 |
| `appendOutcome(purchaseId, OutcomeDraft)` | → `OutcomeEvent` | 追加履约事件，不改订单报价快照。`status`: PENDING / FULFILLED / DIFFERENT / SUPPLEMENTED；`provenance`: USER_NOTE / OBSERVED / SHARED；`requestId` 相同重试返回原事件。退款金额、补交付只是备注，不自动售后。 |
| `listOutcomes(purchaseId)` | → `List<OutcomeEvent>` | 按写入顺序列出该订单的事件。 |
| `deletePurchase(purchaseId)` | → `Unit` | 删订单及其全部履约事件，并删除 `sourcePurchaseId` / `sourceOutcomeId` 指向它们的长久偏好。 |
| `listPreferences(includeRevoked = false)` | → `List<Preference>` | 默认只给 `active && authorized`；`includeRevoked=true` 可看到已撤销。长期偏好跨会话生效。 |
| `savePreference(sessionId, PreferenceDraft)` | → `Preference` | 必须 `authorized=true`，否则 `E_PREFERENCE_UNAUTHORIZED`；必须能指回来源订单/事件；同一来源、条件、scope、提醒内容重复保存返回原偏好。`scope=ANY` 或某个交付方式（COURSE / PHYSICAL / ...）。**无会话补录旧单**（`sessionId=""`）或**原会话已删除的旧单**（`sessionId` 非空但会话不存在）只要 `draft.sourcePurchaseId` / `sourceOutcomeId` 能指回现存来源即放行，`Preference.sessionId` 保留调用方传入值；既无有效会话又无来源仍报 `E_SESSION_MISSING`，来源不存在报 `E_NOT_FOUND`。 |
| `revokePreference(preferenceId)` | → `Preference` | 只置 `active=false`、`revokedAt`/`updatedAt`，原始材料与订单事实不改；`getDecision` 每次从有效偏好重算。 |

旧 `EngineApi` 实现未覆盖这些方法时，默认返回 `E_INVALID_ACTION` 的「当前引擎不支持…」，
**不得用空列表伪装成功**。`EngineApiImpl` 已全部接入 `journey/JourneyService.kt`。

### 人工拆组、撤销与空组（2026-12-23 增补，P0-03）

- **最小调用顺序**：`createGroup(sessionId, materialIds, title?)` → 返回 `ProductGroup.groupKey`；
  迁移已有材料用既有 `setMaterialGroup(sessionId, materialIds, targetGroupKey?)`（`null` = 未归类）；
  读最新归属用 `getMaterials`（`MaterialInfo.groupKey` 为空即未归类）和 `listGroups`；
  `undoLastGroupChange(sessionId)` 撤销最近一次建组/改归属。
- **校验与幂等**：`createGroup` 的材料必须全在本会话且未删除（跨会话/无效材料 `E_NOT_FOUND`，
  写入前拒绝）；空列表 `E_INVALID_ACTION`；目标组必须是当前已有 group（存组表或仍有材料），
  否则 `E_NOT_FOUND`。同一材料集合（顺序无关）已在同一 MANUAL 组且该组无其他成员时，
  `createGroup` 返回原组，不新建第二个。无实际变化的 `setMaterialGroup` 不写盘、不覆盖撤销记录。
- **撤销记录**：组表、材料 `groupKey + productKeySource`、内部 `materials/<session>/group_edits.json`
  一起事务写入；每步失败回滚，不留半迁移。只保留最近一步；重建引擎后仍可撤销；撤销本身不产生
  新记录；第二次撤销回 `E_NOT_FOUND`。撤销按材料恢复原 `groupKey` 与 AUTO/MANUAL 来源，并移除
  本次新建的组；重算/模型归组永远跳过 MANUAL 材料，不覆盖人工拆组结果。
- **已有报价与空组**：拆组**不迁移、不删除、不改写**既有 `Offer`/`Purchase`/`OutcomeEvent`。
  非空旧组的 current 报价继续属于旧组；新组需单独 `confirmOffer`，不会自动复制旧价。
  `listGroups` 保留无材料旧组的记录（`materialCount=0`）；但 `listOffers`、`getDecision` 的差异
  来源、`comparePaid`、`savePurchase` 以及 `getDecision(offerId=null)` 都只看当前仍有 active
  材料的组，空组的旧 current 报价不再进入列表/对照/下单（从空组旧报价显式查询报
  `E_OFFER_CHANGED`）；给空组 `confirmOffer` 报 `E_NOT_FOUND`。撤销恢复材料归属后，旧
  current 报价自动重新生效；撤销记录不会修改报价历史与订单快照。
- **契约版本**：本轮只增 `EngineApi` 方法、服务端规则与内部撤销记录文件；`Offer`/`Purchase`/
  `OutcomeEvent`/`Decision` 数据类字段、7 份 JSON schema、枚举与 fixture 都不变，故不升
  `schema_version`、不改 fixture；`tools/check_contracts.py` 仍为 1006 项。
- **组号不回收（2026-12-23 复审返工）**：`GroupStore.nextKey` 除当前组表/材料归属外，还读
  `journey/state.json` 中本会话所有报价版本（含 `current=false`）和订单快照仍引用的
  `group_key`。撤销移除组表后这些旧键仍须跳过，人工 `createGroup` 与自动重算/模型 plan 共用
  同一分配；只读历史，不删改报价/订单快照。`materials/<session>/group_edits.json` 仍是内部
  文件，不改 schema 或契约字段。
- **人工拆分边界与回看（复审返工）**：MANUAL 材料不再作为后续自动续组的起点，被拆出的
  AUTO 成员留在自己的旧组。重算时相邻页接不上，只会在本轮已归的 AUTO 组里找「无明写冲突
  且按同一判据接得上」的唯一旧组（例如 002 进阶→001 基础→003 进阶 回到原进阶组）；无候选
  或多候选都不猜。**续组还要做整组冲突检查**：不只比前一页，组内任一成员已明确的档位、
  商家、区服与本页冲突就不能续（中间页没写档位时两档不能被焊成一组）；旧 AUTO 键复用与
  回看也过同一检查。人工拆分边界保持，真正新增、与 AUTO 成员同档相邻的页面仍沿 AUTO 链归组。
- **写入失败可见（复审返工）**：`GroupEditService.write` 的正常提交路径直接传播材料索引等
  异常；失败时回滚组表、材料归属与撤销记录。若回滚本身也不完整，抛 `E_STORAGE_FAILED`，
  message 与 suppressed 都带出失败原因。`createGroup` / `setMaterialGroup` /
  `undoLastGroupChange` 对同会话并发编辑串行化；撤销失败保留 `group_edits.json` 可重试。
- **空组跨重算保留（二次复审返工）**：`GroupRecord` 增内部可选 `keepEmpty`（`groups.json` 的
  `keep_empty`，缺省 false）。人工编辑把某组迁空后置 true；`ProductGrouper.assign` 与
  `applyPlan` 清理临时 AUTO 空组时跳过它（规则、模型、重启、撤销都保持原 `listGroups`
  `materialCount=0` 的空组约定，恢复材料时清回 false）；没有该标记的临时 AUTO 空组照旧
  清理。空组的 old current 报价仍不参与 `listOffers`/差异/下单，显式查询仍是
  `E_OFFER_CHANGED`。该字段是内部组表，不进 JSON schema 或 EngineApi 数据类型。

### 三个规则点

- **本次优先 / 偏好回流。** `getDecision.items` 已排好：`INTENT_CONFLICT`（超预算、用途门槛 BELOW、
  必需条件 ABSENT/UNVERIFIABLE，或原始 point 为 `NONE` 的明确否定）→
  `PREFERENCE`（只收 active、authorized 且 scope 匹配当前 `deliveryKind`；`ANY` 通吃）→
  `DIFFERENCE`（只拿本次会话同 `deliveryKind` 且能证明是同一购买目标的其他 current 报价比较：双方都写 `comparisonKey` 时必须相等，只有一方写不算证明；双方都没写时同标题，或把各自 `selectedSpec` 从标题里去掉后的商品主体相同且非空才算（「周末写作基础班/进阶班」→「周末写作」），不复用公共前缀或短词尾，无标题时不再凭档位词尾比较。按 `selectedSpec` 标明归属，不继承同款别的档位期限；每条差异只挂支持该字段的引文——价格要过数值边界、货币单位与「非赠/送/返/奖/满/减/省/折/优惠/券/抵」等优惠语境（「满300元减60元」的 300 门槛/60 减免不算应付），数量要独立数字 token 且单位紧跟——缺依据写「未附原文依据，可能为手填」）→
  `MISSING` / `ISSUE`（precaution 中材料未写/核不上/有问题）。`priority` 1–4 同序稳定；`items` 不截断，
  `hasMore=true` 表示超过默认首屏 3 条。`IntentDraft.usePersonalHistory=false` 时不展示偏好、不做历史对照，
  但不删除原始偏好。偏好是可解释的提醒，不改商品排名和事实。
- **价格复算。** 输入金额是分，数量是非负十进制字符串 × `quantityCount`；`UnitSpec` 只在同一单位维度
  换算（g/克/kg/千克 等质量、ml/毫升/l/升 体积；其余单位按原文精确同单位），不跨维度换算。
  单位价 = 金额 ÷ 总数量并按展示单位（千克/升/原单位）比较；展示两位小数、末步 `HALF_UP`；
  涨跌幅 = 单位价差 ÷ 上次单位价，差值与百分比都用未舍入的原值计算。`PriceCalculator` 把 `toBase` 与
  `displayFactor` 分开：g/克 = 1g，kg/千克/公斤 = 1000g，mg/毫克 = 0.001g（统一展示元/千克）；
  ml/毫升 = 1ml，l/升 = 1000ml（统一展示元/升）；其余单位只按原文精确同单位，不跨维度换算。
   上次单位价为 0、缺数量/单位/同口径键/币种、币种或口径不同、`usePersonalHistory=false` 一律拒算，
   不编一个 `0.00%`。订单存在未结清退款（按写入顺序最后一条与退款有关的事件为 `refundMinor>0` 且
   `refundSettled=false`）时同样拒算；追加 `refundSettled=true` 的已结清事件后按**净实付**
   （`paidMinor − settledRefundMinor`）恢复比价，全额退款（净实付 ≤0）仍拒算（见 §13.1）。
  `IntentDraft.requiredConditions` 的硬冲突与 `PRESENT` 否定的判定见下节；离线/无 `Precaution` 时只回传
  `intent` 原文给 A 展示，不把条件当作已满足，也不凭空报冲突。
- **版本与删除。** `offer_id` 稳定、`version` 递增；`Purchase.offerSnapshot` 是选中时的报价副本，
  后续报价出新版不改它。`deleteSession` 会删本次需求与报价，把该会话订单的 `sourceAvailable=false`、
  清掉 `offerSnapshot.sources` 与 `evidence`、保留自填的快照字段，并删除其事件凭据与依赖来源的偏好；
  `deletePurchase` 还会删事件与派生偏好。`journey/state.json` 采用同目录临时文件 + `sync()` +
  `ATOMIC_MOVE` 替换；读到坏 JSON / 更高 `schema_version` 抛 `E_SCHEMA_INVALID` 并停止写入，不覆盖旧文件；
  写失败抛 `E_STORAGE_FAILED`，旧快照保留。`deleteSession` 先写省赛快照：失败时会话、材料和其他索引都还没动，
  可重试，不会留下悬空引用。首版所有写为同一把 JVM 锁串行（单写者），不迁移旧会话为订单。
   跨存储「待清理标记」在首版单快照原子写下不适用。T4 次卡周频次估算见 §13.1（2026-12-24 落地）。

### Precaution 输入接线与 `PRESENT` 否定（2026-12-22 裁决，D → B）

依据 B 的 `省赛B提示词交接_20261222.md` §2 第 2、3 条。只加提示层输入字段，不改 `Precaution`
输出 schema、`status` 枚举、points schema 或 `journey` schema。D 的提示层输入 `buildPayload` 现在带：

- `groups[].covered[].state`：原始 point `state`（`VALUE` / `NONE` / `UNVERIFIABLE`；`MISSING` 仍不进 covered）。
- 顶层 `required_conditions`：该会话 `Intent.requiredConditions`；没有 Intent 时为 `[]`。
- `groups[].delivery_kind`：该组 current `Offer.deliveryKind`；没有 current 报价时为 `"UNKNOWN"`。

前两项读 `journey/state.json` 只读快照；读不到或损坏时退回 `[]` / `UNKNOWN`，不阻断提示层生成。
不改 Prompt 文件（归 B）；B 需在自己的 `insight.md` 输入说明中接入并升版本。
`required_conditions` 只用于让 B 挑维度、定优先级，不是事实；`delivery_kind` 的权威是 current 报价，
`state` 的权威是抽取层 point，B 不能另改。

   `getDecision` 的必需条件判定：`ABSENT` / `UNVERIFIABLE` 仍加 `INTENT_CONFLICT`；
`PRESENT` 只有在 check 的 `(material_id, quote)` 能于同一会话同一材料的原始 points 中找到
同引文点且匹配点全部为 `NONE` 时，才加 `INTENT_CONFLICT`（detail 写“材料明确否定”）。
同一句如“支持回放，不提供讲义”同时对应 `VALUE` 和 `NONE` 时，仅凭引文无法确定否定对象，不据此判冲突。`PRESENT` + `VALUE`
或找不到对应 point 不判冲突；**不按 `actual_value` / `quote` 的“不/无/仅”等字面猜**。
无 Precaution / 无命中维度不编冲突，只回传 intent 原文。仍不加 `N/A` 等新状态。

### 2026-12-24 全功能收口增量契约（D1 冻结）

本轮只**新增可选字段、新枚举值、新错误码和新方法**；已有字段、语义与既有 fixture 保持兼容，7 份 JSON schema 的
`schema_version` 不升（也不改既有 `journey/state.json` 的 `schema_version=1`，新增字段缺省按旧值读）。
`tools/check_contracts.py` 现为 **1070** 项检查（新增 `t3-recharge.json`、`t4-pass.json`、`m1-history-hint.json`
与 `t2-unit-price.json` 的 `manual_purchase` / `refund_outcomes` 样例）。

#### 1. P1-05 模型 / 网络错误码与分组来源

- `ErrorCode` 新增 `E_MODEL_NETWORK`、`E_MODEL_TIMEOUT`、`E_MODEL_AUTH`、`E_MODEL_QUOTA`（错误码含义见 §6）。
  `HttpModelClient` 的映射：连接失败 / DNS / TLS / 其余非 2xx（5xx 等）→ `E_MODEL_NETWORK`；超时（连接 / 读 / 整体，
  SocketTimeout / InterruptedIOException / HTTP 408 / 504）→ `E_MODEL_TIMEOUT`；401 / 403 → `E_MODEL_AUTH`；
  402 / 429 → `E_MODEL_QUOTA`；输出不是 chat/completions 形状、空内容、`finish_reason=length` 重试后仍截断、
  `Analyzer` 输出不合 points schema 仍为 `E_SCHEMA_INVALID`。message 保持「模型调用失败（…）」并带 HTTP 状态或异常摘要。
- `JobStatus` 末尾新增可选 `groupingSource: String? = null`，取值 `AI` / `RULE_FALLBACK` / `RULE_UNKNOWN` /
  `RULE_ONLY` / `NONE`（与 `PipelineReport.groupingSource` 同值），来自本轮报告；无 pipeline 报告时为 null。
  `RULE_FALLBACK` = 模型归组失败、已用本地规则；原文保留，恢复后 `retryAnalysis` 只重跑分析不重复入库。
  回退成功且无其它失败时 `state=DONE, error=null, groupingSource=RULE_FALLBACK`；模型调用失败同时进 `failures` 时
  `state=FAILED, error` 为第一个 `E_MODEL_*` / `E_SCHEMA_INVALID` 码。

#### 2. P1-04 · T4 次卡周频次

- `OfferDraft` / `Offer` 末尾加 `passPlan: PassPlan? = null`；JSON 字段 `pass_plan`。`PassPlan` 五个字段全可空：
  `remainingUses: Int?`（剩余次数，>0）、`remainingWeeks: String?`（剩余周数，>0 的十进制字符串）、
  `plannedPerWeek: String?`（计划每周次数，非负十进制字符串）、`startedAt: Long?`（起算日，毫秒时间戳）、
  `validUntil: Long?`（剩余期限的到期日，毫秒时间戳）。
- `Decision` 末尾加 `passEstimate: PassEstimate? = null`；JSON 字段 `pass_estimate`。仅当 `Offer.passPlan != null`
  时非 null。`PassEstimate{computable, reasons[], weekly_required?, planned_uses?, planned_remaining?, formula?,
  remaining_uses?, remaining_weeks?, planned_per_week?}`：
  `weekly_required = remainingUses ÷ remainingWeeks`；`planned_uses = plannedPerWeek × remainingWeeks`；
  `planned_remaining = remainingUses − planned_uses`（可为负，表示按计划不够）；全部 `BigDecimal`，中间 DECIMAL128，
  最后展示 `setScale(2, HALF_UP)` 并去尾零（如 `"2"`、`"2.67"`、`"-4"`）。
- **可算条件**：五个字段全部有效（剩余次数 >0，周数 >0，计划 ≥0，起算日 / 到期日都存在且到期日 > 起算日）。
  **缺起算日或剩余期限（缺 `remainingWeeks` 或 `validUntil`）一律 `computable=false`、`reasons` 非空且所有数字字段
  null**，不编频次；不合法数值同理。`formula` 为可展示过程（可算时）。
- 样例：`t4-pass.json`（8 次 / 4 周 / 每周 1 次 → `weekly_required="2"`、`planned_remaining="4"`；缺起算日、缺到期日
  两个拒算反例）。

#### 3. P1-04 · T3 充值专项条目

- `OfferDraft` / `Offer` 末尾加 `recharge: RechargeInfo? = null`；JSON `recharge`：
  `baseCredit: String?`（付费基础到账原文，如「600 点券」）、`firstTopUpBonus: String?`（首充/新用户赠送原文，
  如「60 点券」）、`bonusCondition: String?`（资格条件原文，如「仅新用户」；**未写明为 null → 待核**）。
- `getDecision` 在 `deliveryKind == "RECHARGE"` 且 `Offer.recharge != null` 时追加（priority 3）：
  - `RECHARGE_CREDIT`：`title="基础到账"`，detail 写「付费基础到账：<base>；实付 <金额>」。锚点取自能支持该值的
    `Offer.sources`（quote 含 base 或「到账」）。
  - `RECHARGE_BONUS_PENDING`：`title="首充赠送待核"`，detail 写「另有首充赠送：<bonus>；材料没有写明赠送资格…
    是否到账待核，请向商家确认」；有条件时写「资格条件：<condition>…是否满足资格、是否到账待核」。不合并为
    一个到账数、**不断言少发**、`suggestion` 只问首充资格与到账时间。锚点取含 bonus /「首充」/「赠」的来源。
  - 对充值，`getDecision` 过滤提示层中「运费 / 物流 / 发货 / 快递 / 配送 / 保修 / 质保 / 成色」维度；偏好仍按
    §13 的 `scope` 过滤（`COURSE` 范围偏好不会出现在充值）。
- 样例：`t3-recharge.json`。

#### 4. M4 无会话补录旧单、`refundSettled`

- 新方法 `recordManualPurchase(draft: ManualPurchaseDraft): EngineResult<Purchase>`（名字为冻结名）。
  `ManualPurchaseDraft{requestId, title, merchant?, selectedSpec?, deliveryKind="UNKNOWN", paidMinor, currency="CNY",
  quantityValue?, quantityUnit?, quantityCount=1, comparisonKey?, feeScope?, validity?, purchasedAt?, sourceOrderNo?,
  sourceLineNo?, note?}`；`title` 必填（≤120），`paidMinor≥0`，`deliveryKind` 同既有枚举，`currency` 3 位大写，
  `quantityValue` 同十进制规则。`requestId` 幂等：同内容重试返回原单，同 ID 改内容 `E_INVALID_ACTION`。
- 落盘为同一份 `journey/state.json` 的 `purchases`（**不新建独立文件**），新增 `Purchase.manual: Boolean = false`：
  补录时 `manual=true`、`sessionId=""`、`offerSnapshot.groupKey="MANUAL"`、`offerSnapshot.sources=[]`、
  `sourceAvailable=false`、`evidence=[]`；`offerSnapshot` 为补录时生成的独立快照（`offerId` 避让正式报价与旧快照）。
  补录订单进入 `listPurchases(null)`，不混入任何会话列表；`comparePaid` 可按 `comparisonKey` 自动选中或显式
  `purchaseId` 指定它；`appendOutcome` / `savePreference` / `getPurchase` 正常；`deletePurchase` 同样级联删除
  事件与派生偏好；`deleteSession` 不会碰它（`sessionId=""`）。
- `OutcomeDraft` / `OutcomeEvent` 末尾新增 `refundSettled: Boolean = false`；JSON `refund_settled`（outcome schema
  可选，缺省 false）。`comparePaid` 的退款拒算改为：按写入顺序（`createdAt`，同时间按 `outcomeId`）取最后一条与
  退款有关的事件（`refundMinor>0` 或 `refundSettled=true`）；若它仍 `refundMinor>0 && !refundSettled` → 拒算并写
  `该订单有退款记录，退款未结清前暂不比较单位价`；否则（无退款、或最后一条已 `refundSettled=true`，可以只追加
  结清事件而不带 `refundMinor`）恢复按规则比价。旧事件保留不改写。`OutcomeDraft.refundSettled=true` 且
  `refundMinor=null` 合法（标记结清），评审不得把它当负金额或新退款。
- **已结清后的净实付口径（2026-12-24 晚评审返工）**：`settledRefundMinor` = 最后一条带 `refundMinor>0` 的退款
  事件金额（多次退款在新事件里填累计额，不把旧记录金额重复累加；纯结清事件不带金额时沿用之前的退款额）。
  `netPaid = paidMinor − settledRefundMinor`；`PriceComparison.previousTotalMinor`、`previousUnitPrice`、
  `totalDeltaMinor`、`deltaPercent` 与 `formula` 都用净实付（`previousTotalMinor` 不再等于原 `paidMinor`）。
  净实付 ≤ 0（全额退款已结清）→ `comparable=false`，reason `该订单已全额退款，不能再比较单位价`；公式中写清
  「原实付 X、已结清退款 Y、净实付 Z」。剩余未结清退款仍按上一条拒算。
- **无会话 / 已删会话旧单保存提醒**：`EngineApiImpl.savePreference` 不再一律 `requireSession`。当
  `sessionId.isBlank()` 或 `sessions.exists(sessionId)==false` 时，只有 `draft.sourcePurchaseId` /
  `sourceOutcomeId` 至少一个非空才放行，并由 `JourneyService.savePreference` 校验来源订单 / 事件确实存在
  （来源不存在 `E_NOT_FOUND`）；两者都没有仍 `E_SESSION_MISSING`。`recordManualPurchase`（`sessionId=""`）
  与 `deleteSession` 后保留的旧单都能从订单详情页保存「下次提醒」；偏好按既有 scope / active / authorized 规则参与下一次
  `getDecision`。
- 样例：`t2-unit-price.json` 的 `manual_purchase`、`refund_outcomes`（一条未结清、一条已结清）。

#### 5. M1 购物前同类有效权益 / 疑似重复已购提示

`DecisionItem.kind` 新增两个值（priority 2，排在 `PREFERENCE` 之后、`DIFFERENCE` 之前）：

- `REPEAT_PURCHASE`（title「疑似重复已购」）：存在**其他会话**的历史订单（含无会话补录），同 `deliveryKind`，
  同目标（双方 `comparisonKey` 非空且相等，或 `sameOfferTitle` 判同款），且同 `selectedSpec`。
- `ACTIVE_BENEFIT`（title「已有同类有效权益」）：同 `deliveryKind`、同目标但 `selectedSpec` 不同，旧订单
  `validity` 非空且按购买时间 + 可解析期限（N 天/周/月/年；永久/长期/终身）未过期（解析不到期限则交用户核对）；
  旧订单有 `refundMinor>0` 或已过期时不产生。
- 两者均须 `Intent.usePersonalHistory != false`（缺省 intent 沿用 true）；**`usePersonalHistory=false` 时一条都不出**，
  不写盘、不改原始事实，重新打开后从当前 intent 重算。最多最近 3 条（按 `purchasedAt` 降序）。
- 每条带 `relatedPurchaseId`（新可选字段 `related_purchase_id`，指向旧 `purchase_id`，A 可跳转旧单）与可用原文
  `anchors`（旧快照 `sources` + `evidence`，`sourceAvailable=false` 时为空）。不改变订单、偏好和排名。
- 样例：`m1-history-hint.json`（同款不同档 → `ACTIVE_BENEFIT`；同档位 → `REPEAT_PURCHASE`；`decision_history_off`
  的 `items=[]`）。
