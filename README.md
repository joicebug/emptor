# emptor · 交易有据

买之前，先问清楚。

用户把商品页、聊天记录、报价单丢进来，系统核出**矛盾 / 缺席 / 偏差**，告诉他「这笔交易还有哪几件事没确认」，并给出一句可以直接发出去的话。

> 参赛：第二十届全国大学生软件创新大赛 · 赛题 2「AI 融入日常 · 消费选择与生活决策」
> 本仓库：v0.5 工程基线（2026-11-12）。四个接口已冻结（schema v1.0），四模块骨架已建，四个人可以从第一天并行开工。

## 1. 先把定位钉死

这是**决策助手**，不是取证工具。用户来是为了「这单要不要下、下单前还得问什么」，不是为了存证。

- 系统按重要性给四样东西：还有哪几件事没确认 → 每件事该怎么问 → 为什么这么判断（每条能指回原文）→ 顺手留下的底稿（证据包；当前先做原始材料导出）。
- 验收一句话：用户看完第一屏，应该能直接去问卖家；如果他只想「先存起来」，说明产品偏了。
- 证据包是决策可信的底座、决策失败后的兜底，但它是后台能力，不是对外主卖点。
- 2.0 的“全循环”口径：买前核验与买后原始材料导出已可用；画像仍是冷启动占位，端侧只记录确认 / 跳过 / 误报等维度级行为，未上传、未聚合，也还没有用于下一次购买。对外不把“全循环已实现”当卖点。

## 2. 一条数据流，四段边界

```text
                    用户
            ┌────────┴────────┐
         C 采集             A 前端
    读屏/截图/剪贴板      首屏/详情/高亮
            │                 │
            └── CaptureBundle ─┘
                      │
                      ▼
                 D 接口层
   ① 落盘＋sha256　② 按会话组装全部材料　③ 一次调模型
   ④ 严格子串校验　⑤ 比对出确认点
   ⓖ 归组（一个会话里的材料分成几个商品）
   ⑥ 提示层：会话级参数清单＋商品级逐项（不进发现）
                      │
        ┌─────────────┴─────────────┐
   组内核对 ConfirmPoint[]    跨组对照 CrossGroupTable
        └─────────────┬─────────────┘
                      ▼
                  A 渲染
```

一个会话里可以有几个商品：先由 `ProductGrouper` 按采集连续性 / 页面框架把材料归组，**归不进的进「未归类」、不硬分**；同一商品组内才跑模型与减法，**跨组只按维度拼一张表、不调模型**，所以不会出现 A 商品的价格去跟 B 商品比。流程细节见 [多商品分组与横向对照_功能流程_20261130.md](docs/plan/多商品分组与横向对照_功能流程_20261130.md)。

**B 不在这条链上**：B 交三份提示词文件，D 加载执行；改提示词不动 D 的代码，换模型不改 B 的文案。如果每次调模型都要经过 B，B 就成了第二个单点。

四个接口的格式只写一遍，在 [contracts/](contracts/README.md)。提示层 Precaution（购前须知，分两级：会话级「这类商品该看哪些参数」＋ 商品级按组逐项展开）不走这四个接口：它由 D 在确认点之后生成，按会话落 `reports/precautions/<session_id>.json`，只作提示、不进 `findings`、不计入待确认；格式见 [contracts/README.md](contracts/README.md) §12。商品级 `checks[].external` 是第二次按商品名搜到的本品标称（来源只留 `SEARCHED`/`UNVERIFIED`），在对应参数下展示，不替换材料值、不判矛盾。

本阶段（2026-12-08 起）改的是**送模型的数据**：一个会话一次调用，把本会话全部材料的 View（文本全文、读屏条目、图片原图与 OCR 行，读屏材料截图必送）一起送给模型，模型一次返回带 `material_id` 的线索，D 仍逐条回锚校验；超预算按商品组/材料顺序切分并在报告里可见。截图发请求前压到长边 1024 以内，只压尺寸、不改内容。View 字段不变、单份 schema 不升版。测试期出站不遮盖；送什么/模型返回什么/验收五条见 [`docs/plan/分工.docx`](docs/plan/分工.docx) §2，测试期约定与已知未完成见 §8。

## 3. 目录地图

