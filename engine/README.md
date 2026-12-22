# engine · D 的接口层

把字节变成判断：落盘、算哈希、去重、按会话组装全部材料、一次调模型读全量、严格子串校验、比对出确认点，最后按 `EngineApi` 给 A 接口④全量（清单见 `contracts/README.md` §3，全部包在 `EngineResult` 里）。

**只传数据，不传行为。** D 不调 C 的方法，A 不读 D 的文件。

## 省赛 M1—M5：购买旅程（2026-12-22 已落地，d-engine）

新代码在 `engine/src/main/kotlin/com/emptor/engine/journey/`：

- `JourneyStore.kt` — `journey/state.json`（schema_version=1）的读取、原子替换写；
  读坏或版本更高抛 `E_SCHEMA_INVALID` 且不覆盖，写失败抛 `E_STORAGE_FAILED`。
- `JourneyService.kt` — 意图、报价版本、订单快照、履约事件、偏好、决策排序与价格复算；
  所有写方法串行（`@Synchronized` 单写者）。
- `PriceCalculator.kt` — 同口径单位价纯计算：`toBase` / `displayFactor` 两步换算（g/kg/mg、ml/l），
  中间值不舍入、最后展示两位小数，差值与涨跌幅用原值算。
- `api/JourneyModels.kt` — A 可见的 `Intent` / `Offer` / `Purchase` / `OutcomeEvent` / `Preference` /
  `Decision` / `PriceComparison` 及 `*Draft` 入参。

`EngineApiImpl` 新增：`saveIntent`、`confirmOffer`、`listOffers`、`getDecision`、`comparePaid`、
`savePurchase`、`listPurchases`、`getPurchase`、`appendOutcome`、`listOutcomes`、`deletePurchase`、
`listPreferences`、`savePreference`、`revokePreference`。语义、错误码与样例见
[contracts/README.md](../contracts/README.md) §13，样例在 `contracts/fixtures/provincial/`。
`JourneyApiTest` 覆盖 T1 全流程、跨重启偏好、版本/幂等/删除、T2 单位价与拒算。

**2026-12-22 D 对 B 交接 §2 裁决：** `PrecautionService.buildPayload` 的输入新增
`covered[].state`、顶层 `required_conditions`、`groups[].delivery_kind`（只读 Journey 快照，读不到降级）；
`JourneyService.getDecision` 对 `PRESENT` 的必需条件只在原始 point `state == NONE` 时判
`INTENT_CONFLICT`，不按 `actual_value` 字面猜，不加新状态。详见
[省赛 D 对 B 交接裁决](../docs/plan/省赛D对B交接裁决_20261222.md)与 contracts/README.md §13。

## 从材料到确认点：六步（③ 起是会话级）

| 步 | 输入 | 产出 | 关键约束 |
|---|---|---|---|
| 1 ingest | CaptureBundle | `material` 行（`STAGING`） | sha256 8 KB 流式；同会话去重；20 MB 上限 |
| 2 view | 图片 / 文本 / 节点树 | `View` | 三种形态收敛成同一结构，下游只认 View |
| 3 analyze | 会话全部 View（`materials[]`） | point JSON（一次多材料） | 用 B 的 `prompts/extract.md`；按 `material_id` 拆分落盘，JSON Schema 强约束 |
| 4 verify | points | 通过 / 丢弃 | **纯代码**：按 `material_id` 回锚，quote 严格子串、box 合法、措辞合规 |
| 5 compare | points + 抓取正文 | `findings` | 矛盾 / 缺席 / 偏差 / 对不上；结论停在「对不上」 |
| 6 present | findings + 画像 | `ConfirmPoint[]` | 减法；一条结论至少一个锚点 |

## 送模型的数据（2026-12-08 P84 已落地；2026-12-09 加图片策略与预算）

抽取阶段不再逐份材料调用：同一会话一次 payload，`materials[]` 按 `seq` 排列，每项带 `view` / `page_kind` / `provenance` / `truncated` / `image_index`；模型一次返回 `{"materials":[{material_id,page_kind,points,unreadable}]}`，D 按 `material_id` 回锚、逐份过 `points.schema.json`，再拆回各自的 `points.json`。实现见 `analyze/SessionExtractionService` 与 `Analyzer.extractBatch`。

