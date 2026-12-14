# prompts · B 的工作区

B 只交文件，不写代码，不参与运行时。D 在调模型前加载这里的提示词与规则；改提示词不动 D 的代码，换模型不改这里的文案。

## 目录

| 路径 | 内容 | 版本 |
|---|---|---|
| `extract.md` | 抽取提示词：会话级批量 `materials[]`（或单份补跑）→ point JSON（接口③）；`provenance`、带图判据、营销价不算商品价 | v2.0 |
| `verify.md` | 查证提示词：points + 分组上下文 + 抓取正文 → 发现候选（S9，D 内部结构）；跨组不比价；「不适用」不等于「缺失」 | v1.10 |
| `confirm_points.md` | 确认点生成提示词：findings + 画像 → 确认点候选（S12）；锚点必须同组 | v1.7 |
| `grouping.md` | 归组提示词：页摘要 + 已有组与六维表 → `{"groups":[{title,material_ids}],"ungrouped":[]}`；§2.5 先判这一页是不是商品页 | v1.3 |
| `rules/six-class.md` | 六维 33 条确认点判定条件（清单 #6）；§0.3 先判维度对这件商品成不成立 | v1.4 |
| `rules/banned_words.txt` | 违禁词表（拦），38 词 + 灰名单 + 放行词 | v1.0 |
| `rules/trade-signals.md` | 自动采集增强方案参考（清单 #8）；当前版本没有运行时消费者，现行采集及入库规则见该文件 §7 | v1.2 |
| `rules/source-authorship.md` | 来源身份（B04）：用户说明 vs 卖家原话；含 `provenance` 字段规格（D 已交付）与 A05 的 OCR 修订口径；规则文档，不加载运行时 | v1.1 |
| `phrasing/sendable.md` | 可发送话术：六维 × 两场景 30 组 + 服务换算 + 多商品对照；§2.8.1 售后按商品实际项问 | v1.3 |
| `tests/cases.md` | 20 组边界用例与期望输出（含服务预付、推荐位/跨商品、归组回归、来源身份） | v1.4 |
| `advice.md` | 建议层：只给关注点（`CHECK_FIRST` / `WATCH`），不做购买推荐（P67） | v2.2 · 未接入 |
| `insight.md` | 购前提示层：会话级「这类商品该看什么参数」+ 商品级「本商品逐项写了什么、缺什么」+ 按商品名搜到的外部标称（须对得上型号/系列）+ 用途门槛；只作提示、不进 findings | v0.9 · 已接入 |

## 三条硬规矩

1. **能在代码里判定的，不写进提示词**；写进提示词的，后面必须有一道代码校验兜着（D 的校验器）。
2. **模型只输出原话，不做换算**：写「七天」，不写 `7`；写「4500」，不写 `¥4500.00`。换算交给代码。
3. **提示词不许改变输出结构**：字段由 `contracts/schemas/points.schema.json` 定死，多一个字段 D 会丢，少一个字段 D 也会丢。

## 版本与交接

- 文件名不变，版本写在文件头：`> 版本 v1.0 · 2026-11-16 · 改了什么`。
- **D 怎么加载**：`:engine` 把仓库根的 `prompts/` 挂进 APK 的 assets（`rootProject.file("prompts")`，见 `docs/plan/工程初始化.md` §5），运行时用 `BuildConfig.PROMPT_DIR`（值为 `prompts`）打开 `extract.md` / `verify.md` / `confirm_points.md` / `insight.md` / `grouping.md`（归组，P72；允许缺失，缺了用代码里的 DEFAULT 兜底）。`advice.md` 暂未被加载（P67 后仍是未接入状态）。**文件名与相对路径不能改**，改了要当天通知 D。
- **`grouping.md` 是唯一允许缺失的一份**（2026-12-03 定，v1.0 已交）：D 保留 `engine/.../group/GroupingPrompt.kt` 里的内置兜底，只在文件缺失或加载失败时生效；文件在就用文件。它的输出结构（`groups[].title` / `groups[].material_ids` / `ungrouped[]`）由 D 的 `GroupingOutput` 解析器定，**不是 `contracts/schemas/` 里的契约**，但改字段同样要当天通知 D。
- `rules/` 与 `phrasing/` 是**文档，不是运行时加载项**：D 只读 `banned_words.txt`（校验器），其余是 B 与调参时人看的口径。
- 交接方式：`prompts/` 下是纯文档（`*.md` / `*.txt`），按 `AGENTS.md` §6 直推 `main`，不占 `feat/` 分支；推完在群里说一句「extract.md 到 v1.8，输出结构未变」。**若改了输出结构或运行时加载方式（文件名、目录、加载时机），当天通知 D**——那是 `AGENTS.md` §5 的契约流程，不能只推走了事。

