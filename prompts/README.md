# prompts · B 的工作区

B 只交文件，不写代码，不参与运行时。D 在调模型前加载这里的提示词与规则；改提示词不动 D 的代码，换模型不改这里的文案。

## 目录

| 路径 | 内容 | 版本 |
|---|---|---|
| `extract.md` | 抽取提示词：View → point JSON（接口③） | v1.2 |
| `verify.md` | 查证提示词：points + 抓取正文 → 发现候选（S9，契约待定） | v1.1 |
| `confirm_points.md` | 确认点生成提示词：findings + 画像 → 确认点候选（S12） | v1.1 |
| `rules/six-class.md` | 六维 26 条确认点判定条件（清单 #6） | v1.2 |
| `rules/banned_words.txt` | 违禁词表（拦），38 词 + 灰名单 + 放行词 | v1.0 |
| `rules/trade-signals.md` | 交易信号词表与三级筛选阈值（清单 #8） | v1.0 |
| `phrasing/sendable.md` | 可发送话术：六维 × 两场景 30 组 + 兜底 | v1.0 |
| `tests/cases.md` | 14 组边界用例与期望输出（补充 fixture） | v1.0 |

## 三条硬规矩

1. **能在代码里判定的，不写进提示词**；写进提示词的，后面必须有一道代码校验兜着（D 的校验器）。
2. **模型只输出原话，不做换算**：写「七天」，不写 `7`；写「4500」，不写 `¥4500.00`。换算交给代码。
3. **提示词不许改变输出结构**：字段由 `contracts/schemas/points.schema.json` 定死，多一个字段 D 会丢，少一个字段 D 也会丢。

## 版本与交接

- 文件名不变，版本写在文件头：`> 版本 v1.0 · 2026-11-16 · 改了什么`。
- **D 怎么加载**：`:engine` 把仓库根的 `prompts/` 挂进 APK 的 assets（`rootProject.file("prompts")`，见 `docs/plan/工程初始化.md` §5），运行时用 `BuildConfig.PROMPT_DIR`（值为 `prompts`）打开 `extract.md` / `verify.md` / `confirm_points.md`。**文件名与相对路径不能改**，改了要当天通知 D。
- `rules/` 与 `phrasing/` 是**文档，不是运行时加载项**：D 只读 `banned_words.txt`（校验器），其余是 B 与调参时人看的口径。
- 交接给 D 的方式：提交到 `feat/<主题>` 分支 → PR → 群里说一句「extract.md 到 v1.0，输出结构未变」。

## 怎么验

拿三份 fixture View 当输入，人工或让模型跑一遍，输出与 `points/mt_000x.points.json` 对齐：

- 字段一个不多一个不少（不许出现 `verifiable` / `conf` / `point_id`）；
- 每条 `quote` 都能在 `items[].text` 里逐字找到；
- `MISSING` 的点没有 `quote` / `box`；
- 没有把「明确没有」写成「没提」；
- 再看 `tests/cases.md` 的 14 组断言，逐条对。

`python tools/check_contracts.py` 会替你核 fixture 的形状与 quote，但**核不了提示词**——提示词的效果只能靠人工或跑模型验。

## 现在缺什么

B 的交付物已齐（三份提示词、六类判定、违禁词、话术、交易信号表、测试用例）。剩下的是**等别人的东西**和**调参**：

| 缺 | 等谁 | 影响 | 状态 |
|---|---|---|---|
| 白名单域名（清单 #5） | D | `verify.md` 只能写「品牌官网 + 平台规则页」两类占位 | 等 |
| `verify_input` / `candidates` 的 schema 与 fixture | D（P13） | `verify.md` 的输入输出目前是 B 的提案，未进契约 | 等 |
| 抓取正文的裁剪策略 | D | 现在不假设正文长度，长正文可能吃满上下文 | 等 |
| 六类判定规则的回灌 | B | `confirm_points.md` 与 `rules/six-class.md` 已有映射，等 S9 的 `findings` 四类落定后补全 | 部分 |
| 真实截图校准 | B + C | `rules/trade-signals.md` 的阈值是拍脑袋的初值 | 待调参 |
| ~~三份 fixture 的 `points` 与本文口径对齐~~ | ~~D~~ | 已在 `db65120` 对齐 | **已解决** |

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

B 这边同步改了（`extract.md` v1.2）：§3.1 新增「真伪修饰随所属对象归维」规则、§4.1 对照行的「原装电池」改 `WHAT`、例 2 的输出改 `WHAT` / `UNVERIFIABLE`，并把 `six-class.md §6` 的 `BASIS` 边界写清。**`contracts/` 归 D，上面那段 JSON 请 D 照抄改 fixture。**