- **只送还没出点的材料**：补一页不会把全会话重算一遍；已有点的材料直接复用。这是当前的去抖口径，自动读屏每页触发也不会变成 O(n²) 次模型调用。
- **截图与多图**：`ImagePrep` 的准备结果分四种——`SEND`（发）、`SUPPRESSED`（有图但遮盖未实现，只送文本）、`MISSING`（允许发但取不到图，调用方在 `SEND` 失败后补）、`NONE`（本来没图）。`IMAGE` 与带 `screenshot_path` 的 `A11Y_TREE` 才有图；批量路径统一压到长边 1024（单材料路径仍 1600），`HttpModelClient.extractPointsWithImages` 按 `materials[].image_index` 顺序发多张图。**`sourceOf` 不再返回 `maskedPath`**：那是 `.masked.view.json`，不是图片。
- **预算与切分**：单批 4 份材料 / 4 张图 / 2 MB 图 / 6 万字；超了就切下一批。`token_estimate` 按 `chars/2 + 图片数×1500` 估，不再把图当零。`maxTokens` 默认 24576。某一批失败只丢这一批，其余批照常落盘；失败原因进 `PipelineReport.failures`。
- **manifest**：每轮写 `materials/<session>/payload-manifest.json`，含 `all_material_ids` / `sent_material_ids` / `failed_material_ids` / `suppressed_material_ids`（遮盖开启主动不发图）/ `missing_image_material_ids`（真缺图）/ 每批 `chars`、`token_estimate`、`images`、`image_bytes` 与降级说明；摘要同时并进 `JobStatus` 的 notices。
- **truncated / unreadable**：`truncated=true` 随材料进 payload，并提示模型「没看到的部分不要写成 MISSING/NONE」；`unreadable` 出点后随 `VerifyPayload` 一起给 ④，避免把「看不清」当「没写」。
- **模型参数**：`maxTokens` 默认 24576（8192 → 16384 → 24576），截断仍由 `HttpModelClient` 翻倍重试到 32768。
- **测试期遮盖**：`ProductionEngine` 的 `TEST_PERIOD_UNMASKED=true` 时 `OutboundMasker` 原样放行、不再拦截；规则、单测与 `masked` 落盘格式都保留。改回 `false` 后 `allowRawImages=false`：读屏/图片材料只送文本，等图片遮盖实现再放开。
- **points schema 不变**：多材料只是传输层的包装，落盘仍单材料一份；`contracts/` 与 fixture 未动，`check_contracts` 仍 530 项。

D 侧任务与验收见 [`team/D-接口层/README.md`](../team/D-接口层/README.md) 的 2026-12-08 P84 节；口径见《分工》v0.6 §2 / §8。

## 第 7 步：分组（2026-11-30 起；2026-12-03 起挪到 ②–⑥ 之后，由模型判组）

**顺序**：`Pipeline.run` 现在是 ② 建 View → ③ 出点 → ④ 查证 → ⑤ 减法 → **⑥ 归组**。理由是「哪几页是同一个商品」得先看过内容才能判；先分组再核对，模型在分组时还没看过页面，只能靠页面骨架硬猜（2026-12-03 用户提出，P72）。

**分工**：

| 谁 | 干什么 |
|---|---|
| 模型（`group/AiGrouper`） | 看每份材料抽点后的摘要，直接给出「哪几份是一组、这组叫什么」：`{"groups":[{"title","material_ids"}],"ungrouped":[]}` |
| 代码（`group/GroupingOutput`） | 校验：材料号必须真实存在、每份只进一组、组名截 24 字、空组丢弃；编造的 id 一律丢并计数 |
| 代码（`group/ProductGrouper.applyPlan`） | 落盘：`MANUAL` 归属不动、AUTO 组 key 优先复用旧值、空组名用材料标题补、没被模型提到的材料保持原归属 |

模型输出不合规（无 JSON、全是编造 id、空方案）→ `Pipeline` 记 `group: …` 到 `failures`，**并退回纯规则分组**，用户不会看到「一个商品都没有」。

**兜底与过渡**：

- 没配模型（本机没 key）→ 直接走 `ProductGrouper` 的纯规则，六步链路照样跑完；
- ④ 查证前会先用纯规则补一次归属（不调模型、不落最终结论），只为让 ④ 的跨组硬过滤有 `product_key` 可拦；最终分组以 ⑥ 的模型结果为准。

**纯规则 `ProductGrouper` 的判据**（也是模型不可用时的答案）：同 app 连续采集 + 时间相邻是强信号、页面框架锚点次之、标题弱、价格只做量级；三档结果——**新商品组 / 并入已有组 / 未归类（`UNGROUPED`）**，默认「宁可拆开也不合并」。组内照常跑 ②–⑥，跨组只由 `group/CrossGroupTable` 按维度拼一张对照表、**不调模型**。

- 归组结果写 `materials/index.json` 的 `product_key`；未归类材料不参与 ⑤ 的跨材料比对。
- 抽点阶段要先剔除推荐位 / 广告位（`mt_0006` 回归：联想商品页不能抽出「iPhone 17 Pro、￥7991」）。
- 三档判定与正确率策略见 [待决问题 P66 / P68](../docs/plan/待决问题.md)，用户流程见 [功能流程 md](../docs/plan/多商品分组与横向对照_功能流程_20261130.md)。

**组名从哪来（2026-12-03 起）**：`MaterialStore.titleOf(material)` 现算，不落盘、不是契约字段。淘宝详情页的商品标题在无障碍树的 `desc` 而不是 `text`，所以 `A11Y_TEXT` 两个字段都抓（上限 80 字），再走四步：

1. `cleanTitle`：去标记与促销前缀、在第一个 `¥` / `元` 处截断、去掉「6人付款」尾巴、压空白；
2. 过滤：`TITLE_NOISE`（返回、视频窗口、相册、价格说明、评价摘要、规格表头、服务承诺等真机实测词）、`SPEC_FIELD`（`CPU:xxx`）、`DECORATED`（整串带引号）、纯数字；
3. `scoreTitle`：命中型号 +10、含数字 +4、长度 6–24 +4、≥3 个 ASCII 字母 +1、含逗号 −3；最高分 < 4 返回 `null`；
4. `normalizeTitle`：`iPhone17` → `iPhone 17`、`Y7000P` → `y7000p`；认不出型号但整串干净时保留整串。

