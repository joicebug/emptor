# 12 月 24 日全功能收口分工

集成基线为 `v3.0@5a7a503`（已合入 B `ba53e72`、D `a493a92`、A `690b500`、C `281ac97`，契约 1006 项、引擎 398 项含 `Review38` 3/3、前端 151 项、采集 43 项、评测 10 项全过，Debug APK 编译通过）。

**本轮策略调整**：先把 M1—M5 与 T1—T5 的全部剩余功能做完并完成离线封板，**设备操作录屏、真机三入口复测、在线真实模型实跑与盲测统一后置到功能封板后集中执行**，避免中途反复重测。

## 总览与波次

| 负责人 | 第一波（立即可并行） | 第二波（接 D 冻结契约） | 离线验收门槛 |
| --- | --- | --- | --- |
| [D 引擎与契约](D.md) | 冻结 5 项增量契约（P1-04/P1-05/补录/退款结清/重复权益）；实现 T4 次卡、T3 充值、P1-05 错误码、OCR 噪声抗干扰 | 全模块合入 `v3.0`、全量单测封板、出统一候选 APK | `check_contracts.py` + `:engine:testDebugUnitTest` + `Review38` 全过 |
| [A 前端](A.md) | 补齐已有字段 UI：决策页前 3 条折叠与复制问法、单条偏好仅本次忽略、订单号与 `duplicateOf` 重复提示、履约退款/更正/依据输入 | 接入 T4 次卡、T3 充值、P1-05 故障与规则回退提示、旧单补录入口、退款结清与重复权益展示 | `:app:testDebugUnitTest` + `EngineApiContractTest` + `:app:assembleDebug` 全过 |
| [B 提示词](B.md) | 细化 T3/T4/订阅/组合单提示词边界、加固缺字段时的合法 JSON 约束、补齐 `cases.md` T2–T5 正反例与申报口径底稿 | 协助封板前静态走查与盲测双人标注口径定稿 | `check_contracts.py` 通过，所有期望 `quote` 为对应合成页严格子串 |
| [C 采集与评测](C.md) | 核查采集模块边界单测、补齐 T2–T5 离线合成样例、扩展 `SelectionFactsReplay` 与 `test_score.py`、搭好 120+30 盲测集与 12 人对照表骨架 | 封板后在统一集成版上集中执行模拟器/真机复测与盲测 | `:collect:testDebugUnitTest` + `test_score.py` + 离线回放脚本全过 |

## D 优先冻结的 5 项增量契约

1. **P1-05 错误码细分**：新增 `E_MODEL_NETWORK`、`E_MODEL_AUTH`（401/403）、`E_MODEL_QUOTA`（402）、`E_MODEL_TIMEOUT`，与 `E_SCHEMA_INVALID`（格式错）区分并透传到 `JobStatus.error`。
2. **P1-04 · T4 次卡周频次**：明确剩余次数、剩余周数、计划每周次数的最小字段与只读估算结果结构（平均每周需用次数、按计划余次、不可算原因），缺起算日或期限一律拒算；新增 `contracts/fixtures/provincial/t4-pass.json`。
3. **P1-04 · T3 充值专项条目**：明确 `deliveryKind == "RECHARGE"` 在 `getDecision` 下分列基础到账与首充赠送待核的 `DecisionItem` 口径（不断言少发、不问运费）；新增 `contracts/fixtures/provincial/t3-recharge.json`。
4. **M4 无会话补录旧单 + T2 退款结清**：新增无会话补录旧单接口（如 `recordManualPurchase`，同步更新 `EngineApiContractTest` 冻结名单）；`OutcomeDraft` / `OutcomeEvent` 增可选 `refundSettled: Boolean = false`（仅未结清退款拒算比价）。
5. **M1 购物前重复 / 有效权益提示**：`usePersonalHistory == true` 时在 `getDecision` 追加同类有效权益或疑似重复已购的 `DecisionItem`。

## 协作与提交规范

- **分支与 PR**：D 走 `d-engine`，A/B/C 均从 `v3.0@5a7a503` 切 `feat/<主题>` 向 `v3.0` 提 PR（不直推 `v3.0`）。
- **契约先行**：改 `contracts/` 必须先改 schema 与 fixture 并贴 `python tools/check_contracts.py` 的 `OK` 输出，当天登记到 [待决问题](../待决问题.md)。
- **交回口径**：写明任务编号、提交 SHA、离线单测命令与通过数、未覆盖的真机/在线模型项（留到封板后统一实测）。不提交真实订单、账号、聊天截图与密钥。

[四人开发任务书](../四人开发任务书.md) · [功能清单与验收](../../product/功能清单.md) · [技术接入](../技术接入.md) · [上轮复审清单](../review-20261223/README.md)
