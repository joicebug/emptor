# D｜冻结 5 项增量契约、落地 P1-04/P1-05 与全功能封板

基线 `v3.0@5a7a503`（工作分支 `d-engine`，可写 `engine/`、`contracts/`、`tools/`、`docs/plan/`）。请**优先交付 D1 契约冻结**以便 A 进入第二波并行开发。

- [ ] **D1 · 契约冻结（最先交付）。**
  - 按 [总表](README.md) 5 项更新 `contracts/README.md`、受影响 `contracts/schemas/*.json`、`EngineApi` / `JourneyModels` / `ErrorCode`，新增 `contracts/fixtures/provincial/t3-recharge.json` 与 `t4-pass.json`，同步更新 `tools/check_contracts.py` 并通知 A/B/C。
  - 在 [待决问题](../待决问题.md) 记录新增字段、错误码与影响面。
- [ ] **D2 · P1-04（T4 次卡周频次 + T3 充值专项规则）。**
  - T4 次卡：实现剩余次数 ÷ 剩余周数估算平均每周需用次数与按计划余次（`BigDecimal` 计算、末步展示），缺起算日或剩余期限时停止计算并返回明确原因。
  - T3 充值：`getDecision` 对 `deliveryKind == "RECHARGE"` 分列基础到账与首充赠送待核条目，不断言少发、不问运费、不触发网课偏好。
- [ ] **D3 · P1-05 模型与网络错误细分。**
  - `ModelClient` → `Pipeline` → `JobStatus.error` 明确区分 `E_MODEL_NETWORK`、`E_MODEL_TIMEOUT`、`E_MODEL_AUTH`（401/403）、`E_MODEL_QUOTA`（402）与 `E_SCHEMA_INVALID`（格式错）。
  - 断网/失败进入 `RULE_FALLBACK` 时保留原文，恢复后重试不重复入库。
- [ ] **D4 · 无会话补录旧单、退款已结清与重复权益提示。**
  - 实现无会话补录历史旧单接口（独立快照写入 `journey/state.json`，可参与 T2 同口径比价与删除级联）。
  - `OutcomeEvent.refundSettled` 生效：`PriceCalculator` 仅在存在 `refundMinor > 0` 且未结清时拒算；已结清按规则允许比价。
  - `usePersonalHistory == true` 时在 `getDecision` 输出同类有效权益或疑似重复已购的 `DecisionItem`；关闭个人历史时严禁漏出。
- [ ] **D5 · OCR 噪声与错字抗干扰。**
  - `MaterialStore` 标题提取过滤截图首行状态栏纯数字时间（修复 030 `615` 占首行导致「周末写作课」失首行加分）。
  - `GroupingFacts` 对「请选择班型」等提示行增加常见 OCR 形近错字容错（修复 034/035「靖选择班型」导致 `awaitingSelection` 漏判）。
- [ ] **D6 · 全功能封板与候选包构建。**
  - 依次审核合并 A/B/C/D 全部 PR 至 `v3.0`，跑通全模块单测与 `:app:assembleDebug`，交出统一封板候选 APK 进入最终集中实测。

## 离线验收与交回

- `python tools/check_contracts.py` 全过（含新增 T3/T4 fixture）。
- `:engine:testDebugUnitTest`（挂载 `docs/plan/review-20261223/repro` 的 `Review38`）0 failure / 0 error，补齐 D2–D5 全部正反例单测（含 030/034/035 真实 View JSON 回归）。
- 封板时汇总 `:engine` + `:app` + `:collect` + `test_score.py` + `:app:assembleDebug` 完整通过记录。

[返回总表](README.md) · [技术接入](../技术接入.md) · [待决问题](../待决问题.md)