`ProductGrouper` 里 `SOURCE_AUTO` 的组名**每次重算都按本组第一条干净标题刷新**（修掉「超级立减1%省」这类历史脏名永久残留），`SOURCE_MANUAL` 不动。抽不到就留空，界面显示「待命名 N」，允许用户改名——不拿品牌词硬猜。详见 [P71](../docs/plan/待决问题.md)。

## 目录

```text
engine/src/main/kotlin/com/emptor/engine/
  store/     MaterialStore.kt     material 表、sha256、去重、seq、落盘
             SessionStore.kt      会话表、读屏开关（材料必须挂在已有会话下）
             JobStore.kt          送料任务表：QUEUED / RUNNING / DONE / FAILED
             BundleMeta.kt        接口① 的内部数据类 + 枚举
             BundleJson.kt        CaptureBundle 读写的结构校验
             EngineFailure.kt     十个错误码，引擎内部只抛这一个异常
  analyze/   ModelClient.kt       模型调用的接口（extract / verify 两条）
             ModelConfig.kt       端点 / key / 模型名（从 BuildConfig 读，缺省空串）
             HttpModelClient.kt   OpenAI 兼容实现：OkHttp + temperature 0 + json_object
             TextSource.kt        读提示词与 schema 的抽象（assets / 目录两实现）
             PromptRepository.kt  extract.md / verify.md / confirm_points.md
             SchemaRepository.kt  points / view / session_summary / confirm_point
             SchemaValidator.kt   JSON Schema 子集校验器（不引第三方）
             PointsDoc.kt         接口③ 的数据结构 + 去重 + 序列化
             Analyzer.kt          View → 点：调模型 + 过 schema + 重试一次
             AnalysisService.kt   ②建 View → ③出点 → 落到材料旁边
             SessionExtractionService.kt  ③ 会话级：多材料一次送、切批、manifest、拆分落盘
  verify/    CitationValidator.kt 引用校验器（不许出现模型调用）
             Verifier.kt          ④ 的判官：四类结论的硬规则
             VerifyModels.kt      候选 / 出处 / Finding / verify_input 的内存形态
             VerifyService.kt     ④ 编排：点 + 白名单正文 → 候选 → 校验 → findings.json
             FindingsStore.kt     findings.json 读写（重跑标 SUPERSEDED，不覆盖历史）
             Allowlist.kt         读 tools/allowlist.txt
  compare/   CompareModels.kt      ⑤ 的画像信号与草稿结构
             ConfirmRules.kt      ⑤ 的判官：锚点必须来自 ④、≤10 条、同维度同出处才合并
             ConfirmPointsStore.kt confirm_points.json 读写 + cp_ 续号
             SummaryBuilder.kt    首屏摘要（只数 PENDING，>10 折叠 3 条）
             CompareService.kt    ⑤ 编排：findings → 模型 → 判官 → 落盘
  outbound/  PageFetcher.kt        ⑥ 抓取：白名单（每一跳）/ 512 KB / 只收网页 / 哈希算原始字节
  pipeline/  Pipeline.kt           ⑥ 串链：② → ③ → ④ → ⑤ 一条 job 跑完，报告落盘
  privacy/   Redactor.kt           敏感串规则（手机/身份证/银行卡/座机/邮箱/长数字），等长 █ 遮盖
             OutboundMasker.kt     出站两道闸：prepare() 遮 View 并落遮盖副本；assertClean() L3 拦截
  view/      ViewDoc.kt            接口② 的数据结构 + 对齐规则 + 序列化
             TextViewBuilder.kt     TEXT：一行一条，box 恒 null
             A11yViewBuilder.kt     A11Y_TREE：读屏树先序压平，保留 vid / depth
             OcrEngine.kt           图片取字的接口（单测注入假实现）
             MlKitOcrEngine.kt      ML Kit 中文识别实现
             ImageViewBuilder.kt    IMAGE：OCR 行 → items
             PageKindJudge.kt       页型判定（PAYMENT > CHAT > PRODUCT > OTHER，判不出就是 OTHER）
             ViewBuilder.kt         入口：按 source_kind 分发三条路径
  api/       EngineApi.kt          A 侧接口 + ConfirmPoint + EngineResult + JobSkip
             EngineApiImpl.kt      接口④ 实现（会话 / 送料 / 材料 / 任务 / 确认点均已真实现）
engine/src/test/kotlin/com/emptor/engine/store/MaterialStoreTest.kt   纯 JVM 单测（17 例）
engine/src/test/kotlin/com/emptor/engine/view/                       ② 的单测（21 例，含页型判定）
engine/src/test/kotlin/com/emptor/engine/analyze/                    ③ 的单测（30 例）
engine/src/test/kotlin/com/emptor/engine/verify/                     ④ 的单测（42 例）
engine/src/test/kotlin/com/emptor/engine/compare/                    ⑤ 的单测（23 例）
engine/src/test/kotlin/com/emptor/engine/outbound/                   ⑥ 抓取（10 例）
engine/src/test/kotlin/com/emptor/engine/pipeline/                   ⑥ 串链（6 例）
engine/src/test/kotlin/com/emptor/engine/privacy/                    出站遮盖（9 例）
engine/src/test/kotlin/com/emptor/engine/api/                        接口④（AnchorImage 4 例 + 取全文/listPoints/摘要 6 例）
```

