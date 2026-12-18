# D · 接口层工作区

> 你负责：把字节变成判断。落盘、哈希、去重、View、会话级 payload、调模型、校验、比对、确认点；外加四个接口的格式与校验脚本。

## 工作区

- 可写：`engine/`、`contracts/`、`tools/`、`docs/plan/`
- 只读：`app/`、`collect/`、`prompts/`
- 入口文档：`engine/README.md`、`contracts/README.md`

## 你交什么

1. **material 表与 View**：三份 fixture 能进能出；sha256、去重、seq、状态机。
2. **A 侧接口**：`createSession` / `setScreenRead` / `getMaterials` / `getSessionSummary` / `getPointDetail` / `getAnchorImage` / `submitMaterials` / `recordAction` / `getJobStatus` / `deleteSession`，一律返回 `EngineResult<T>`。
3. **ConfirmPoint[]**：由 findings 做减法得到，每条至少一个锚点。
4. **四个接口的格式**：`contracts/schemas/` + fixture；改一次通知下游一次。
5. **校验脚本**：`tools/check_contracts.py`，任何人改契约都能自检。
6. **送模型的数据**（2026-12-08 v0.6 起）：会话级 payload（`materials[]` ＋ 读屏截图 / 图片原图）、多材料 points 按 `material_id` 拆分与回锚、`payload-manifest.json` 与失败计数。

## 进度（2026-11-12，历史）

- ✅ 四模块骨架（`docs/plan/工程初始化.md`，构建在装了 Studio 的机器上跑）
- ✅ 圈① 落盘：`MaterialStore`（sha256 / 去重 / ingest / stageText / stageImage）、`SessionStore`、`JobStore`、`BundleJson`、`EngineFailure`
- ✅ `EngineApiImpl`：会话 / 送料 / 材料列表 / 任务状态四个方法真实现；确认点四个方法等 ②–⑤
- ⬜ ② View：`engine/view/` 目录还没建
- ⬜ Room / KSP（第二步，P15）；⬜ 单元测试（随 Room 一起补，本机没法跑）

## 首日（半天，按顺序）

1. 初始化 Android 工程（`docs/plan/工程初始化.md`）：`:app`、`:collect`、`:engine`、`:contracts-kotlin`，包名与模块名照文档。**先只建骨架**（wrapper ＋ 四个 `build.gradle.kts` ＋ 三个 Manifest ＋ 占位 Activity），跑通 §8 前两条再往下做。
2. 骨架通过后：实现 `MaterialStore.ingest` 与 `EngineApi` 内存版，读 `contracts/fixtures/used-camera/`，让 A 当天能接上真接口；落盘自己实现，不调 C 的类。— ✅ 圈① 已在 `d-engine` 实现（`EngineApiImpl` 前五个方法 + `JobStore` + 12 个纯 JVM 单测，含 C 侧 bundle 扫描消费），单测本机跑通；装机验收待 A 的机器
3. 补 `allowlist.txt`（2–3 个官方域名）与 `prompts/` 的加载约定，交给 B。

> 首日不接 Room / KSP（第二步随 `MaterialStore` 一起接，见 `docs/plan/待决问题.md` P15）。

## 第一周

