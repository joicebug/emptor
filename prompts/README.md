# prompts · B 的工作区

B 只交文件，不写代码，不参与运行时。D 在调模型前加载这里的提示词与规则；改提示词不动 D 的代码，换模型不改这里的文案。

## 目录

| 路径 | 内容 | 版本 |
|---|---|---|
| `extract.md` | 抽取提示词：View → point JSON（接口③） | v1.0 |
| `verify.md` | 查证提示词：points + 抓取正文 → 发现候选（S9，契约待定） | v1.0 |
| `confirm_points.md` | 确认点生成提示词：findings + 画像 → 确认点候选（S12） | v1.0 |
| `rules/six-class.md` | 六维 26 条确认点判定条件（清单 #6） | v1.0 |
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
| 三份 fixture 的 `points` 与本文口径对齐 | D | 见下「与 fixture 的两处差异」 | 待裁决 |

## 与 fixture 的两处差异（需要 D 改，B 不动 `contracts/`）

1. `points/mt_0002.points.json` 把「无发票」记成 `state=VALUE`。按《项目约定》§1 与 `extract.md` §4.1，「无发票」是材料明说不具备 → 应为 `NONE`。
2. `confirm_points.json` 的 `cp_0003`（发货时间没有约定）`severity=1`。按 `rules/six-class.md` 的 UNTIL-1，发货时限影响收货与维权起算，应为 `2`。

两处都不影响 schema 校验（`check_contracts.py` 只核形状与 quote），但会让「提示词输出 = fixture 期望」这条验收口径对不上。fixture 是四个人的共同底稿，改它要先改 schema、再改 fixture、再跑校验（`AGENTS.md` §5），所以由 D 决定改不改；B 这边先按《项目约定》写。

另外：`fixture` 的三份 points 是**形状样例，不是完备性基准**——按 `extract.md` 的拆点规则，真实模型会抽出比 fixture 更多的点（例如 mt_0002 的「成色：99新」「快门数：未标注」应当出点）。验收看「规则是否被遵守」，不看「点数是否相等」。