## 怎么验

拿三份 fixture View 当输入，人工或让模型跑一遍，输出与 `points/mt_000x.points.json` 对齐：

- 字段一个不多一个不少（不许出现 `verifiable` / `conf` / `point_id`）；
- 每条 `quote` 都能在 `items[].text` 里逐字找到；
- `MISSING` 的点没有 `quote` / `box`；
- 没有把「明确没有」写成「没提」；
- 再看 `tests/cases.md` 的 19 组断言，逐条对。

`python tools/check_contracts.py` 会替你核 fixture 的形状与 quote，但**核不了提示词**——提示词的效果只能靠人工或跑模型验。

## 现在缺什么

B 的交付物已齐（三份提示词、六类判定、违禁词、话术、交易信号表、测试用例）。剩下的是**等别人的东西**和**调参**：

| 缺 | 等谁 | 影响 | 状态 |
|---|---|---|---|
| ~~白名单域名（清单 #5）~~ | ~~D~~ | D 已落 `tools/allowlist.txt`（品牌官网 / 平台规则页 / 消协市监，10 条），`verify.md` §5 与它一致 | **已解决** |
| ~~`verify_input` / `candidates` 升成 `contracts/schemas/`~~ | ~~D~~ | P13 已裁决（2026-11-23）：查证输入**不进契约**，B 只维护提示词 | **已关闭** |
| 抓取正文的裁剪策略 | D | 现在不假设正文长度，长正文可能吃满上下文 | 等 |
| ~~六类判定规则的回灌~~ | ~~B~~ | 已在 `confirm_points.md` v1.7 §3.5 落地：四类 → 确认点的映射表（处理方式、`dim` 取法、四条不出、1:1 与三个例外） | **已解决** |
| 真实截图校准 | B + C | 随采用交易词表的版本启动，见 `trade-signals.md` §7 | 后续版本 |
| ~~三份 fixture 的 `points` 与本文口径对齐~~ | ~~D~~ | 已在 `db65120` / `3a519d9` 对齐 | **已解决** |

## 与 fixture 的两处差异（已由 D 解决，2026-11-16）

评审提交 `db65120` 已按 B 的意见改好，`check_contracts.py` 仍 `OK`：

1. `points/mt_0002.points.json` 的「无发票」`state`：`VALUE` → `NONE`（与 `extract.md` §4.1 一致）。
2. `confirm_points.json` / `summaries/ready.json` 的 `cp_0003` `severity`：`1` → `2`（与 `six-class.md` UNTIL-1 一致）。

同一提交还补了 `points.schema.json` 的 `state` 四态描述、把 `view.schema.json` 的 `page_kind` 缺省口径改成「按 `OTHER`，不许模型猜」——后者原本就是 `extract.md` §1 第 2 条的写法，现在契约里也有依据了。

仍然成立的一条：`fixture` 的三份 points 是**形状样例，不是完备性基准**——按 `extract.md` 的拆点规则，真实模型会抽出比 fixture 更多的点（例如 mt_0002 的「成色：99新」「快门数：未标注」应当出点）。验收看「规则是否被遵守」，不看「点数是否相等」。

## 评审意见的落实（`docs/plan/评审_B提示词分支_20261116.md`）

