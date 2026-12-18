# A · 前端工作区

> 你负责：把判断变成能看懂的东西。用户看到的每一个字，除了 D 给的结论，都是你写的。

## 工作区

- 可写：`app/`
- 只读：`contracts/`（接口④与 fixture）、`engine/` 的 `api/EngineApi.kt`
- 你的入口文档：`app/README.md`

## 你交什么

1. **首屏**：「还有 N 件事没确认」+ 每条一句话 + 可直接发送的问法。
2. **详情页**：结论 + 三条以内出处，每条能点回原文。
3. **原文高亮**：`getAnchorImage` 给的图与框，2 秒内落在正确那行。
4. **三个送料入口**：分享 / 选图 / 粘贴，交给 `submitMaterials`。
5. **读取页面只有一个开关**：不设「读屏 / 截图」二选一，默认读屏；读不到结构时用页底兜底链截图。来源不在入口选，在结果上标——预览「来源：读屏抓取 · 页面结构」/「来源：截图识别 · OCR 文字」，材料清单与详情按 `sourceLabel(kind)` 分组。页内另有独立按钮「截图自动读取」（连拍先攒、回来一次性提交）与「自动读取」开关（默认关，切到目标应用自动读）。
6. **全部文案**：空态、错误态、降级话术（附录 #9 归你）。

## 首日（半天，不接 D 也能干）

1. 打开 `contracts/fixtures/used-camera/summaries/ready.json` 与 `empty.json`，用假数据把首屏画出来。
2. 用 `confirm_points.json` 三条 + `images/mt_0001.png`、`images/mt_0002.png` 画详情与高亮框。
3. 三个入口写空实现，先定「用户选了什么、怎么交给 D」的形状。
4. 与 D 对齐四个状态：`LOADING / EMPTY / ERROR / READY`。

## 第一周

- 首屏 + 详情 + 高亮跑通（数据全部来自 fixture）。
- 空态、错误态、权限被拒三种界面写完。
- 与 D 对接 `EngineApi` 内存版，去掉硬编码 fixture。

## 验收（演示时会被看到）

- 首屏 3 秒内说清「一共几件事、先问哪件」。
- 点确认点 → 看到结论、出处、一句能直接复制的话。
- 点出处 → 高亮框落在原文那一行（允许 1–2 像素误差，不允许框错段）。
- 断网 / 空会话 / 校验全丢，都有像样界面，不白屏。

## 坑

- **TEXT 材料没有坐标**（`box: null`）：只能按 `quote` 在文本里定位，别假设所有材料都有图。
- 超过 10 条要折叠，默认展开前 3 条；别把 30 条一次铺满首屏。
- 状态只有四个，不许自创第五个；`LOADING` 与 `ERROR` 不进 D 的返回体。
- 别在 UI 层算风险分与排序权重——排序是 D 给的 `severity` × 画像，A 只渲染。

## 不做

- 不读数据库、不调模型、不改 `ConfirmPoint` 字段。
- 不把「证据包」放首屏当卖点；它是后台能力。
- 不自己编 `session_id`；新建会话是 D 的事。

## 2026-11-21 · 每人都在自己机器上装一个模拟器

队长要求：四个人都照 [`docs/plan/本机模拟器环境_20261121.md`](../../docs/plan/本机模拟器环境_20261121.md) 装一次本地模拟器，
在自己那段上跑一遍（装包 → 冷启 → 点自己那段 → 截一张图）。原因：验收要求「能装、能跑、能截屏、能开无障碍」，
只靠 D 一台机器代跑，出了问题说不清是代码坏了还是环境没配。

- 目标机器：Pixel 6 / Android 15（API 35）/ x86_64，AVD 名建议统一叫 `emptor35`。
- 启动参数别加 `-no-window`（那样没有窗口，会误以为黑屏）；`-gpu` 用 `host`，别用 `swiftshader_indirect`（这台机器会卡死）。
- 耗时参考：装 SDK 组件 ≈ 1.5 GB、建 AVD 1 分钟、首次冷启 30–60 秒。