- ✅ 落盘 + sha256 + 同会话去重 + 20 MB 上限（`E_TOO_LARGE` / `E_HASH_MISMATCH`）。
- ✅ View 组装：TEXT / A11Y_TREE / IMAGE 三条路径，`width/height` 必须落库（2026-11-16 打通；IMAGE 走 `:engine` 内的 ML Kit OCR，口径见 `docs/plan/待决问题.md` P20）。
- ✅ 模型调用：JSON Schema 强约束、失败重试一次、`E_SCHEMA_INVALID`（2026-11-16 落地：`Analyzer` + `HttpModelClient`（OpenAI 兼容）+ 自写 `SchemaValidator`，30 例单测；真账号联调待配 `local.properties` 的 key，口径见 `docs/plan/待决问题.md` P22）。
- ✅ 严格子串校验器 + 丢弃计数（`rejected_ref`）（2026-11-17 落地：`CitationValidator` 归一化 ＋ 否定残片守卫，`Verifier` 逐条复核并计数，口径见 `docs/plan/待决问题.md` P25）。
- ✅ 材料内比对与减法：④ 产出 `findings.json`，⑤ 做减法产出确认点（2026-11-18 落地：`engine/compare/` 五个文件，锚点必须来自 ④ 的 refs、≤10 条、`cp_` 续号、首屏折叠；画像只留接口恒冷启动，口径见 `docs/plan/待决问题.md` P26）。
- 🟡 出站与串链：`PageFetcher`（白名单每一跳／512 KB／只收网页）＋ `Pipeline`（②→③→④→⑤ 一条 job）已落地，真模型＋真抓取端到端跑通，146 例单测；`AnchorImage.rect` 像素换算已补；剩跨会话并发与 `scene` 参数（口径见 `docs/plan/待决问题.md` P27）。

## 验收

- 拿三份 fixture 跑完整链路，产出 `confirm_points.json` 里的三条（或等价）。
- 把某条 quote 改一个字，校验器必须整条丢掉并计数，不许降级使用。
- A 只调接口，不读文件、不要数据库权限。
- 任何人改 `contracts/` 后跑 `python tools\check_contracts.py` 都能得到明确结论。

## 坑

- **校验器里不许调模型**：用模型校验模型等于没有校验。
- **不准做模糊匹配**：「包邮」和「不包邮」只差一个字，编辑距离会把结论判反。
- **跨会话不判重**：索引不要加 UNIQUE，否则第二笔交易的材料会被挡掉。
- 时间拆三个字段，排序一律用 `seq`，不要依赖设备时钟。
- 改接口④的字段 = 让 A 停下重来：提前一周说，不许当天改当天通知。

## 不做

- 不写提示词（B 的），不写界面（A 的），不实现采集（C 的）。
- 不替用户决定「这条重要不重要」之外的事：不写话术，不做法律定性。
- 不把模型输出直接当结论；所有结论必须过校验器。

## 2026-11-30 · 多商品分组（实施中，阶段 A）

一个会话里放多个商品时，现在的做法是全部材料两两比，跨商品比价直接产噪音（实测 31 份材料、180 个要点、模型在 verify 阶段沉默）。改法：

- **契约 v1.1 已落**：`material/index.json` 的 `product_key`、`Finding.scope`（INTRA/CROSS）、`ConfirmPoint.group_key`，全部可选、旧数据照跑；`GroupTable` 也补了 schema 与 fixture，`check_contracts.py` 521 项 OK。`CaptureBundle.page_title` **缓议**（C 读不到可靠窗口标题）。
- **`ProductGrouper`** 只用不变量当证据：采集连续性（同 app + `seq` 相邻 + 时间相邻）+ 页面框架锚点（店名 / SKU 区 / 底栏）；标题为弱证据，价格只做量级校验，**文本相似度不用**。三档结论：归组 / 新组 / 未归类；**默认宁可拆，不合并**。
- **组内核对**：`verifySession` / `MoneyScan` 只在本组材料间跑（`scope=INTRA`）；跨组 `CrossGroupTable` 按维度拼表，不调模型（`CROSS`），只给「各家怎么写 / 谁没写 / 谁还没分析」。对照表格子必须带 `CellStatus`：有 points 但没命中是 `ABSENT`（没写），一份 points 都没有是 `UNANALYZED`（未分析）——两者混成 `null` 就是替卖家断言「没写」（审查条目 E03）。
- **抽点净化**：推荐位 / 广告位不进本商品点（`mt_0006` 已实证），提示词侧见 `extract.md` v1.6。
- 接口 `listGroups` / `setMaterialGroup` / `getGroupTable`；`MaterialInfo` 加 `title` / `groupKey`。
- 必写单测：同会话放「A 页 + A 聊天 + B 页 + B 聊天」，断言不出现「A 的价格对 B 的价格」；同商品滚 5 页不分裂；无 `seq` 进未归类。
- 估时 4 天。