| 条目 | 处置 | 落在哪 |
|---|---|---|
| P0-1 示例里写枚举占位符 | 已改：输入示例换成具体值 `A11Y_TREE` / `CHAT`，枚举另起一行写；同病另修 `verify.md` §4 与 `confirm_points.md` §1 的两处 | `extract.md` §1 |
| P0-2「不许包一层」写反 | 已改：顶层就是这个对象本身，`{"points": {…}}` / `{"data": {…}}` 都不许 | `extract.md` §2 |
| P1-2 `grade` 的去处 | 已加一句「`grade` 只给 D 分层用，不进任何契约文件」 | `verify.md` §4 |
| P1-3 `profile` 字段名 | **未改**，等 P13 定结构；先补了「取值是 `risk` 不是 `dim`」的说明 | `confirm_points.md` §1 |
| P1-1 `page_kind` 缺省 | B 侧无需改（原本就写了按 `OTHER`），D 已改 schema 描述 | — |

## P24 裁决：「原装，带两电一充」归 `WHAT`

D 在 `docs/plan/待决问题.md` P24 里留了一条「待 B 确认」：`points/mt_0001.points.json` 第四条现记 `BASIS`，问该记 `BASIS` 还是 `WHAT`。B 的裁决（2026-11-17）：

**归 `WHAT`，`state` 由 `VALUE` 改 `UNVERIFIABLE`**，`value_raw` / `quote` / `box` 不动：

```json
{"dim": "WHAT", "state": "UNVERIFIABLE", "value_raw": "原装，带两电一充",
 "quote": "原装，带两电一充", "box": [50.0, 75.0, 96.0, 78.5]}
```

理由：① `WHAT` 的定义里明写「成色、配件」，且举例就是「带两电一充」；`BASIS` 只收凭证与核验手段（发票、序列号、授权、报告、验货宝）。② 若「原装/正品」都算「凭什么信」，`BASIS` 会吞掉所有真伪宣称，和发票、验货混在一层，减法时排不出序。③ `原装` 无凭证、不可证伪，按 `extract.md §4.1` 只能是 `UNVERIFIABLE`，留 `VALUE` 等于教模型「卖家自述就是事实」。

B 这边同步改了（`extract.md` v1.2）：§3.1 新增「真伪修饰随所属对象归维」规则、§4.1 对照行的「原装电池」改 `WHAT`、例 2 的输出改 `WHAT` / `UNVERIFIABLE`，并把 `six-class.md §6` 的 `BASIS` 边界写清。D 已在 `3a519d9` 按同一段 JSON 改好 fixture，本条关闭。

## 催办里的两条（2026-11-18）

`docs/plan/待决问题.md` 顶部催办表里 B 那行有两问，答复如下：

**① 图片材料的 `vid` 恒空、`depth` 恒 0，提示词口径改不改？——改，已改（`extract.md` v1.3）。**

`§1.1` 新增一张表，把三种 `kind` 能提供什么写死：`A11Y_TREE` 有真 `vid`/`depth`；`IMAGE`（OCR）的 `vid` 恒 `""`、`depth` 恒 `0`，**不是信息，是没信息**；`TEXT` 全空。并规定图片材料的判据回到**文字内容 + 纵向位置**（`¥`/「价格」→ `MONEY`，「键：值」→ `WHAT`，OCR 断行拼错就记 `unreadable`），不许按层级推理。顺带把 `§1` 第 3 条的 `align` 说清：它只表版面位置，只有聊天材料才等价于「谁说的」——商品页的「价格靠右」不代表卖家在承诺。

**② `extract.md` / `six-class.md` 的 v1.2 是否已按 P24 改完？——已改完并已合入 main。**

`06e050b` 合了 `feat/b-p24-dim`，D 的 `3a519d9` 同步改了 fixture；`check_contracts.py` 仍 `OK`。

## 与 D 的 ④⑤⑥ 实现对齐（2026-11-18）

D 的 `Verifier` / `ConfirmRules` 落地后，提示词这边跟着收敛了三处（都是「本来就这么想的，但没写死」）：

| 提示词 | 对齐了什么 | 依据 |
|---|---|---|
| `verify.md` v1.2 | `grade` 只写 `IN_MATERIAL`/`STRONG`，且声明 D 会按 refs 重算；`WEAK` 作废（没快照的候选直接不出） | `Verifier.gradeOf()` |
| `verify.md` v1.2 | 四类的出处条数硬门禁：`CONTRADICTION` 2 处不同来源、`ABSENCE` 至少 1 条材料内对照物、`DEVIATION`/`MISMATCH` 2 条 | `Verifier.check()` |
| `verify.md` v1.2 | 「否定残片」：`不无没未非免勿莫` 开头的引文不能截成肯定句（「不包邮」里不能引「包邮」） | `CitationValidator` |
| `confirm_points.md` v1.2 | 合并条件从「同维度」收紧为「同维度 **且锚点重叠**」；新增 §3.4 硬门禁六条 | `ConfirmRules.mergeByDim()` |