同时有一件待接的活，见 [`docs/plan/待决问题.md`](../../docs/plan/待决问题.md) **P44**：读屏（`A11Y_TREE`）整条链目前没接通——
无障碍服务开起来、`uiautomator dump` 也读得到文本，但采到的包没有进 engine。A（触发）、C（服务入口与落盘目录）、D（入库扫描）各一段，
谁做完就把 P44 里自己那行的状态改掉。

## 2026-11-30 · 多商品分组（实施中，阶段 A，界面为三层目录）

一个会话里会有好几个商品（实测堆到 31 份材料）。契约 v1.1 已落，A 只消费、不自己造字段。界面是**三层目录**，横向对照挂在第 2 层，不铺首页：

- **第 1 层 · 首页 = 会话目录**：一行一个会话（会话名 + 「2 个商品 · 3 件待确认」/「核对中…」/「已结束」+ 时间），没有会话时整页只有新建引导。**首页不出现商品名、价格、确认点。** 数据用 `listSessions()` 的 `groupCount` / `pendingCount`。
- **第 2 层 · 会话详情 = 商品目录**：第一行固定「横向对照」（少于 2 个商品时灰掉）；中间每个商品一行「18 份材料 · 2 件待确认」；最后一行「未归类 · 3 份 · 不参与核对」。数据用 `listGroups()` 的 `materialCount` / `pendingCount`。
- **第 3 层 · 商品详情**：`‹ 返回` + 商品名 + 「18 份材料 · 2 件待确认」；页内三小节「待确认 / 材料 / 原文依据」，**去掉左侧分区栏**；材料行「修改归属」调 `setMaterialGroup`，保存后本页与目录数字刷新。
- **横向对照页**：复用 `ProductComparison`，六维 × 商品；缺项按 `CellStatus` 分两种渲染——`ABSENT` 显示「—（没写）」且点得进该商品的确认点，`UNANALYZED` 显示「未分析」且**不可点**（不能把没跑过分析显示成没写）；**不排序、不标红、不给推荐**。
- **Tab 与删除项**：底部两个 Tab——**核对**（= 分层审阅台，即下面三层）与**我的**（我的材料归档 / 数据与隐私 / 采集设置 / 模型设置 / 关于）；删原「决策 / 材料 / 会话」三 Tab；删 `MultiProductNotice`（系统已经分好，再劝用户手动分会话是自相矛盾）。
- **我的区硬边界**：只做设置与归档，**不放任何业务动作**（不处理确认点、不改归属、不新建交易）；「我的材料」只读，改归属回商品详情。
- **投料与采集的入口矩阵**（别做错，容易串组）：
  | 动作 | 会话级 | 商品级 |
  |---|---|---|
  | 投料（选图/粘贴/分享） | 「新建交易」→ 交分组器 | 「补充材料」→ 直接归该组，不跑分组 |
  | 持续采集（读屏） | 「开始监听」在第 2 层顶部 | **不允许**（连续流会串组） |
  | 单次抓屏 | 允许 | 「抓一张当前页面」→ 归该组 |
- 新增导航页：`SessionDetail(sessionId)`、`ProductDetail(sessionId, groupKey)`、`Comparison(sessionId)`、`Mine`（我的）；`AppPage.Material(id)` 保留给原文跳转用。
- 正确率兜底：宁可在界面上显示「2 个商品 + 3 份未归类」，也不显示一个假组。

接口：`listSessions`（`groupCount` / `pendingCount`）/ `listGroups`（`materialCount` / `pendingCount`）/ `setMaterialGroup` / `getGroupTable`；`MaterialInfo` 已加 `title` / `groupKey`。完整字段见 [`contracts/README.md`](../../contracts/README.md) §10；流程见 [`docs/plan/多商品分组与横向对照_功能流程_20261130.md`](../../docs/plan/多商品分组与横向对照_功能流程_20261130.md) §3–§4。

## 2026-11-30 · 1acc323 审查与返工清单

`main` 已在 `4a90609` 合入 D1–D4（`listGroups`/`setMaterialGroup`/`getGroupTable` 与 `SessionInfo.groupCount/pendingCount`、`MaterialInfo.title/groupKey` 均可直接调用）。分支 `feat/a-ui-v16-20261130`（提交 1acc323）审查结论：**骨架对，三层目录的核心没接线**。**对话页（`ui/dialogue/TradeDialogueScreen.kt`）本轮不动，等真机测完再定。** 按下面顺序改，改完再提 PR。