**2026-11-18 实测**：`:engine:testDebugUnitTest` **172 例（0 失败、2 例真模型默认跳过）**。

## 圈① 进度（2026-11-12，代码在 `d-engine`）

**2026-11-16 23:05 实测**：`:engine:testDebugUnitTest` **59 例全过**（12 例 ingest ＋ 17 例 view ＋ 30 例 analyze）（JDK 17 ＋ AGP 8.7.3 ＋ Gradle 8.9，跑法见 `docs/plan/工程初始化.md` §7）。首次真编译还揪出两个从未被编译暴露的错：`ModelClient` 的 KDoc 里 `prompts/*.md` 触发 Kotlin 嵌套块注释、`MaterialStore` 漏声明 `indexFile`。整包 `:app:assembleDebug` 也已在本机跑通。

| 能力 | 实现 | 验收点 |
|---|---|---|
| sha256 | 8 KB 流式 `MessageDigest`，禁 `readAllBytes` | 单测用 `"abc"` 公开向量 |
| 落盘 | `<rootDir>/materials/<session_id>/<material_id>.<ext>`，元数据同目录 `.bundle.json` | 单测断言 raw／bundle／`index.json` |
| 去重 | 同会话 sha256 命中返回已有材料；跨会话不判重 | 两个单测分别覆盖 |
| seq | 按会话各自从 1 递增 | 单测覆盖 1,2,3 |
| 错误码 | 会话缺失 / 超 20 MB / 哈希不符；超限不留半截文件 | 单测覆盖三条 |
| A 送料 | `submitMaterials` → `stageText` / `stageImage` → 同一 `register` | 待装机验（需 Android 运行时） |
| 两道闸 | `masked = 1` 无 `masked_path` → `E_MASK_INCOMPLETE`；TEXT 且 `truncated = true` → `E_TRUNCATED` | 3 例单测（缺遮盖件、有遮盖件放行、截断正文拒收） |
| 状态机 | `promote()` 把 STAGING 提到 PROMOTED，幂等，已删除的报 `E_INVALID_ACTION`；②③ 成功且 job 不失败才提升 | 2 例单测（翻转＋幂等、未知材料 NOT_FOUND） |
| C 送料 | `ingestPending()` 扫 `materials/<session_id>/*.bundle.json` 逐条 `ingest`；触发点 `submitMaterials` 与 `getMaterials` | 3 例单测：入库、幂等、坏包跳过 |

未做：Room 索引（P15）、pHash 近似去重、真机 OCR 回放 `mt_0002`（P20）。`E_TRUNCATED` / `E_MASK_INCOMPLETE` 已于 2026-11-18 接上（见上表两道闸），`PROMOTED` 也随 `promote()` 启用。

数据表（Room，单数小写）：`material` / `point` / `finding` / `user_event` / `export_pkg`，外加一张 `dup_counter` 计数表。字段以 `contracts/schemas/` 与《项目约定》4.1 为准。

## A 侧接口（全部包在 `EngineResult<T>` 里）

```kotlin
createSession(title): String                                  // 用户点「新建会话」才调
deleteSession(sessionId): Unit                                // 硬删整笔交易（不可恢复）
setScreenRead(sessionId, enabled)                             // 读屏开关，默认关
getMaterials(sessionId): List<MaterialInfo>                   // 按 seq 升序
getSessionSummary(sessionId): SessionSummary                  // 未确认条数 + 前几条
getPointDetail(pointId): ConfirmPoint                         // 结论 + 三条以内出处
listPoints(sessionId): List<ConfirmPoint>                     // 全部确认点（「查看全部」用，不折叠）
getMaterialText(materialId): String                           // TEXT/A11Y 原文；IMAGE 回 E_NO_IMAGE
getAnchorImage(materialId, box?): AnchorImage                 // 图路径 + 矩形（TEXT 无坐标）
submitMaterials(sessionId, items: List<SubmitItem>): String   // 立刻回 jobId，解析异步
recordAction(pointId, action): ConfirmPoint                   // 确认 / 跳过 / 误报 / 补充
getJobStatus(jobId): JobStatus                                // QUEUED / RUNNING / DONE / FAILED
                                                              // + skipped[] / truncated[]：DONE ≠ 全分析到
```

- 返回壳只有两种：`EngineResult.Ok(data)` 与 `EngineResult.Err(code, message)`；A 不接异常。
- 状态只有四个：`LOADING / EMPTY / ERROR / READY`；`LOADING` 与 `ERROR` 是 A 的界面状态，不放进返回体。
- `SubmitItem{kind, uri?, text?, trigger}`：粘贴给 `text`，选图/分享给 `uri`；**D 负责落盘与哈希**，落盘由 D 自己实现（不调 C 的类），产出的 CaptureBundle 与 C 同格式。
- 放在 `api/EngineApi.kt` 的类型就是 A 能看到的全部；改这里等于改接口④，要通知 A。

## 落盘与哈希（照《技术框架》S1 / S3）