同时**正式向 D 表态**：`verify.md` v1.2 就是 B 的定稿口径，`verify_input` / `candidates` 可以升成 `contracts/schemas/` 了（P13 最后一步在 D）。




## 全品类口径收口（2026-11-25，配合《项目约定》v0.9 §6.4）

《项目约定》v0.9 把场景卡从「个人卖家（二手）」扩成**卖家性质 × 交易形态**四行（实物 / 服务预付），并明确「品类本身不进入场景卡」。v1.3 那一轮已经改了 `confirm_points.md §6.1` 与 `sendable.md`（表头改「实物」、新增 2.7 服务预付换算）；这一轮把剩下的缺口补齐：

| 文件 | 补了什么 |
|---|---|
| `extract.md` v1.4 | §3 加「不预设品类」（数码只是示例，服务预付同样按六维抽、不许少抽维度）；新增 §3.2 服务预付的六维换算法（六个维度在服务里的落点 + 「没有验货宝/成色/序列号，换成合同/资质/排课」两条口径） |
| `confirm_points.md` v1.4 | §6.2 补「商家 × 服务预付」一组：退费规则（COND）、课时与有效期（UNTIL）、发票（BASIS）、经营资质（WHO）——四组与 v0.9 §6.4 的四行一一对应 |
| `six-class.md` v1.3 | 判定条件 29 → **33 条**：WHAT-6 服务内容缺项、COND-7 退款规则缺失、UNTIL-5 有效期/开课时间缺失、BASIS-6 合同与资质缺失，各带服务类正例 |
| `verify.md` v1.3 | §3.1 边界表补 3 组服务类（保过／包就业不查、课时数对合同可核、名师不核）；P13 已裁决「查证输入不进契约」，§9 表述同步 |

仍然守着的两条：**不建品类规则库**（不拿品类清单去指控材料）；**不把「二手」当默认形态**（话术里只说「个人转让」）。另：`insight.md` v0.9 起是**两级 + 外部标称**——会话级「这类商品该看哪些参数」+ 商品级「本商品逐项写了什么、缺什么、有什么问题」+ 按商品名搜到的外部标称（`check.external`，必须先判断商品身份，只给对得上型号/系列的条目并带 `match`/`matched_title`；对不上宁可空着，不贴别款）+ `REQUIREMENT` 用途门槛挂在商品级；只作提示、不进 `findings`、不计入未确认条数，性质是提醒不是判定（见该文件 §7）。

## 建议层（P67 之后，`advice.md` v2.1）

> **未接入运行时**：2026-11-29 队长裁决（`docs/plan/待决问题.md` P67、《项目约定》v1.3 §7.2「不做购买推荐、排序、比价导购」）。
> v1.0 的四类建议（省钱 / 更合适 / 防坑 / 先问清）已整版作废；**v2.2（2026-12-04）只留两类关注点**：

| kind | 是什么 | 来源 | 门槛 |
|---|---|---|---|
| `CHECK_FIRST` | 付款前先问这几句 | 只从 ⑤ 的 `severity=3` 里挑，最多 3 条 | 没有 3 档就不出，不拿 2 档凑数 |
| `WATCH` | 这几处对不上 / 这几项没写 | ④ 的 `findings`，**只读 `scope=INTRA`** | 每条必须落到 `material` 的 `quote + box` |

排序与 ⑤ 一致（`severity` → `risk`）；**不比价、不推荐、不排序购买、不给砍价目标**。
是否加载第 4 份提示词由 D 定；比价另立待办（P67：同款判定 + 规格对齐 + 样本时间戳齐了再说，4/15 前不排期）。
B 的复议（`team/B-提示词/P67_复议_20261129.md`）只争「行情事实卡」，与 v2.0 不冲突。
