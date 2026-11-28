# D · 接口层工作区

> 你负责：把字节变成判断。落盘、哈希、去重、View、调模型、校验、比对、确认点；外加四个接口的格式与校验脚本。

## 工作区

- 可写：`engine/`、`contracts/`、`tools/`、`docs/plan/`
- 只读：`app/`、`collect/`、`prompts/`
- 入口文档：`engine/README.md`、`contracts/README.md`

## 你交什么

1. **material 表与 View**：三份 fixture 能进能出；sha256、去重、seq、状态机。
2. **A 侧接口**：`createSession` / `setScreenRead` / `getMaterials` / `getSessionSummary` / `getPointDetail` / `getAnchorImage` / `submitMaterials` / `recordAction` / `getJobStatus`，一律返回 `EngineResult<T>`。
3. **ConfirmPoint[]**：由 findings 做减法得到，每条至少一个锚点。
4. **四个接口的格式**：`contracts/schemas/` + fixture；改一次通知下游一次。
5. **校验脚本**：`tools/check_contracts.py`，任何人改契约都能自检。

## 进度（2026-11-12）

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

## 2026-11-29 · 多商品分组（P66，设计已定、未实施）

一个会话里放多个商品时，现在的做法是全部材料两两比，跨商品比价直接产噪音（实测 31 份材料、180 个要点、模型在 verify 阶段沉默）。改法：

- 材料带 `product_key`（`normalize(source_app + 页面标题前 20 字)`），组内核对（`Finding.scope = INTRA`），跨组只做同维度对齐（`CROSS`：价格/运费/保修/退换/发货/发票，只给「怎么写 / 谁没写」）。
- 契约 v1.1 四个字段：`CaptureBundle.page_title`、`Material.product_key`、`Finding.scope`、`ConfirmPoint.group_key`；旧的 `index.json` 没有 `product_key` 时必须能读能跑（缺省 `UNGROUPED`）。
- 归组只给建议，不自动拍板；三档：高置信归组 / 差异大新组 / 证据弱进「未归类」且**不参与核对**。
- 必写的单测：同会话放「A 页 + A 聊天 + B 页 + B 聊天」，断言不出现「A 的价格对 B 的价格」。
- 3.5 天（阶段 1+2）；校赛前只做阶段 0（A 侧的提示 + 材料上限），不动契约。

字段口径见 [`docs/plan/待决问题.md`](../../docs/plan/待决问题.md) **P66** 与《项目约定》v1.2 的表 7 / 表 16。