| 目录 | 归谁 | 放什么 | 其他区 |
|---|---|---|---|
| `contracts/` | **D** | 四个接口的 JSON Schema、演示 fixture、契约说明 | 只读 |
| `contracts-kotlin/` | **D** | 四个接口的 Kotlin 数据类（`:app` / `:collect` / `:engine` 共用的唯一代码区，纯 JVM） | 只读 |
| `engine/` | **D** | 落盘 / 哈希 / 去重 / View 组装 / 调模型 / 严格子串校验 / 比对 / **商品分组与跨组对照** / **提示层 Precaution（会话级参数＋商品级逐项、外部标称、用途门槛）** / A 侧接口 | 只读 |
| `app/` | **A** | Compose 界面：首屏、详情、原文高亮、三个送料入口、**商品对照** | 只读 |
| `collect/` | **C** | 读屏、截图、剪贴板 → CaptureBundle（库模块，`AccessibilityService` 与清单在库内） | 只读 |
| `collect/preview/` | **C** | 采集试用版 APK，挂成 `:collect-preview`（工具性质，不算四模块之一） | 只读 |
| `prompts/` | **B** | 四份提示词（抽取 / 查证 / 确认点生成 / 购前关注点）、六类判定条件、违禁词、可发送话术 | 只读 |
| `tools/` | **D** | 脱离 App 可跑的校验脚本（标准库即可） | 只读 |
| `docs/plan/` | 全员可读 | 三份方案文档（分工 v0.6）+ 阅读索引 + 待决问题 | 只读 |
| `team/<代号>/` | 各自 | 个人工作区说明、首日任务、验收标准 | 只读 |

四模块骨架（`settings.gradle.kts` ＋ 四个模块 ＋ wrapper）已由 D 建好；C 的采集试用版 `collect/preview` 另外挂成 `:collect-preview`，它是工具性质的第五个模块，不在四模块口径内。模块名、包名与版本基线在 [docs/plan/工程初始化.md](docs/plan/工程初始化.md) 里定死。D 已在本机 `F:\dsh\toolchain` 跑通 `:engine` 单测、`:app:assembleDebug` 与 `:collect` 单测；装机与模拟器验收仍需有 Studio 的机器按 §8 执行。

## 4. 四个接口（一句话版）

| # | 接口 | 方向 | 形态 | 谁定格式 |
|---|---|---|---|---|
| ① | CaptureBundle | C → D（A 送料也走这条） | `.json` 节点树 / `.png` / `.txt` ＋ 元数据 | D |
| ② | View | D → 模型（B 的输入；2026-12-08 起一次可含多份） | `materials[]`（View 数组，按 seq；单份 `items[{text, box, align, depth, vid}]`；读屏材料附截图，必送，发请求前压到长边 1024） | D |
| ③ | point JSON | B → D（模型输出） | `points[{dim, state, value_raw, quote, box}]` | schema 由 D 定，内容由 B 填 |
| ④ | ConfirmPoint | D → A | 结论 ＋ 锚点 ＋ 风险等级 ＋ 状态 ＋ 所属商品组，配 A 侧接口④全量 | D |

A 只能通过 `EngineApi` 的接口④全量（清单见 [contracts/README.md](contracts/README.md) §3）拿数据、送料、改状态，返回值统一是 `EngineResult`。A 不读数据库、不触发分析、不自己编状态。

提示层是另一条：`listPrecautions(sessionId, groupKey?)` 出会话级参数清单与按组逐项展开（写了什么 / 没写什么 / 有什么问题）及用途门槛，`setUseCase(sessionId, raw, tags?)` 记用途。条目带来源三档（已核验 / 未核验 / 模型常识）与逐项状态（材料已写 / 没提 / 核不上），不进四个接口、不进证据包，详见 [contracts/README.md](contracts/README.md) §12。v1.1 起多三个商品组接口：`listGroups`（组名、材料数、待确认数；未归类以 `UNGROUPED` 行返回）、`setMaterialGroup`（批量改归属，`groupKey` 空 = 移入未归类）、`getGroupTable`（六维对照表，`cells` 与组同序；每格带 `status`，空值分「没写」与「未分析」两种）。**v1.2 起每份材料带 `provenance`**（`USER_NOTE` 用户自己写的 / `OBSERVED` 看到或采集到的 / `SHARED` 分享转发的对方原文；`CaptureBundle` 必填，`View` 随材料带过来），模型据此判断「谁作出的承诺」。