- 路径：`filesDir/materials/<session_id>/<material_id>.<ext>`，元数据是同目录的 `<material_id>.bundle.json`；按会话分目录，删除与导出以会话为单位。用户主动删除整笔交易为硬删：先拒绝有处理中任务的会话（`E_JOB_BUSY`），再清 `jobs.json` 行、`index.json` 行与 `materials/<session_id>/`、`views/<session_id>/`、`reports/materials/<session_id>/`、`product-capture/materials/<session_id>/`、`reports/precautions/<session_id>.json` 与 `<session_id>.use_case.json`，最后删 `sessions.json` 行；不可恢复、不留计数（见 `docs/plan/待决问题.md` P90）。
- 哈希：`InputStream` 8 KB 缓冲 + `MessageDigest("SHA-256")` 同步喂，一遍读完成两件事（算哈希 + 拷字节）；不许 `readAllBytes()`。
- 去重：同会话 `sha256` 命中即丢——`ingest` **不报错**，返回已存在的那条 `Material`，字节不落第二份；pHash 汉明距离 ≤ 8 标 `near_dup_of`（第二步）；**跨会话不判重**，索引不加 UNIQUE。
- 单文件 20 MB 以上拒绝（`E_TOO_LARGE`）；`content://` 必须复制字节，绝不存 URI。
- 时间：`captured_at` 存采集时刻；`file_created_at` 有就存；排序一律用 `seq`，不依赖设备时钟。
- 会话：材料只能挂在 `SessionStore.create` 建出来的会话下，`session_id` 不认识就报 `E_SESSION_MISSING`，材料侧**不许顺手建会话**。
- `raw_path` 解析两条都支持：先当私有根相对路径找（入库后的状态），找不到再当 bundle 文件所在目录的相对路径（C 还没入库时）。入库后统一改写成 `materials/<session_id>/<material_id>.<ext>`。
- 索引：`filesDir/index.json`（材料）与 `filesDir/sessions.json`（会话）先当 JSON 快照用，第二步原位换 Room，`MaterialStore` / `SessionStore` 的公开签名不变。
- 删除：用户主动删除会话（`deleteSession`）按硬删处理；不存在回 `E_SESSION_MISSING`，活跃任务回 `E_JOB_BUSY`；`EngineApiSessionTest` 覆盖全量清理与他人会话保留。

## 校验器（verify/，不允许出现模型）

| 检查 | 判据 | 失败 |
|---|---|---|
| 材料存在 | `material_id` 在库且 `state=PROMOTED` | 丢弃 |
| 原文真实 | `quote` 在 View 文本归一化后**严格子串** | 整条丢弃，`rejected_ref++` |
| 坐标合法 | `box` 在 0–100，面积 > 0 | 丢弃 |
| 外部出处 | 快照存在且 quote 能命中 | 标「未核验」，不进证据链 |
| 措辞合规 | 不含 `prompts/rules/banned_words.txt` 里的词 | 整条丢弃并记录 |

归一化只允许两种：去空白、全半角统一。**不做编辑距离**——「包邮」和「不包邮」只差一个字。

## 错误码

`E_SESSION_MISSING` / `E_TOO_LARGE` / `E_HASH_MISMATCH` / `E_TRUNCATED` / `E_MASK_INCOMPLETE` / `E_QUOTE_MISS` / `E_SCHEMA_INVALID` / `E_NOT_FOUND` / `E_NO_IMAGE` / `E_INVALID_ACTION`，抛在哪一步见 `contracts/README.md`。

## 接口④ 当前实现状态（2026-11-12，圈① 完成）

| 方法 | 状态 | 说明 |
|---|---|---|
| `createSession(title)` | ✅ 真实现 | `ses_yyyyMMdd_xxxxxx`，只在 A 点「新建会话」时调 |
| `setScreenRead(sessionId, enabled)` | ✅ 真实现 | 会话不存在报 `E_SESSION_MISSING` |
| `getMaterials(sessionId)` | ✅ 真实现 | 按 `seq` 升序，`STAGING` 也返回（A 负责显示「处理中」） |
| `submitMaterials(sessionId, items)` | ✅ 真实现 | 立刻回 `jobId`，落盘在 IO 域里跑；`TEXT` 要 `text`、`IMAGE` 要 `uri`，其余报 `E_INVALID_ACTION` |
| `getJobStatus(jobId)` | ✅ 真实现 | `DONE` = **材料已全部入库**（分析接入后语义前移，见待决问题 P18） |
| `getAnchorImage(materialId, box?)` | 🟡 半实现 | 返回图片绝对路径；`rect` 一律 null，像素矩形等 ② 拿到真实宽高；`TEXT` 报 `E_NO_IMAGE` |
| `getSessionSummary(sessionId)` | 🟡 半实现 | 恒返回 `EMPTY`（还没有确认点，这是诚实状态不是占位数字） |
| `getPointDetail(pointId)` | ⬜ 等 ②–⑤ | 报 `E_NOT_FOUND` |
| `recordAction(pointId, action)` | ⬜ 等 ③–⑤ | 报 `E_NOT_FOUND` |

`:app` 侧的接线只有两行：

```kotlin
val engine: EngineApi = EngineApiImpl(
    rootDir = File(context.filesDir, "engine"),
    uriReader = UriReader { uri ->
        context.contentResolver.openInputStream(Uri.parse(uri))?.use { it.readBytes() }
    },
    scope = applicationScope,   // 不要传 viewModelScope：旋转屏幕会把送料任务杀掉
)
```

## 接口② View 的当前实现状态（2026-11-16，三条路径打通）