**改之前**：`git fetch && git switch feat/a-ui-v16-20261130 && git rebase origin/main`，冲突少量，以 `DecisionApp.kt` / `AppNavigator.kt` 为主。

1. **第 1 层会话行**（`ui/session/SessionDirectoryScreen.kt:81`）：三态——核对中「核对中…」、有结果「N 个商品 · M 件待确认」、结束「已结束 · MM-dd HH:mm」。数据直接取 `SessionInfo.groupCount/pendingCount`，不要自己数。
2. **第 2 层会话详情**（`SessionDirectoryDetail`）：删「商品分组暂不可用 · 当前按交易核对」；顶部「N 个商品 · N 份材料 · M 件待确认」；第一行「横向对照 · N 个商品 · 六维并列 ›」（不足 2 个灰掉并注「至少需要两个商品」）；中间每个商品一行「组名 · N 份材料 · M 件待确认 ›」；最后「未归类 · N 份材料 · 不参与核对 ›」。数据一次 `listGroups(sessionId)` 拿全。
3. **第 3 层商品详情 + 横向对照**：把已有的 `ProductDirectory`/`ProductDetail`/`ProductComparison` 接上——`AppNavigator` 加 `ProductDetail(sessionId, groupKey)`、`Comparison(sessionId)`；商品详情页内三小节「待确认 / 材料 / 原文依据」，不要左侧栏；「修改归属」调 `setMaterialGroup`，成功后刷新 `listGroups`；对照页用 `getGroupTable`，缺项按 `CellStatus` 显示「—（没写）」或「未分析」，前者点格子能回到对应确认点、后者不可点。
4. **投料与采集**：会话级「新建交易」保留；商品级在商品详情放「补充材料」与「抓一张当前页面」；「开始监听」上移到会话详情顶部、排在材料行之前。
5. **我的**（`ui/session/MyScreen.kt`）：材料补「删除 / 导出」；采集设置补「截图自动读取」，且默认关闭时也能开启（现在 `enabled = autoCapture.enabled`，等于永远开不了）。
6. **收口**：删 `ui/components/FeatureSidebar.kt`（316 行，已无调用）；`DecisionApp.kt` 四处 `when(page)` 收成一张页表；`PullToRevealLogo.kt:127` 去掉 `catch (_: Exception)`；`openPoint` 不要先清栈，返回键要回来源页；分享入口指向会话详情，别再跳旧材料页；收敛 `LegacyReview`「旧版会话核对」页；自写的 `app/docs/UI_V16_*.md` 删掉或改为引用功能流程 md。
7. **验收**：按功能流程 md §9 九条走一遍；`.\gradlew :app:testDebugUnitTest` 绿；补「会话目录三态 + 商品行点击进详情」的 UI 测试。

## 2026-11-30 · 39a50a6 复审（对上面清单的回应）

分支已推进到 `39a50a6`（含 merge main `3052050`）。本机 `.\gradlew :app:testDebugUnitTest :engine:testDebugUnitTest --rerun-tasks`：287 通过 / 0 失败 / 2 跳过；`:collect:testDebugUnitTest` 21 项绿；`python tools/check_contracts.py` 501 项 OK。上面清单的 1、2、3、5 已做（三层目录真接线、三接口对齐、未归类不生成确认点、会话行三态、分享改道）。剩 4 处要改，1 处建议：

