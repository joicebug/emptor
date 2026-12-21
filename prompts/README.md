# 提示词维护与回归

[产品边界](../docs/product/产品约定.md)与[B 组任务](../team/B-提示词/README.md)适用于后续设计。以下仅说明现有模型层。未接入的 advice.md 与市场行情复议按 64ac817 追溯。个人历史价格由本机规则计算，模型不判断市场贵贱。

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
| `insight.md` | 购前提示层：会话级「这类商品该看什么参数」+ 商品级「本商品逐项写了什么、缺什么」+ 按商品名搜到的外部标称（须对得上型号/系列）+ 用途门槛；只作提示、不进 findings | v0.9 · 已接入 |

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