流程见 [`docs/plan/多商品分组与横向对照_功能流程_20261130.md`](../../docs/plan/多商品分组与横向对照_功能流程_20261130.md)；台账见 [`docs/plan/待决问题.md`](../../docs/plan/待决问题.md) **P66 / P68**。

## 2026-12-04 · 审查 23 项整改：D 侧五项已交付

来源 `模拟器使用问题与改进清单.html`（提交 `c9e989c`），分工表见 [`docs/plan/审查整改分工_20261204.md`](../../docs/plan/审查整改分工_20261204.md)。

**D 侧五项全部交付**（`:engine` 250 个测试全绿，`check_contracts.py` 521 项 OK）：

| 项 | 做了什么 | 在哪 |
|---|---|---|
| E03 | 对照表每格带 `CellStatus`，`ABSENT`（没写）与 `UNANALYZED`（未分析）分开 | `CrossGroupTable.kt`；`group_table.schema.json` + fixture |
| E05 | 新增 `E_IMAGE_BROKEN` / `E_OCR_UNAVAILABLE`，图片坏了不再说成「没配 OCR」 | `EngineFailure.kt`、`MlKitOcrEngine.kt`、`Pipeline.kt` |
| E06 | `JobStatus` 加 `problemMaterials` / `problemReasons`，同材料多原因按材料聚合 | `EngineApi.kt`、`EngineApiImpl.kt` 的 `Job.toStatus()` |
| C02 | `JobStatus.duplicates`：「已存在、没重复入库」，**重复项不进分析任务**（不再白跑模型） | `JobStore.kt`、`MaterialStore.kt` 的 `*Tracked`、`EngineApiImpl.runIngestLocked` |
| A05 | `getMaterialLines(materialId)` 返回逐行 `text` + `box` + `align` + `depth`；View 落盘，不现场重跑 OCR | `EngineApi.kt`、`Pipeline.persistView`、`EngineApiImpl.getMaterialLines` |

**B01 无新增代码**：`getGroupTable` 每格已有 `status` + `materialId` + `quote`，商品详情里「已知信息标材料号、未分析单独标」直接用这份数据即可，剩下是 A 的页面工作。

**给 A 的两个注意点**：

- 逐行对照走 `getMaterialLines`，别用 `getMaterialText`（后者只服务「看全文」）；没核对过的材料回 `E_NOT_FOUND`，A 应显示「先核对一次再看逐行对照」——不现场重跑，因为两次 OCR 的框对不上。
- `duplicates` 不是 `skipped`：前者是「这份早就在了」，后者是「这份没做成」。提示语别混着说。

红线不变：B01 归纳、A05 修订都不能变成无出处摘要，每条要能点回材料。E03 那条混成 `null` 的教训就是——**说「没写」之前，得先确认自己真的看过。**

## 2026-12-05 · B04 来源身份字段已交付

`provenance`（`USER_NOTE` / `OBSERVED` / `SHARED`）已经贯通：`SubmitItem` → `BundleMeta` → `Material` → `ViewDoc`，`verify_input` 里也带上了。`schema_version` 升到 1.2，1.0 / 1.1 的旧材料读入按 `OBSERVED`。

还剩一件不在 D：`collect/` 的 `CaptureBundleWriter` 写 bundle 时要带 `provenance`（现在不传也能跑，但 1.2 契约是必填）。

## 2026-12-08 · 分工 v0.6 对你的口径：会话级全量送模型

[分工 v0.6](../../docs/plan/分工.docx) §2 把抽取改成「一个会话一次调用」，v0.6 追加「读屏截图必送、发请求前压到长边 1024」。D 侧的活按依赖顺序分四块：