| 路径 | 输入 | 产出规则 | `extractor_version` |
|---|---|---|---|
| `TEXT` | `.txt` 原文 | 一行一条 item；`box = null`、`align = LEFT`、`depth = 0`、`vid = ""`；空行丢弃 | `text-1.0` |
| `A11Y_TREE` | C 的读屏树 `.json` | 先序压平：父在前；`text` 空则用 `desc` 顶上；与父同文的子节点跳过；保留真实 `depth` 与 `vid`；`box` 越界当没有位置（兜底整屏 + LEFT） | `a11y-1.0` |
| `IMAGE` | `.png` / `.jpg` | ML Kit 中文识别按**行**切；`vid` 恒空、`depth` 恒 0（OCR 拿不到层级，不编） | `ocr-1.0` |

- 对齐只有一条规则（`AlignRule`）：`x1 >= 50` → RIGHT；宽度 ≥ 50% 且中心离中线 ≤ 15% → CENTER；其余 LEFT。
- OCR 依赖 `com.google.mlkit:text-recognition-chinese:16.0.1`（捆绑模型，不依赖 GMS），**APK 会因此增大约 20 MB**；真实现只能在 Android 上跑，单测走 `OcrEngine` 注入假实现。
- 契约 fixture 里 `views/mt_0001`、`views/mt_0003` 已能被 ② **逐字段复现**（单测直接比 golden）；`views/mt_0002` 是手写的理想样本（`vid = price_tv`、`depth = 3`、全 LEFT 对齐），OCR 产不出来，见 `docs/plan/待决问题.md` P20。
- 读屏树被采集侧截过（`truncated = true`，>5000 节点或 >60 层）时**不报错**：照常建 View，`ViewDoc.truncated` 往下传到 job 报告的 `truncated` 列，供 ⑤ 在摘要里注「可能漏看」。这条字段不进 View JSON——契约里没有它。

## 接口③ 分析的当前实现状态（2026-11-16，代码在 `d-engine`）

链路：`AnalysisService.analyze(material)` = ② `ViewBuilder` 建 View → `Analyzer.extract(view)` 调模型出点 → 写 `materials/<session_id>/<material_id>.points.json`（和 `.bundle.json` 并排）。

| 环节 | 做法 | 说明 |
|---|---|---|
| 提示词 | `PromptRepository` 读 `prompts/extract.md`、`verify.md`、`confirm_points.md` | 运行时走 `AssetTextSource(assets, BuildConfig.PROMPT_DIR)`；B 改文案不用动代码、不用升 schema |
| schema | `SchemaRepository` 读 `contracts/schemas/*.json`（已随 APK 打进 `assets/`） | 校验用自己写的小校验器（`SchemaValidator`），**不引第三方 JSON Schema 库**，工具链零变动 |
| 调用 | `HttpModelClient`：OpenAI 兼容 `/chat/completions`，`temperature=0`、`max_tokens=4096`、`response_format={"type":"json_object"}` | 端点/key/模型名从 `local.properties` 的 `emptor.model.baseUrl|apiKey|name` 读进 `BuildConfig`；四项缺一即「没配模型」，不是崩溃 |
| 重试 | 只重试**结构**问题：schema 不过 → 重发一次 | 重试一次仍不过报 `E_SCHEMA_INVALID`，消息带「已试 2 次」。网络错 / 非 2xx / 空内容 / `finish_reason=length` 也是 `E_SCHEMA_INVALID`——十码封闭，不为调用失败新开码（P22） |
| 一致性 | `material_id` 必须等于 View 的；`page_kind` 必须等于 View 的（View 没有则只许 `OTHER`）；TEXT 的点不许带 `box` | 模型编出来的材料号和坐标，在这里被剁掉，不给 ④ 添麻烦 |
| 去重 | `PointsDoc.deduped()`：同 `dim` ＋ 同 `quote` 只留一条 | 模型爱把一句话拆成两行报同一个点 |

**真模型实测（2026-11-17）**：接 OpenAI 兼容 MaaS（端点/模型名/key 都在本机 `local.properties`，不进仓库）。fixture `mt_0003` 的三行文本一次跑通，出 3 条点、`quote` 全都能对回原文；唯一分歧「保修剩三个月」经查证是 **fixture 记错**（`prompts/extract.md:79` 规定保修期限归 `UNTIL`），已按 P24 修正 fixture，模型表现与提示词一致。

## 接口④ 查证（`engine/src/main/kotlin/com/emptor/engine/verify/`，2026-11-17 落地）

| 文件 | 干什么 |
|---|---|
| `CitationValidator.kt` | 归一化（NFKC ＋ 去空白）与严格子串命中；**禁止编辑距离** |
| `Verifier.kt` | 判官：逐条复核候选，判不过整条丢并计数 |
| `VerifyModels.kt` | `candidates` / `web source` / `Finding` 的内存形态；`VerifyPayload` 拼 `verify_input` |
| `VerifyService.kt` | 编排：材料 → 点 → 调模型 → 校验 → 落盘，解析失败重试一次 |
| `FindingsStore.kt` | `findings.json` 的读写；重跑不覆盖历史 |
| `Allowlist.kt` | 读 `tools/allowlist.txt`，条目覆盖子域名、不覆盖伪装后缀 |

**判据（全部是代码判，不是模型判）**

