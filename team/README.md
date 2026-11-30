# team · 四个人的工作区

一条数据流，四段边界。每个人只对自己那一段负责，段与段之间只靠数据相连。

| 代号 | 一句话 | 工作区 | 交给谁 |
|---|---|---|---|
| **C** | 把屏幕变成字节 | `collect/` | 文件（CaptureBundle）→ D |
| **D** | 把字节变成判断 | `engine/`、`contracts/`、`contracts-kotlin/`、`tools/` | 结构（View / ConfirmPoint / EngineApi）→ B、A |
| **B** | 决定判断依据什么 | `prompts/` | 文件（三份提示词 + 规则 + 话术）→ D |
| **A** | 把判断变成能看懂的东西 | `app/` | 页面与文案 → 用户 |

## 协作节奏

- **fixture 先行**：第一天所有人拿 `contracts/fixtures/used-camera/` 开工，不等别人。
- **接口冻结**：四个接口的格式只写在 `contracts/`，改一次通知下游一次。
- **每日 15 分钟**：昨天做完什么、今天卡在哪、有没有动契约。
- **周复盘**：`docs/plan/项目约定.docx` 0.3 表逐行确认，未同步的当场定人。

## 交接点

| 从 → 到 | 交什么 | 谁定格式 | 坏了谁先查 |
|---|---|---|---|
| C → D | CaptureBundle 文件 + 元数据 | D | C 先看字段齐不齐，D 再看落盘 |
| A → D | 同 ①，走 `submitMaterials`（D 自己写盘，不调 C 的 writer） | D | A |
| D → B | View | D | D 先看 View 缺不缺字段 |
| B → D | 三份提示词 + point JSON 输出 | schema 归 D | B 先看 quote 命中率 |
| D → A | ConfirmPoint + EngineApi（v1.1 起含商品组 `listGroups` / `setMaterialGroup` / `getGroupTable`） | D | D 先看返回结构，A 再看渲染 |

## 三条共同规矩

1. 只传数据，不传行为：D 不调 C 的方法，A 不读 D 的文件。
2. 不在自己这一段里替别人做判断：C 不解析字段，A 不算风险，B 不下结论。
3. 谁改契约谁跑 `python tools\check_contracts.py`，并在群里说影响谁。

## 2026-11-30 · 多商品分组（P66 阶段 A，全员按这份开工）

一句话：**组内核对、跨组只对照、不判断哪个更好**。流程单一事实源是 [`docs/plan/多商品分组与横向对照_功能流程_20261130.md`](../../docs/plan/多商品分组与横向对照_功能流程_20261130.md)，本表只是分工索引。

| 人 | 这一轮做什么 | 估时 |
|---|---|---|
| D | 契约 v1.1（**已落**）→ `ProductGrouper` → 组内过滤 → 抽点净化 → `CrossGroupTable` → 三个接口（`listGroups` 带统计、`SessionInfo` 带组数/待确认数） | 4 天 |
| A | 三层目录：首页会话目录 → 会话详情商品目录 → 商品详情（待确认/材料/原文依据）；横向对照页；改归属；删材料 Tab 与 `MultiProductNotice` | 3.5 天 |
| B | `extract.md` v1.7 推荐位不抽；`verify.md` v1.7 只在组内比 | 1 天 |
| C | 本轮不改代码（`page_title` 缓议） | 0 |

验收口径：同会话「A 页 + A 聊天 + B 页 + B 聊天」不出现 A 价 vs B 价；`mt_0006` 不抽推荐位；无 `seq` 进未归类且不参与核对；**首页只有会话行，商品与对照都在第 2 层以下**。正确率策略见 `待决问题.md` P68。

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