### 1. payload 组装（先做，B 的提示词等这个形状）

- 输入：会话内全部 material（按 `seq`），每份走 `ViewBuilder` 得 View；不再逐份调模型。
- 出站结构：`materials[]`，每项就是现在的 View（`material_id / kind / width / height / extractor_version / page_kind / provenance / items`），顺序按 `seq`；不新增字段、不升 `view.schema.json`。
- 附带：文本材料全文；读屏材料全部 items；图片材料原图＋OCR 行。
- 产物：一次调用的 payload，以及 `payload-manifest.json`（sent / unsent 的 `material_id`、每份字符数与估算 token、切分原因）——manifest 是验收和 A 侧展示的依据。

### 2. 图片通道（v0.6 新增，现有代码只覆盖一半）

- 读屏截图必送：`CaptureBundle.screenshot_path` 有图就带；没有图退纯文本并在 manifest 记 `missing_screenshot`，不阻断。
- 压缩：发请求前统一压到长边 1024、JPEG；只压尺寸、不改内容，不覆盖原图（原图与 sha256 留档不动）。现有 `ImagePrep` 压到 1600，且 `shouldSend` 对 A11Y 材料要求 `screenshot_path`，C 不落图就静默退纯文本——这两处都要改。
- 多图：`ModelClient.extractPointsWithImage` 现在只收一个 `ByteArray`，要扩成多图或按材料分批；失败按材料降级，不能整会话失败。
- 缺图 / 压缩失败 / 超张数：都进 manifest 与 `JobStatus.notices`。

### 3. 多材料 points 的拆分与回锚

- 模型一次返回多材料 points：按 `material_id` 拆回每份材料的 `points.json`，落盘仍是单材料结构（`points.schema.json` 不升版）。
- 回锚：`Verifier` 按 `material_id` 取对应 View，`quote` 必须是该 View 某条 `item.text` 的严格子串；核不上丢弃并计数（沿用现有 `rejected_ref`）。
- 模型漏 `material_id` 或写了不存在的号：整条丢、计数，不猜归属。

### 4. 调度与预算（不做会拖垮 M1）

- 自动读屏现在每页触发一次分析：会话级全量后每加一页都把全部材料重送，O(n²)。先做去抖（停止滚动后一次）或只在显式核对时跑，至少加「同会话内容哈希未变则跳过」。
- `maxTokens=8192` 对会话级全量不够：按材料数 / 估算 token 分片，或提高上限；截断必须进 notices，不能静默丢后半段点。
- 超预算切分：按商品组或 `seq` 切，切几次、哪份没送进 manifest 与 `JobStatus.notices`。
- 归组在抽取之后：模型在一次调用里不知道哪些材料同组；短期在 payload 里按 `seq` 相邻＋`page_kind` 标注，中期再考虑按组送（与调用单元的后续讨论合并）。

### 不变的两条

- 测试期 `ProductionEngine` 构造处 `masker` 置空（出站不遮盖），四接口与 schema 不变；补遮盖时只改这一处。
- 接口④不再写死「十二个函数」，清单以 [`contracts/README.md`](../../contracts/README.md) §3 为准。

### 验收（D 侧，M1 / M3）

- `check_contracts.py` 仍 OK（本次不改 schema / fixture）。
- 一次 payload 的 manifest 覆盖会话内全部 `material_id`；缺一份能从 manifest 查出来。
- 每条 point 的 `quote` 能回到对应材料的条目；核不上的计数可见。
- 缺图、压缩失败、切分、截断四种情况都有计数，且「未送出」与 `ABSENT` 在报告 / 接口里分开。
- 不静默：不允许「模型没看到」被写成「材料里没写」。

### 已知未完成（2026-12-08 计划态；D 侧收口见下一节）

