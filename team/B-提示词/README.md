# B-提示词 · 省赛任务

按[四人开发任务书](../../docs/plan/四人开发任务书.md)执行 B1、B2 及后续联调。验收脚本见[功能清单](../../docs/product/功能清单.md)。

[产品约定](../../docs/product/产品约定.md) · [实现与验收](../../docs/product/功能清单.md) · [技术边界](../../docs/plan/技术接入.md) · [旧会话清理](../../docs/plan/队员同步与清理.md)

以下为分工目标，历史交接以 64ac817 的同路径记录为准。

## 模型提什么线索

维护 prompts 中的抽取、核对、归组与提示规则。案例需覆盖实体、数字权益、订阅、充值、到店及组合订单。卖家、规格或套餐不清时保留未知，不把宣传起价或高档权益安到当前档。区分商品相关事实、界面推荐位、用户陈述和卖家承诺。

## 开发与验收

保留原话与材料定位，不让模型判断金额换算、市场贵贱、购买排名、真伪或交易安全。个人价格由 D 本机计算。通用抽取分类不锁定展示列。用同名跨店、未选规格、首充赠送、只发教材与无目标页面验证。与 D 确认字段与加载路径后再更改运行时提示词。

## 2026-12-22 省赛 B 首轮交付（`v3.0`）

按 `v3.0` 五模块 PRD 完成提示词侧的第一轮更新，**只改 `prompts/` 与本文件**，未改
`app/`、`collect/`、`engine/`、`contracts/`、`tools/`，未改 schema、输出字段或运行时路径。

- 先读 [`prompts/tests/省赛B提示词交接_20261222.md`](../../prompts/tests/省赛B提示词交接_20261222.md)：
  改了什么、为什么、对 A/C/D 的影响、未实测边界、失败与修订记录、清理回执都在那里。
- 静态期望：`prompts/tests/cases.md` **C21—C25**（T1 基础班不借进阶班 90 天；同款不同档/同档不同店拆组；
  回放支持/范围/期限；充值赠送资格；组合单实物项）。
- **仍未完成**：真实模型回归、真机端到端、准确率实测。D 已于 2026-12-23 接线
  `required_conditions` / `delivery_kind` / `covered[].state` 并裁决 `PRESENT` 否定值（`d6e89db`）；
  现行提示词见 `insight.md` v0.11，B 不越权改 D 代码。

## 2026-12-23 复审 P1-02

按 [`docs/plan/review-20261223/B.md`](../../docs/plan/review-20261223/B.md) 与
[`省赛D对B交接裁决_20261222.md`](../../docs/plan/省赛D对B交接裁决_20261222.md)：

- `prompts/insight.md` 升 v0.11：接入顶层 `required_conditions`、`groups[].delivery_kind`、
  `groups[].covered[].state` 及缺值处理；必需条件只选维度/排序/提问，不是商家承诺；
  `delivery_kind` 以 D 的 current 报价为准，不凭标题猜；`NONE` 是明确否定，不是 `ABSENT`。
- `prompts/tests/cases.md` v1.6：C21—C25 对齐 C 真实合成页编号（001/002/003/017/018/023/024、025、
  026—029、010/012/014/019）与 D 的新输入字段。
- 逐例静态核对、引文位置、期望与失败修订见
  [`prompts/tests/省赛B复审记录_20261223.md`](../../prompts/tests/省赛B复审记录_20261223.md)。
  **在线模型未运行（无调用凭据/在线服务不可用），不把静态核对计为模型通过。**

## 2026-12-24 全功能收口（B1—B4）

按 [`docs/plan/sprint-20261224/B.md`](../../docs/plan/sprint-20261224/B.md) 在
`feat/b-sprint-20261224` 提交（从 `v3.0@b635e6b`，同集成基线 `5a7a503` 的代码）：

- **B1**：`extract.md` v2.2、`insight.md` v0.12、`rules/six-class.md` v1.6、`phrasing/sendable.md` v1.5
  细化 T3 充值（到账/首充赠币分列、资格待核、不断言少发）、T4 次卡（只引原句、**禁止模型计算周频次**、
  缺起算日/期限只出待问）、订阅（首月/续费/自动续费/取消分开）、组合单（数字课与纸质教材分项，
  包邮≠另付运费）；six-class 加 COND-10、UNTIL-7，合计 38 条。
- **B2**：`extract` / `grouping` / `verify` / `confirm_points` / `insight` 加缺字段、无目标、无候选的
  合法 JSON 兜底说明（空数组保留外层键、必填键齐全、无围栏/解释/尾逗号）。
- **B3**：`prompts/tests/cases.md` v1.7 新增 C26—C32（T2—T5、订阅、组合单、JSON 兜底）；
  [`prompts/tests/盲测双人标注口径_20261224.md`](../../prompts/tests/盲测双人标注口径_20261224.md)
  给 C 对齐（六品类 + 无目标、字段、分歧/冻结）。
- **B4**：[`prompts/tests/省赛三项创新点说明底稿_20261224.md`](../../prompts/tests/省赛三项创新点说明底稿_20261224.md)，
  按产品约定 §5 的「场景—操作—依据」，所有实测指标留空，未预填假设数字。
- **验证边界**：`check_contracts.py` 通过（1006 项）只证明契约自洽；新期望 quote 为对应合成页严格子串、
  示例 JSON 可解析；**真实模型尚未实跑，待封板后统一在线验证**。设备/真机/盲测未在本轮执行。

## 2026-12-25 真机整改（1225）

按 [`docs/plan/device-review-20261225.md`](../../docs/plan/device-review-20261225.md) 的 B 分工，仅改
`prompts/` 与 `docs/plan/` 之外的本组交回记录（不改引擎/采集/前端/契约）：

- **P1-04（主责）**：`insight.md` v0.13 明确每条 `dimensions[]` 与 `extra_checks[]` 必带合法 `source`
  （`COMMON` 或真实 `SEARCHED`）；无法支持的 extra 整条省略，不省 `source` 键；不编 URL、不跨报价借来源。
- **P1-07（主责）**：`insight.md` v0.13 要求一个维度一个可独立判断的参数、`ABSENT` 前逐条核对本组
  `covered`、`HERO2`/`44,000 DPI` 有原文必须 `PRESENT`、缺字/不确定用 `UNVERIFIABLE` 待核、
  无依据的 IPS/加速度保持未见；`extract.md` v2.3 §3.3 将鼠标传感器型号/最高DPI/速度/加速度逐项抽 `WHAT`。
- **P0-02（配合）**：`extract.md` v2.3 新增 §6.1.1：价格引文不得补小数点、改写数字或换框；
  `*84546 政府补贴价`、`*34546 政府补贴价】¥949`、`¥121212政府补贴价¥1554` 只可照录/省略/
  记 `unreadable`，不产生猜测金额；清晰「券后价」只能按原文类型引用。
- **P1-05（配合）**：`extract.md` v2.3 §7.1.1 + `insight.md` v0.13 §3.0.2：补贴价/原价/券后价/
  以旧换新预估/PLUS 立减各自保留类型与条件，不合并、不取最低、不默认资格、不算应付。
- **用例/交回**：`prompts/tests/cases.md` v1.8 新增 C33—C37；逐项输入/预期/实际/来源/失败修订与
  输入字段边界见 [`prompts/tests/device-review-20261225-B交回.md`](../../prompts/tests/device-review-20261225-B交回.md)。
  分支 `feat/b-device-review-20261225` 提 PR 到 `v3.0`；**真实模型与设备未实跑**，待凭据/统一版本后复验。