| 检查 | 不过就整条丢 |
|---|---|
| 出处必须能回原文 | `quote` 是某条 `item.text` 的严格子串（仅去空白、全半角统一） |
| 否定残片 | 「包邮」不能拿「不包邮」当出处：所有命中点前都紧挨否定词时判不命中 |
| `box` 落在承载条目的框内 | TEXT 材料的 ref 必须 `box: null`；非 TEXT 要求 box 是宿主框的子区间 |
| 结构规则 | `CONTRADICTION` 至少两处不同来源；`ABSENCE` 必须有一条材料内对照物；`DEVIATION`/`MISMATCH` 至少两条 ref |
| 措辞 | `statement` ≤ 60 字、命中 `prompts/rules/banned_words.txt` 即丢、不许写「建议」 |
| 外部出处 | 域名在白名单内、`snapshot_sha256` 是 64 位小写十六进制、`fetched_at` 有值、`status=OK`、`quote` 在该快照正文里 |

`grade` 不采信模型给的：只有材料内出处记 `IN_MATERIAL`，带网页出处记 `STRONG`；`WEAK` 的候选在这套检查下本来就过不了，直接丢。

**落盘**：`materials/<session_id>/findings.json`（与材料、`points.json` 同目录）。重跑时上一轮整体标 `SUPERSEDED`、`fd_` 号继续往后发、`version+1`，历史不覆盖；想撤回单条用 `EXCLUDED`。

**未做**：`sources` 的抓取与快照哈希（⑥ 出站）；`verify_input` / `candidates` 仍是 D 内部结构（P13，等 B 的提示词定型再升契约）。

**联调**：真模型跑 ④ 需要白名单正文，目前 `sources` 只能由测试注入；⑥ 接上抓取后才能跑端到端。

## 确认点与减法（`engine/src/main/kotlin/com/emptor/engine/compare/`，2026-11-18 落地）

产出的是**接口④ ConfirmPoint**（`contracts/schemas/confirm_point.schema.json`）：④ 的 `findings` 可能有十几条，用户下单前真该问的只有几条。

| 文件 | 干什么 |
|---|---|
| `CompareModels.kt` | `ProfileSignal`／`ProfileSource`（画像）、`DraftPoint`、`ConfirmedPoint`、`CompareResult` |
| `ConfirmRules.kt` | 判官：锚点必须来自 ④ 的 refs、长度、违禁词、内部术语、同维度同出处合并、≤10 条 |
| `ConfirmPointsStore.kt` | `confirm_points.json` 读写；`cp_` 续号、`status` 只由 `recordAction` 改 |
| `SummaryBuilder.kt` | 首屏摘要：只数 `PENDING`，>10 条折叠成 3 条并 `has_more=true`，没有就是 `EMPTY` |
| `CompareService.kt` | 编排：ACTIVE findings → 提示词 → 模型 → 判官 → 落盘 → 摘要 |

**谁管什么**：「哪几件该问」由 B 的 `prompts/confirm_points.md` 判，模型只负责挑与措辞；**能不能留下**全在这里判——模型会编锚点、会写「建议确认」、会超字数，靠重试治不了。

**画像**：`profile` 恒为冷启动（三项全空）。画像要有真实使用数据（确认/跳过/判错记录）才有信号，队长 2026-11-18 定的是「功能保留、先不接」；将来只换 `ProfileSource` 实现，`CompareService` 与契约都不动。

**落盘**：`materials/<session_id>/confirm_points.json`。重跑不覆盖上一轮，`cp_` 号继续往后发；`status` 只有 `PENDING/CONFIRMED/SKIPPED/FALSE_POSITIVE/SUPPLEMENTED` 五档，改状态走 `recordAction`，A 不能自己写。

**未做**：`scene`（`INDIVIDUAL`/`MERCHANT`）目前由调用方传入、默认 `UNKNOWN`；真模型端到端要等 ③④ 在同一条 job 里串起来（⑥）。

未做：联网失败的重试策略与并发上限（⑥）。`LiveModelSmokeTest` 默认跳过，加 `'-Pemptor.live=true'` 才连真网络。

## 出站与串链（`outbound/` + `pipeline/`，2026-11-18 落地）

前面五步都在本地算；⑥ 是**唯一主动往外发请求**的地方，也是把六步接成一条链的地方。

| 文件 | 干什么 |
|---|---|
| `PageFetcher.kt` | 抓白名单网页：每一跳都重查白名单、512 KB 上限、只收 `text/html`/`text/plain`、哈希算原始字节 |
| `Pipeline.kt` | 落盘之后跑 ②→③→④→⑤，每步成败写进 `pipeline_<jobId>.json` |

**抓取的四条硬约束**（写进 P27）：只走白名单（重定向也算跳，防止官网被当跳板）；限 512 KB；PDF/图片一律拒（在 ④ 没法「回原文」）；网络错不抛给 A，变成 `reason` 记进 `WebSource.status=FAILED`。

**模型不再填哈希**：候选里的 `snapshot_sha256`/`fetched_at` 模型不可能知道，`Verifier` 改成以 D 的抓取记录为准（`stamp()` 覆写）；模型只负责说「哪一页、哪句话」。这一条也顺带堵住「模型编一个哈希蒙混过关」。

**一条 job 的含义变了**：`DONE` 不再是「材料入库」，而是「能看的都算完了」。分类规则：