1. 读屏截图必送但 1024 压缩与多图请求未实现；
2. 多材料 points 拆分落盘未做（`points.schema.json` 仍单材料，本次不升版）；
3. 每页触发 × 全量 = O(n²)，去抖未做；
4. `maxTokens=8192` 长会话会截断，分片 / 提高上限未定；
5. 归组在抽取之后，同组材料靠 `seq` / `page_kind` 区分，未按组隔离；
6. token 预算未压测，切分策略只是约定；
7. View 仍丢 `cls` / `desc`，缺图时只能靠文字条目；
8. 缺图 / 压缩失败只计数不阻断，粘贴丢说话人，归组只看前 24 行 × 80 字，图片遮盖未实现，E-03 展示未接，B 的 `extract.md` 未改。

## 2026-12-08 · SubmitItem.groupKey 与 verify 只发 VALUE（P85）

**改了什么**：`EngineApi.SubmitItem` 加 `groupKey: String? = null`；`MaterialStore` 三个 stage 方法加 `productKey` 透传，非空时 `MANUAL`、同组幂等、异组拒绝；`EngineApiImpl.submitMaterials` 建任务前逐项校验（空白 `E_INVALID_ACTION`、组不存在 `E_NOT_FOUND`），允许同批混合 / 多组；`VerifyPayload` 只发 `state=VALUE` 的点，`provenance` 照发；`CrossGroupTable.build(..., valueOnly=true)` 让 `session_groups.known` 也只由 `VALUE` 格子生成（A 的横表仍用默认 false，避免用户说明变成「没写」）。

**为什么**：商品详情补料要直接落组、不跑分组；`UNVERIFIABLE` 是用户转述，不能进查证当对方承诺；金额过滤此前只在 `MoneyScan` 一侧。

**兼容**：`groupKey` 缺省 null，旧 A / 旧数据行为不变；不改 `contracts/schemas/`、不升 `schema_version`，`check_contracts` 仍 530 项。

**测试**：`EngineApiSubmitTest`（组不存在、空白、重复异组 / 同组）、`VerifyPayloadTest`（只发 VALUE）；`:engine:test` 通过。

**文档**：`contracts/README.md` §11、`docs/plan/待决问题.md` P85、`docs/plan/商品级补料与USER_NOTE修复方案_20261208.md` §6。

## 2026-12-08 · P84 D 侧收口（会话级全量材料）

**改了什么**：

- 新增 `engine/analyze/SessionExtractionService.kt`：同一会话的待抽材料一次组装 `materials[]`，按 6 万字 / 6 图切批，调 `Analyzer.extractBatch`，按 `material_id` 拆回单材料 `points.json`；只送还没出点的材料，补一页不重算全会话。
- `Analyzer.extractBatch`：接收 `{"materials":[{material_id,page_kind,provenance,truncated,image_index,view}]}`，逐份过 `points.schema.json` 与一致性检查；模型漏材料、重复材料、引用错材料都整批重试，两次不过只失败这一批。
- `ModelClient.extractPointsWithImages` + `HttpModelClient` 多图：按 `image_index` 顺序拼 `image_url`，文字在前、图在后；`ImagePrep.encodeForBatch` 压到长边 1024（单材料仍 1600）。
- `payload-manifest.json`：`all_material_ids` / `sent_material_ids` / `failed_material_ids` / 每批 `chars`、`token_estimate`、`images`、降级说明；缺图、超预算、批失败都有记录，摘要并进 `JobStatus` notices。
- `ViewDoc.truncated` 随材料进 payload，并在会话提示里写明「没看到的部分不要写成 MISSING/NONE」；`unreadable` 随 `VerifyPayload` 给 ④。
- `maxTokens` 默认 16384；`AiGrouper` 每页 50 行 × 120 字（原 24 × 80）；`ProductionEngine` 加 `TEST_PERIOD_UNMASKED` 开关（当前 true，`OutboundMasker` 原样放行）。

