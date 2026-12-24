# 提示词维护与回归

[产品边界](../docs/product/产品约定.md)与[B 组任务](../team/B-提示词/README.md)适用于后续设计。以下仅说明现有模型层。未接入的 advice.md 与市场行情复议按 64ac817 追溯。个人历史价格由本机规则计算，模型不判断市场贵贱。

> **2026-12-22 省赛口径（`v3.0`）**：先按 `docs/product/产品约定.md` 的五模块读：一个组是「商品或服务 × 所选档位 × 商家」
> 的报价单元，先判交付方式再挑条件，数字权益不问物流/保修/成色。本轮 B 改了哪些规则、为什么、
> 对 A/C/D 的影响与未实测边界，见 [`tests/省赛B提示词交接_20261222.md`](tests/省赛B提示词交接_20261222.md)；
> 静态期望用例见 [`tests/cases.md`](tests/cases.md) C21—C25。**尚未实跑模型，不把契约通过数当识别率。**
>
> **2026-12-23 复审 P1-02**：`insight.md` 已接入 D 的 `required_conditions`、`groups[].delivery_kind`、
> `groups[].covered[].state` 输入（v0.11）；逐例静态核对与未跑清单见
> [`tests/省赛B复审记录_20261223.md`](tests/省赛B复审记录_20261223.md)。**在线模型仍不可用，未运行。**
>
> **2026-12-24 全功能收口（B1—B4）**：`extract.md` v2.2、`insight.md` v0.12、`rules/six-class.md` v1.6、
> `phrasing/sendable.md` v1.5 细化 T3/T4/订阅/组合单；`extract`/`grouping`/`verify`/`confirm_points`/`insight`
> 加输出强健性兜底；`tests/cases.md` v1.7 加 C26—C32。盲测双人标注口径与三项创新点底稿见下表。
> **真实模型尚未实跑，待封板后统一在线验证。**

## 目录

| 路径 | 内容 | 版本 |
|---|---|---|
| `extract.md` | 抽取提示词：会话级批量 `materials[]`（或单份补跑）→ point JSON（接口③）；§3.3 T3/T4/订阅/组合单与所选档位、回放三态；§2.1 缺字段合法 JSON 兜底 | v2.2 |
| `verify.md` | 查证提示词：points + 报价单元上下文 + 抓取正文 → 发现候选（S9，D 内部结构）；跨档/跨店不比、不借条件；明确否定不是缺席；§4.4 空候选仍合法 JSON | v1.12 |
| `confirm_points.md` | 确认点生成提示词：findings + 画像 → 确认点候选（S12）；锚点必须同一报价单元；§6.0 交付方式先筛；§2.1 空/缺字段 JSON 兜底 | v1.9 |
| `grouping.md` | 归组提示词：页摘要 + 已有组与六维表 → `{"groups":[{title,material_ids}],"ungrouped":[]}`；组=商品×所选档位×商家；§5.1 无目标整批兜底 | v1.5 |
| `rules/six-class.md` | 六维 **38 条**确认点判定条件（清单 #6）；§0.4 交付方式适用、T3/T4 边界；新 COND-10、UNTIL-7 | v1.6 |
| `rules/banned_words.txt` | 违禁词表（拦），38 词 + 灰名单 + 放行词 | v1.0 |
| `rules/trade-signals.md` | 自动采集增强方案参考（清单 #8）；当前版本没有运行时消费者，现行采集及入库规则见该文件 §7 | v1.2 |
| `rules/source-authorship.md` | 来源身份（B04）：用户说明 vs 卖家原话；含 `provenance` 字段规格（D 已交付）与 A05 的 OCR 修订口径；规则文档，不加载运行时 | v1.1 |
| `phrasing/sendable.md` | 可发送话术：六维 × 两场景 30 组 + 服务换算 + §2.7.1 交付方式问法 + §2.7.2 T3/T4/订阅/组合单期望问法 + 多商品对照 | v1.5 |
| `tests/cases.md` | 32 组边界用例与期望输出（C21—C25 为省赛复审，C26—C32 为全功能收口 T2—T5/订阅/组合单/JSON 兜底） | v1.7 |
| `insight.md` | 购前提示层：§3.0 按 `delivery_kind` 选参数（T3 到账/赠送分列、T4 只引原句不算周频次、订阅、组合单包邮≠另付运费）；§1 接 `required_conditions` / `delivery_kind` / `covered.state`；§2.7 合法 JSON 兜底 | v0.12 · 已接入 |
| `tests/省赛B提示词交接_20261222.md` | 省赛 B 改动、A/C/D 接入注意、静态期望与失败修订记录；**非运行时文件** | 2026-12-22 |
| `tests/省赛B复审记录_20261223.md` | 2026-12-23 P1-02 复审：逐例记录 C21—C25（提示词版本、输入、原始输出/未运行、期望、引文位置、失败修订） | 2026-12-23 |
| `tests/盲测双人标注口径_20261224.md` | B/C 对齐稿：六品类 + 无目标、字段口径、双人分歧与冻结规则（静态，未标注） | 2026-12-24 |
| `tests/省赛三项创新点说明底稿_20261224.md` | B4 交付：三项创新点「场景—操作—依据」底稿，实测指标全部留空 | 2026-12-24 |

## 三条硬规矩

1. **能在代码里判定的，不写进提示词**；写进提示词的，后面必须有一道代码校验兜着（D 的校验器）。
2. **模型只输出原话，不做换算**：写「七天」，不写 `7`；写「4500」，不写 `¥4500.00`。换算交给代码。
3. **提示词不许改变输出结构**：字段由 `contracts/schemas/points.schema.json` 定死，多一个字段 D 会丢，少一个字段 D 也会丢。

## 版本与交接

- 文件名不变，版本写在文件头：`> 版本 v1.0 · 2026-11-16 · 改了什么`。
- **D 怎么加载**：`:engine` 把仓库根的 `prompts/` 挂进 APK 的 assets（`rootProject.file("prompts")`，见 `docs/plan/工程初始化.md` §5），运行时用 `BuildConfig.PROMPT_DIR`（值为 `prompts`）打开 `extract.md` / `verify.md` / `confirm_points.md` / `insight.md` / `grouping.md`（归组，P72；允许缺失，缺了用代码里的 DEFAULT 兜底）。**文件名与相对路径不能改**，改了要当天通知 D。
- **`grouping.md` 是唯一允许缺失的一份**（2026-12-03 定，v1.0 已交）：D 保留 `engine/.../group/GroupingPrompt.kt` 里的内置兜底，只在文件缺失或加载失败时生效；文件在就用文件。它的输出结构（`groups[].title` / `groups[].material_ids` / `ungrouped[]`）由 D 的 `GroupingOutput` 解析器定，**不是 `contracts/schemas/` 里的契约**，但改字段同样要当天通知 D。
- `rules/` 与 `phrasing/` 是**文档，不是运行时加载项**：D 只读 `banned_words.txt`（校验器），其余是 B 与调参时人看的口径。
## 回归规则

保持现有字段、来源定位、话术降级和分组回退。先跑契约自检，再按 tests/cases.md 验证模型输出。确认缺项与明确否定的差别，保留引用原话。契约通过不能替代提示词回归。

后续样例按交付类型补齐。实物比较数量和规格，网课检查回放档位，充值区分付费与赠送，订阅分首期与续期，次卡区分起算与冻结，混合单按交付项分别提问。未知目标不硬分，不将单个样例泛化。运行时文件、路径或输出结构的变更按 AGENTS.md 与 D 同步。