1. **必改**：`app/scripts/check_feature_boundaries.py:35` 白名单被放宽成 `("JobState","AnalysisPhase","MaterialInfo")`——shell 直接 import 业务类型，等于把边界检查关掉了。回退到只放行 `data/api` 包，展示用的字段由 A 自己的展示模型承接。
2. **必改**：`app/src/main/kotlin/com/emptor/app/ui/decision/DecisionViewModel.kt:190` 对 `groupKey.isNullOrBlank()` 直接 return。D1/D2 期间产生的旧确认点没有 `group_key`，会静默提交不了；旧数据要么按「未归类」放行，要么在 UI 上标出，不能静默吞。
3. **缺口**：商品级「补充材料 / 抓一张当前页面」还是 `onAdd={}`、`onCaptureOne={}` 的空实现（按钮 disabled）——要么接 D 的定向投料（`setMaterialGroup` 之后 `submitMaterials` 带组），要么先隐藏，别让用户点了没反应。
4. **缺口**：「我的」还差材料导出/删除；`app/src/main/kotlin/com/emptor/app/ui/session/MyScreen.kt:73` 的开关 `enabled` 跟随 `checked`，默认关时永远打不开——改成可点，点的时候再要权限。
5. 建议：`ui/components/FeatureSidebar.kt` 已无调用方（310 行死代码，可删）；`groupPoints` 的 `anchors.all {}` 对空锚点返回 true，建议 `anchors.isNotEmpty() && anchors.all { ... }`。

测试口径：A 报的 306 与实测差 2，实际是 287（app+engine）+ 21（collect）= **308**；报数请以 `--rerun-tasks` 的输出为准。

## 2026-12-04 · 审查 23 项整改：你是主攻方

来源 `模拟器使用问题与改进清单.html`（审查提交 `c9e989c`，23 项**一项未修**；E03 的 D 侧已落 `e455b85`，A 侧未动）。分工表见 [`docs/plan/审查整改分工_20261204.md`](../../docs/plan/审查整改分工_20261204.md)。

23 项里 **21 项要动 `app/`**，按三批顺序做，别跳批：

1. **第一批 · 状态可信（≈4.5 人日）**：E01 未配置模型却「部分完成」、E02 已保存却「待入库」、E03 未分析显示「没写」、E04 对话图片压字、E05 损坏图误报 OCR。
   E01/E02/E03 是**同一个根因**——每个页面自己解释状态。做法是先抽一个 `analysisHeadline(phase, job)`，`TaskRecoverySection` 与 `TradeDialogueScreen` 共用，再把 `ProductComparison` 按 `CellStatus` 渲染。**只改三条文案下周还会复发。**
2. **第二批 · 核心闭环（≈10.5 人日）**：A01 统一主路径、A03 材料卡片、A04 原图放大、B02 商品内补料、C03 待提交逐项。**先做统一材料卡片，再改页面**——A01 / A03 / B02 共用它，三处各写一遍就是返工。
3. **第三批 · 差异化**：A02、A05、B01、B04 都有前置卡点（真实读屏 R01 / OCR 坐标 / 来源身份字段），**卡点没解不要开工**，否则只能做外壳。

验收：每批跑 `.\gradlew :app:testDebugUnitTest`；第一批额外补「五个页面对同一 `(phase, job)` 输出一致」的断言。

## 2026-12-05 · 送料时能标来源了

`SubmitItem` 加了 `provenance`，缺省 `USER_NOTE`（用户手输的说明，不会产生 VALUE 点）。分享 / 粘贴对方原文的入口请显式传 `OBSERVED` / `SHARED`，否则卖家原话会被降级成「用户理解」。

`MaterialInfo` 也带 `provenance` 了，材料卡片可以据此显示「我的说明 / 卖家原话」。

## 2026-12-06 · 未归类的确认点必须单独标出

来源 P80。契约上 `ConfirmPoint` 新增 `scope`：`IN_GROUP`（锚点落在某个已归类商品组里）与 `UNGROUPED`（锚点全在未归类材料上，**没有分组约束**）。

D 侧已改完引擎，A 侧的四处渲染也已补（`ProductDirectoryScreens.kt` / `HomeScreen.kt` / `PointDetailScreen.kt` / `TradeDialogueScreen.kt`），但这几处**必须一起守**：