**为什么**：P84 要求「模型拿到整个会话的材料再判断」，同时避免补一页触发全会话重算；多图与 1024 压缩是为读屏截图进模型；manifest 保证「模型没看到什么」可查，不把「没看到」写成「材料里没写」。

**兼容**：`points.schema.json` / `view.schema.json` / fixtures 全未动，`schema_version` 不升；`AnalysisService` 单材料入口保留，老调用方与单测不变；`Pipeline` 只有在注入 `sessionExtraction` 时才走批量，未注入仍逐份。

**测试**：新增 `SessionExtractionServiceTest`（两页一次调用、超预算切批、旧点不重跑、truncated 进 payload、模型漏材料整批失败不落半套点）；`:engine:test` 与 `:app:testDebugUnitTest` 通过；`check_contracts.py` 仍 `OK: 契约与 fixture 自洽（530 项检查）`。

**仍未做（明确不是 D 能单独收口的）**：C 不落读屏截图时 D 只能按纯文本送（manifest 计数）；A 的未核实价格同形展示（P86）；B 的 `extract.md` 仍按单材料口吻写（D 在 payload 里补了会话格式说明，B 正式版待改）；图片遮盖未实现；真机压测未做。

## 2026-12-09 · C 落读屏截图后的 D 侧收口（图片策略 / 预算 / manifest）

C 的 `7d12aab` 把读屏截图落进 `screenshot_path` 后，D 的出站面多了一条原来只在图片材料上存在的通路。核对后修了三类问题：

- **遮盖开关与发图分开**：`ImagePrep` 从「有图就发」改成 `plan()` 四态（`SEND` / `SUPPRESSED` / `MISSING` / `NONE`）。`SessionExtractionService` 与 `AnalysisService` 都按 masker 状态传 `allowRawImages`；masker 开启时 A11Y/IMAGE 的原图一律不发（图片遮盖还没实现），只送文本。测试期 `TEST_PERIOD_UNMASKED=true` 时行为不变。
- **`maskedPath` 不再当图片**：`ImagePrep.sourceOf` 只返回原始图/读屏截图；A11Y 的 `maskedPath` 是 `<id>.masked.view.json`，此前会被 `BitmapFactory` 解码失败后静默丢图，或在文本没改动时反而把原图发出去。
- **预算按「材料数 + 图数 + 图字节 + 字数」切批**：单批 4 份 / 4 图 / 2 MB 图 / 6 万字；`token_estimate` 改为 `chars/2 + 图片数×1500`；`maxTokens` 默认 16384→24576。manifest 新增 `suppressed_material_ids`（策略停发）与 `missing_image_material_ids`（真缺图），notice 也分开说，不再把「遮盖开启主动不发」算成缺图。

**测试**：`ImagePrepTest` 加「masker 开启不发」「A11Y `masked=1` 取截图而不是 masked JSON」；`SessionExtractionServiceTest` 加「suppressed 进 manifest 且不计缺图」「文件不在才计 missing_image_material_ids」。`:engine:test`、`:app:testDebugUnitTest` 通过；`check_contracts.py` 仍 530 项 OK（本次不动 `contracts/`）。

**兼容**：接口与 schema 不变；`AnalysisService` 单材料路径在 masker 关闭时照旧发图，masker 开启时退纯文本。`Pipeline` 未注入 `sessionExtraction` 时仍逐份。

**仍未做**：图片遮盖（原图一旦需要保留，得在图上打码）；C 的 `ReadScreenshotStatus` 只进 logcat，D 只能从 manifest 看到「有图/没图」；A11Y 的 `View.width/height` 仍为 0（百分比坐标自包含，`getAnchorImage` 用图片 bounds 兜底）；真机压测 4 图 + 6 万字的实际耗时未跑。

## 2026-12-13 · Precaution 提示层（两级：会话级参数 + 商品级逐项）

**改了什么**：

