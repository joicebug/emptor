# D-接口层 · 省赛任务

按[四人开发任务书](../../docs/plan/四人开发任务书.md)执行 D1、D2 及后续联调。验收脚本见[功能清单](../../docs/product/功能清单.md)。

[产品约定](../../docs/product/产品约定.md) · [实现与验收](../../docs/product/功能清单.md) · [技术边界](../../docs/plan/技术接入.md) · [旧会话清理](../../docs/plan/队员同步与清理.md)

以下为分工目标，历史交接以 64ac817 的同路径记录为准。

## 接口与持久化

负责 engine、contracts、contracts-kotlin、tools 和方案接口说明。保留 AiGrouper 与 ProductGrouper 回退、原文校验和规则层结论。核对现有 ConfirmPointsStore 状态写入。新订单独立关联归档会话，报价、订单行和履约事件分层，按报价与版本去重。

## 开发与验收

优先保障订单去重、重启恢复、跨店隔离、删除联动、退款、单位换算和不可比拒算。偏好明确授权后本机生效，撤销和清理来源后重建。核查测试期外发配置。新增接口先更新样例，升版本、跑契约检查并记录影响。D 的代码按根目录规则走 d-engine。

## 交付状态（2026-12-22）

- M1—M5 的 D 侧契约与接口已落 `d-engine`：`JourneyModels.kt` + `journey/{JourneyStore,JourneyService}.kt`，
  `EngineApiImpl` 接入 14 个新方法。T1 的 D 侧最小闭环（需求→报价版本→已购→履约→偏好→下次提醒→撤销）
  由 `JourneyApiTest` 覆盖。
- `savePurchase` / `savePreference` / `appendOutcome` 的幂等、`offerId+version` 隔离、损坏快照拒写、
  `deletePurchase` / `deleteSession` 的清理联动已实现；`comparePaid` 已实现同口径单位价、涨跌幅与拒算。
- 契约在 `contracts/README.md` §13，schema 7 份，fixture 为 `contracts/fixtures/provincial/t1-course.json`
  与 `t2-unit-price.json`；待决问题 P91 记录字段、错误码和影响方。
- **尚待 A**：按 `EngineApi` 新方法接界面（意图、选档、已购、履约、偏好）。D 没有改 `app/`；
  真机/端到端验收未做，不能把单元测试与合成 fixture 当作完成证明。

**2026-12-22 晚评审修复**：单位换算改用 `toBase`/`displayFactor` 两步（kg、mg、L/mL 不再错）；
比价中间值不再提前舍入并使用实际币种；预算只在同币种比较；getDecision 的差异/偏好按来源细粒度去重；
自动比价只取同 comparisonKey 的订单；有退款记录的订单拒算；`deleteSession` 先写快照。
`PriceCalculator.kt` 已从 `JourneyService.kt` 拆出，详见 `docs/plan/待决问题.md` P92。

**2026-12-22 深夜 D 对 B 交接 §2 拍板（P93）**：Precaution 输入已接 `covered[].state`、
`required_conditions`、`groups[].delivery_kind`；`getDecision` 只在原始 point `state == NONE` 时
把 `PRESENT` 明确否定升为 `INTENT_CONFLICT`（不按 `actual_value` 字面猜、无新状态）。详见
`docs/plan/省赛D对B交接裁决_20261222.md`；B 还需同步 `prompts/insight.md` 输入说明。