1. **`groupPoints("UNGROUPED", …)` 不能再返回空**。它以前第一行就是 `if (key == "UNGROUPED") return emptyList()`，导致锚点全在未归类材料上的点在整个界面上不存在。现在返回「`groupKey` 为空且锚点全在该组材料上」的点。
2. **商品详情页的「待确认」整段不能在未归类时跳过**。它原本包在 `if (!group.ungrouped)` 里，未归类页连标题都不渲染。
3. **未归类组的 `pendingCount` 不能硬编码 0**（`EngineApiImpl` 的 `listGroups`）。现在是 `pendingByGroup` 里把「点没带组号、锚点材料也没归属」的归到 `UNGROUPED` 再计数。
4. **文案前缀**：`HomeScreen` 清单行、`ProductDecisionSections` 分组行、`TradeDialogueScreen` 严重度、`PointDetailScreen` 的说明，都要能区分 `UNGROUPED`——写「未归类 · 跨商品需复核」。不要只换个颜色或图标，用户在灰阶截图和读屏里也必须能看出来。

验收断言（`ProductApiAlignmentTest` 已有一条反例，改动时会被它挡住）：未归类页的「待确认」计数与下面列表条数必须一致；`scope == "UNGROUPED"` 的点不得出现在任何已归组商品的列表里。

模拟器实测已过（2026-12-06）：未归类页显示「待确认 1」+「未归类 · 跨商品需复核 · 必须问 · 这份截图是哪个商品的报价？……」。

## 2026-12-07 · P82 整改交付（A）

以 [整改总表](../../docs/plan/整改总表_20261207.md) 和 D 已交付的 e8f78dd 为准。

- E-01/E-02/E-04：商品归纳与横向对照共用 `comparisonAnchor`，保留 D 的百分比 box；证据图按原图尺寸映射像素坐标，长图在限高可滚动容器内定位并绘制标记；文本证据只高亮确切可定位的引文。
- 证据页三态：已核实且有坐标 → 原图标框；已核实但无坐标 → 文本匹配或提示人工查原图；未核实 → 标题「模型转述（未逐字核对）」及「模型引文（可能改写）」，不把模型说法当作结论。当前 D 的 LeadRef 不提供可信 box，A 不画框。
- L-A1～A3：会话商品目录、对话、旧核对总览共用折叠组件；只消费 listUnverifiedLeads，不混入确认点及其计数；跨商品标注并折叠详情，未归类显式标注；不提供确认/跳过/误报。
- E-05/E-06/E-07/E-08/E-09/E-10：缺席与未分析分开，价格缺席可补抓截图；无商品页标题按屏序号显示；步骤条降为非交互图例、空态提供添加材料入口；目录消除重复时间及计数；技术文案人话化；新建交易直接进入添加材料。
- 待确认点数与待分析材料数分别消费 pendingCount / needsAnalysisCount，缺席待确认规则仍归 D，不在 A 生成。

验收：契约 530 项通过；app 90、engine 281（2 跳过）、collect 28 项，0 失败；assembleDebug、lintDebug、前端边界检查通过。Pixel 7 API 35 arm64 模拟器安装、冷启成功。未对全部真实交易的长图定位与 Lead 交互逐页完成视觉验收；不把启动冒烟当成端到端验收。

## 2026-12-08 · 分工 v0.6 对你的口径

[分工 v0.6](../../docs/plan/分工.docx) §2 改为「送模型的数据」：D 一次送全量材料，读屏截图必送（发请求前压到长边 1024），A 侧要能看到本轮覆盖：

- 能看到本轮覆盖了几份材料（payload 里有多少 `material_id`）；
- 确认点展示与一键复制；
- `listUnverifiedLeads` 单独成区、不混进待办、不计入待确认数；
- `skipped` / `truncated` / `duplicates` 三种失败分开说，不合并成「部分失败」；
- 截图必送与压缩（长边 1024）是 C / D 的事，A 的接口与页面不用改；缺图或压缩失败会在报告里留计数，按失败可见口径展示；
- 验收看的是「三类结论分得清 ＋ 每条能点回原文」，不新增页面。

## 2026-12-08 · 商品级补料与 provenance（P85）

**改了什么**：`EntryPoint` 分享 / 选图 / 粘贴分别显式传 `SHARED` / `OBSERVED` / `USER_NOTE`；`MainActivity` 的分享文字传 `SHARED`；`MaterialsViewModel.submitText` 传 `USER_NOTE`，`prepareImages` 按触发器传 `OBSERVED` / `SHARED`；新增 `submitGroupText` / `submitGroupImages`，商品详情页「补充材料」弹窗可写文字或选图，文字 `USER_NOTE`、选图 `OBSERVED`，并带当前 `groupKey`；`ProductDetail` 多两个回调，`DecisionApp` 接线。