- 新增 `contracts/schemas/precaution.schema.json` 与 fixture `contracts/fixtures/used-camera/precaution.json`；`contracts/README.md` 加 §12，接口加 `listPrecautions(sessionId, groupKey?)` / `setUseCase(sessionId, raw, tags?)`。
- 生成链路：`CompareService.buildPayload()` 补 `groups[]`（`group_key` / `product` / `covered`（每条带 `material_id`＋原文 `quote`）/ `missing_dims`）、`materials`、`use_case` → `PromptRepository.insight()` → 模型（可带 DeepSeek 服务端 `web_tools`，或先 `/v1/tools/search`）→ 模型出**会话级 `session_dimensions`** ＋ 每组 `checks`（B 给 `dim_name`）＋ `extra_checks` → D 发 `dim_id`（`sd_0001`）并映射 `dim_name`，**校验每组覆盖全部 dimensions**，漏项丢弃该组 → 对 `SEARCHED` 来源用 `POST /v1/tools/fetch` 抓正文核 `source.quote` → 来源分级（`SEARCHED` / `UNVERIFIED` / `COMMON`）→ `check.quote` 只从 `covered[].quote` 抄，再核 `View.items[].text`（核不上 `UNVERIFIABLE`）→ 用途门槛数值对比（`actual` 只取材料）→ **第二次每组一次 `task=external_params`**（输入组内材料标题+原文开头，模型先认商品身份；只收 `match=EXACT/SERIES` 且带 `matched_title` 的条目，`COMMON` 与对不上的丢弃，填 `checks[].external`）→ 落盘 `reports/precautions/<session_id>.json`。
- 失败不阻塞主流程：搜索/抓取失败只出 `COMMON`；同一会话按 `use_case` 缓存一次，不每页重跑。

**为什么**：用户需要的是「这类商品该核什么」和「按我的用途够不够」，不是又一份确认点；与发现层分开才能守住《项目约定》§3.7、§7.2、§8.1/§8.2。

**兼容**：既有 schema 未动；`check_contracts.py` 已读 `precaution.json`（2026-12-13，530 → 964 项；外部标称 `external` 由 schema 校验，D 侧 `PrecautionServiceTest` 覆盖填报/丢弃/降级）。

**测试**：`precaution.schema.json` 用 fixture 校验通过；`check_contracts.py` 仍 OK（新 fixture 不在其硬编码列表）。

## 2026-12-18 · 删除会话：硬删（不走软删）

**改了什么**：

- `EngineApi.deleteSession(sessionId)` / `EngineApiImpl.deleteSession`：`@Synchronized`；会话不存在回 `E_SESSION_MISSING`；有处理中任务回 `E_JOB_BUSY`；先删 job 行，再删材料索引与 `materials/<session_id>/`，然后清理 `views/<session_id>/`、`reports/materials/<session_id>/`、`product-capture/materials/<session_id>/`、`reports/precautions/<session_id>.json` 与 `<session_id>.use_case.json`，最后删会话行。其他会话及其材料/任务不受影响。
- 与《项目约定》§3.4 的单材料删除留痕不同：用户主动删整笔交易是硬删，不留计数、不可恢复；`PROMOTED` 永久保留不适用于整会话删除。口径见 `docs/plan/待决问题.md` P90。
- 文档同步：`contracts/README.md` §3、`engine/README.md`、`app/README.md`、`team/A-前端/README.md`、分工 v0.9、技术框架 v1.6、项目约定 v1.12。

**测试**：`EngineApiSessionTest` 3 项（全量清理且他人保留、重复删 `E_SESSION_MISSING`、活跃任务 `E_JOB_BUSY`）；`:engine:testDebugUnitTest`、`:app:testDebugUnitTest`、`:app:assembleDebug` 通过；`python tools/check_contracts.py` 964 项 OK。平板（设备 0302105046581540）已安装并走查删除菜单/确认框（取消）。