- 一份材料没建出 View（例如没配 OCR 的图片）→ `skipped`，**不算失败**；
- 模型两次吐坏 JSON、或程序判据抛错 → `failures`，job 标 `FAILED`，错误码取第一条；
- 没配模型（`analysis` 为 null）→ 只跑到 ②，job 仍是 `DONE`（本机离线可演示）。

**报告**：`materials/<session_id>/pipeline_<jobId>.json`（`viewed`/`analyzed`/`findings`/`points`/`skipped`/`failures`）。A 不用读它，排查时用 `Pipeline.loadReport()`。

**真机跑过**（2026-11-18）：`LivePipelineTest` 用真模型＋真抓取跑了三份 fixture 材料——TEXT 出点、两张图记 `skipped`、job 无失败、报告能读回。跑法见 `docs/plan/工程初始化.md` §7（带 `-Pemptor.live=true`，没配 key 自动跳过）。同一份材料在 ② 和 ④ 各被跳过一次时，报告里合成一行（`mt_0002: E_NO_IMAGE …；③ 还没出点`），不让 A 看见同一个 id 两遍。

**2026-11-18 补**：跨会话并发已做——`EngineApiImpl.sessionLocks` 给每个 session 一把 `Mutex`，同一会话按次序入库（seq／去重／索引都是会话内的），不同会话不互相等；job 报告多一列 `truncated`（读屏树被截过的材料号，不影响成败）。**未做**：`scene` 仍由调用方传（缺省 `UNKNOWN`，D 不猜）。`AnchorImage.rect` 的像素换算已于 2026-11-18 补上（百分比 → 像素，宽高未知或框不合法退回整图），见 `anchorImage` 的注释。

## 出站隐私门禁与页型判定（`privacy/` + `view/PageKindJudge.kt`，2026-11-18 落地）

A 的 P0 与 C 的 P23 在这里收口。**出站两道闸，缺一不可**：

| 闸 | 文件 | 做什么 | 不过时 |
|---|---|---|---|
| 遮盖 | `privacy/OutboundMasker.kt` `prepare(view, material)` | View 每条 `text` 的敏感串换成等长 `█`，落 `<materialId>.masked.view.json`，材料记 `masked=1` + `masked_path` | 写盘失败就不发 |
| 拦截 L3 | 同文件 `assertClean(payload)` | 发请求前扫整段 JSON，还有敏感串就拒发 | `E_MASK_INCOMPLETE` |

- 遮：手机号、身份证、银行卡（含四位一组）、座机、邮箱、11 位以上长数字串。
- **不遮**：姓名、地址、商品与承诺原文——那是结论的依据；遮了 ④ 就没法核验。
- 等长 `█` 的理由：`quote` 位置仍对得上，② 的 box 与 A 的高亮不用改口径。
- 挂接点：`AnalysisService` 在 ③ 前 `prepare`，把 `assertClean` 挂到 `Analyzer.outboundCheck`；`VerifyService` 在拼 `verify_input` 前 `prepare`、发前 `assertClean`。
- 规则会漏，所以 L3 是底线：漏到 L3 就整条不发并报错，宁可失败不误发。

**页型判定**：`PageKindJudge` 按 `PAYMENT`（支付/实付/订单号）> `CHAT`（左右都有带框短句或寒暄语）> `PRODUCT`（商品/成色/型号/价格符号）> `OTHER` 的顺序判，判不出就 `OTHER`、不猜。`ViewBuilder` 判完回写材料（`MaterialStore.setPageKind`），A 在 `getMaterials` 直接能看到。

**任务摘要**：`JobStatus.skipped[{materialId, reason}]` 与 `truncated[]` 随 job 落盘，`DONE` 时也带——`DONE` 只代表没失败，不代表每份材料都分析到了。

## 首日任务（半天）

1. ✅ **先建骨架**（`docs/plan/工程初始化.md`）：四模块 ＋ wrapper ＋ 三个 Manifest ＋ 占位 Activity，跑通 §8 前两条（构建在装了 Studio 的机器上跑，本机只写）。
2. ✅ 读 `contracts/README.md` 与三份 fixture，跑 `python tools\check_contracts.py`。
3. ✅ **接口① 落盘**（2026-11-12）：`MaterialStore` 的 `sha256` / `findDuplicate` / `ingest` 三个 TODO 全部实现，另加 `stageText` / `stageImage` 给 A 的送料路径；`SessionStore` 提供 `createSession` / `setScreenRead` 的落点。C 的 bundle 与 A 的字节走同一个 `register`，规则只有一套。
4. ✅ `EngineApi` 的会话 / 送料 / 材料 / 任务四个方法接上落盘层（`EngineApiImpl`）；其余四个等 ②–⑤，显式报错不返回假数据。
5. ⬜ 与 A 对齐四态：空会话返回 `EMPTY`，异常返回 `ERROR`，正常返回 `READY`（`EMPTY` 已对，`READY` 要等确认点）。

> 房间（Room）/ KSP 首日不接：第二步随 `MaterialStore` 一起接，见 `docs/plan/待决问题.md` P15。

## 不做

- 不写提示词（B 的），只负责加载与校验输出结构。
- 不写界面（A 的），不决定文案措辞。
- 不读 C 的内部状态，只读它交的 `.json` / `.png` / `.txt`。
- 不在校验器里调模型——用模型校验模型等于没有校验。