**为什么**：A 此前从不传 `provenance`，D 一律按 `USER_NOTE` 落库，本机贴图 / 分享图被当成「用户说明」，抽取空点；补料没有商品归属，只能整页重来。

**待提交存储**：`PendingMaterials` 升 v2，保存 `provenance` 与 `groupKey`，读 v1 时按 `USER_NOTE` 兜底——应用重启 / flush 不再丢来源。

**验收**：`:app:testDebugUnitTest` 通过；商品详情补一条文字后，材料出现在该组、`provenance=USER_NOTE`，同会话 `points` 非空。真机补料入口未走查。

## 2026-12-13 · Precaution 提示层（两级：会话级参数 + 商品级逐项）

契约 §12 已落（`contracts/schemas/precaution.schema.json`），与确认点分开：不进待确认、不计入未确认数、不影响首屏排序。fixture 在 `contracts/fixtures/used-camera/precaution.json`。

**你交什么（两处界面）**：

- 会话页「这类商品该看什么」卡：`listPrecautions(sessionId)` 出会话级 `session_dimensions`（3–5 条参数），每条 `name` ＋ `why`，可选 `ask`（一键复制）＋ 来源标签；只列清单，不针对具体商品。
- 商品页「本品参数逐项」小节：`listPrecautions(sessionId, groupKey)` 把会话级参数在本商品上逐项展开——`PRESENT` 显示材料值（可点原文），`ABSENT` 显示「材料没写」＋ 建议补什么，`UNVERIFIABLE` 按「没提」显示；`REQUIREMENT` 显示 `metric` ＋ `actual_value` vs `required_value` ＋ `verdict`（`UNKNOWN` 显示「材料没写，去问卖家」，不显示差距）。
- 按商品名搜到的外部标称（`check.external`）：在对应参数下显示「外部标称 · value」＋「同型号 / 同系列，未确认具体版本」标签＋搜到的商品标题＋来源标签（已核验/未核验；网址打不开标「未核验 · 出处网址打不开」并计入未核验）；展开后认到的商品与来源详情按网址归并；只作对照，不替换材料值、不判矛盾、不进待确认；某组一条都没有时显示「这次没有找到与本品型号/系列对得上的规格页，别款参数没有贴进来」（2026-12-18 审阅修正）。
- 本品特有的 `extra_checks`（0–2 条）接在小节末尾，不与会话级参数混排。
- 用途输入（自由文本＋标签）调 `setUseCase`，返回 `EngineResult<Precaution>`。

**不做**：不把这些条目标成「待确认」、不合并进确认点列表、不加「建议买 / 别买」、不自己算 `verdict`（D 给）。商品级必须覆盖会话级每个参数（A 不增删覆盖项，只渲染 D 给的 `checks`）。

**待接**：无；`EngineApi.listPrecautions` / `setUseCase` 已由 D 在 2.0 实现，A 按上面的投影渲染。

## 2026-12-18 · 删除交易（硬删）

**改了什么**：会话目录每行尾「⋯」菜单新增「删除交易」，确认框写明材料原文、核对记录与报告一起从本机删除、无法恢复；`SessionViewModel.deleteSession` 调 `EngineApi.deleteSession(sessionId)`；删除当前会话时清空 `SessionUiState`、`activeSession` 与组范围，恢复提示指向上一笔未删会话；`DecisionApp` 删除当前会话前先停 `manualCapture`；商品目录删除确认文案同步为硬删口径。

**为什么**：2.0 需要用户能删除整笔交易；与原先未合入的软删方案不同，本轮用户明确选择硬删（材料与记录不保留）。

**验收**：`SessionDirectoryTest` 新增删除当前会话后清空状态与提示；`EngineApiSessionTest` 3 项硬删；`:app:testDebugUnitTest`、`:app:assembleDebug` 通过。平板（设备 0302105046581540）已安装本次 APK，实测行尾「⋯」→「删除交易」→ 确认框显示与取消正常。