## 5. 五分钟开工

```powershell
# 1) 看一眼哪份文档最大（10 分钟）
Get-Content docs\plan\README.md

# 2) 找到你的区
Get-Content team\A-前端\README.md      # 或者 B-提示词 / C-采集 / D-接口层

# 3) 契约自检：必须输出 OK
python tools\check_contracts.py

# 4) 拿 fixture 开工，不等别人
```

## 6. 硬红线（摘要，全文见《项目约定》§8）

1. 模型出的每一条结论，后面必须有一个**非模型**的校验步骤；没有校验的模型输出，不允许出现在用户面前。
2. 能写成确定代码的判断，就不交给模型。金额、日期、型号、条款可复算的，归代码。
3. 每条结论必须落回 `material_id + box + quote`；落不回的一律丢弃并计数。
4. 只传数据，不传行为：D 不调 C 的方法，A 不读 D 的文件。
5. 不对交易下安全结论，不做法律定性，不对第三方定性（假货、诈骗）。
6. 文档、代码、注释、提交信息、包名里不出现学校、指导教师、真实姓名。

## 7. 技术栈

| 层 | 选型 | 约束 |
|---|---|---|
| 端侧 | Kotlin + Jetpack Compose | minSdk 29（`MediaStore.OWNER_PACKAGE_NAME` 要 Android 10） |
| 存储 | Room（SQLite）＋ App 私有目录 | 五张表 ＋ 一张计数表；不出端；**第二步才接入**（首日不接 KSP） |
| 指纹 | SHA-256（8 KB 流式）＋ pHash | 只证明「可检测篡改」，不写「不可篡改」 |
| 网络 | OkHttp 4.x | HTTPS，30s 超时，失败重试 1 次 |
| 解析 | Jsoup | 只查白名单域名 |
| OCR | ML Kit Text Recognition v2 | 端侧，只当独立校验源，不当主线 |
| 无障碍 | AccessibilityService | 可选授权；WebView 与自绘页面是盲区 |
| 云端 | 多模态 / 文本 LLM | JSON Schema 强约束；关闭训练与留存 |
| 校验脚本 | Python 3.11+，jsonschema | `tools/check_contracts.py`，不依赖 App |

## 8. 分支与提交

- `main` 只收 PR：所有人（含队长）从 `feat/<主题>` 起，push 后开 PR，队长 review 后 Merge；`dev` 已废弃。队长急事可在 GitHub ruleset 的 bypass 里直推。
- 流程：`git switch -c feat/<主题>` → 提交 → `git push -u origin feat/<主题>` → GitHub 点「Compare & pull request」→ 队长 Merge。
- 提交信息：`feat|fix|docs|refactor|test: 一句话做了什么`。
- 动 `contracts/` 的提交必须单独一个 PR，并在描述里写「影响 A/B/C 哪一方」；合并前 `python tools/check_contracts.py` 必须 OK。

## 9. 当前状态

| 项 | 状态 |
|---|---|
| 四段工作区 | ✅ 已划分，说明在 `team/*` |
| 四个接口契约 | ✅ schema ＋ fixture 已冻结（v1.0） |
| 演示 fixture | ✅ 三份材料 + 3 个确认点（示例用二手相机，产品不限品类） |
| 提示词 | 🟡 只有骨架与 TODO，B 接手 |
| 送模型的数据 | 🟡 会话级一次送全量材料、读屏截图必送（v0.6 定，代码与 `prompts/extract.md` 未改；长边 1024 压缩、多材料 points 拆分落盘未实现） |
| Android 工程 | ✅ 四模块已建；本机 `:app:assembleDebug` 通过（2026-11-12，APK 24 MB，`assets/prompts/*` 已打进包）；装模拟器/真机验收见 `docs/plan/工程初始化.md` §8 |
| 契约层数据类 | 🟡 `contracts-kotlin` 已建空模块，四接口数据类第二步迁入（`待决问题.md` P14） |
| 校验脚本 | ✅ `python tools/check_contracts.py` 输出 `OK` |