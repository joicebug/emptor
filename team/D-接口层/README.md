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

## 2026-12-23 v3.0 复测 P0 整改（d-engine 工作树）

- **工作树** `F:\dsh\build\emptor-d-engine`；由 `origin/v3.0@735f449` 开工（`origin/d-engine@4b1a58a`
  已包含在基线内；开工 fetch 网络失败，使用已有 refs）。整改只在 `d-engine`，尚未合入/推送 `v3.0`。
- **P0-01 / P0-02**（`21ea31d`）：`GroupingFacts.kt` 从原文抽已选档位、商家、区服；显式冲突时
  `ProductGrouper` 规则链和模型 plan 都拆开；修正 `titleOf` 的伪标题/短中文标题；规则重算沿用
  已有 AUTO 组键，重算两次 + 重建引擎 + 相同草稿不产生第二个 current 报价。
- **P0-03**（`5a5642b`）：新增 `EngineApi.createGroup` / `undoLastGroupChange` 和
  `GroupEditService`；单步撤销记录落 `materials/<session>/group_edits.json`，事务写入失败回滚；
  人工归属重算不覆盖；旧空组保留 `listGroups` 记录但不参与 `listOffers` / `getDecision` 对照 /
  `comparePaid` / `savePurchase`，显式查询报 `E_OFFER_CHANGED`，空组 `confirmOffer` 报
  `E_NOT_FOUND`；既有报价/订单/履约不改写，撤销恢复材料后旧 current 自动重新生效。
- **P0-04**（`fd32404`，回归）：验证 `Offer.sources` 与 `Purchase.evidence` 独立；空凭据、另选
  支付材料后重启、同引文凭据不去重。A 侧旧版 `evidence = offer.sources` 需 A 自己改（D 未动 app）。
- **P1-01 部分**（`8fe3bb1` 测试，实现包含在 `21ea31d`）：`MaterialStore.linesOf` 读 ② 落盘的
  View 作为 IMAGE 标题来源；标题不取「数量 1 门 / 查看课程目录 / 状态值」；区分未选档/无目标；
  假 OCR 走真实 Pipeline 可归组。真实截图 OCR 与三入口由 C 复测。
- **P1-07**（`ba370fd`）：`getDecision` 异类 `deliveryKind`/不同 `comparisonKey` 不互比；差异只挂
  支持该字段的引文，缺依据标「未附原文依据，可能为手填」。
- **P1-04、P1-05 尚未实现**：T4 次卡周频次/充值到账需要先定字段/口径；模型网络/鉴权/余额/格式
  分类需要新增错误码与 JobStatus 的规则/可重试信息（契约与 A 映射要同步）。本轮未擅自改。
- **验证（2026-12-23，整改工作树）**：`:engine:testDebugUnitTest` 50 suites / 375 tests /
  0 failures / 2 skipped；`:app:testDebugUnitTest` 143 tests / 1 failure，仅
  `EngineApiContractTest.frozenEngineMethods`（期望名单少 `createGroup`、`undoLastGroupChange`
  两个新方法，交 A 更新）；`:app:assembleDebug` 成功；契约 1006 项通过。
  无真机/模拟器验收，真实模型与 C 三入口未测。

## 2026-12-23 主模型复审 d530012 的二次返工

- **P0-01**：`GroupStore.nextKey` 读取 `journey/state.json` 中本会话所有报价（含旧版本）与
  订单快照引用的 `group_key`；撤销移除组表后旧键仍跳过，人工建组/自动重算/模型 plan 共用。
- **P0-02**：MANUAL 组不再作为后续自动续组起点；重算保留人工拆分边界，真正新加入的
  同档材料仍沿原 AUTO 组归组（重启、模型回退均复测）。
- **P0-03**：`GroupEditService.write` 正常路径不再吞材料写入异常，失败回滚组表与撤销记录；
  回滚也失败时抛 `E_STORAGE_FAILED`（message/suppressed 带原错误）。编辑方法与
  `EngineApiImpl` 对应入口加 `@Synchronized`，同会话并发建组不撞号；撤销失败保留记录可重试。
- **P0-04**：`ProductGrouper.assign` 相邻页接不上时，在本轮已归的 AUTO 组里找无冲突且
  唯一的旧组回头；无候选/多候选不猜。reverse 002→001→003→004 得 ABAA，原十行回归和
  不同商家/区服反例保持。
- **P1-07**：缺失比较键不再当作同目标证明（双方同键或同标题/档位词干证据才比）；
  价格引文要数值边界+货币单位+非赠送语境，数量引文要独立数字 token 且单位紧跟。
- **验证**：外部 `ReviewProbe` 6/6 通过；新增 7 条回归（V3ManualGroupTest +5、
  V3DecisionComparisonTest +2）；engine 50 suites / 382 tests / 0 failures / 2 skipped；
  contracts 1006 项、边界检查 PASS、`:app:assembleDebug` 成功；app 143 tests / 1 failure
  仍为 A 的冻结名单缺 `createGroup`、`undoLastGroupChange`。P1-04、P1-05 按指示未动。
  未测：真机三入口、在线模型。

## 2026-12-23 二次复审（b70c614）四类边界返工

- **跨页归组冲突**：`ProductGrouper.assign` 续组除 `continues` 外检查组内全部成员（含
  MANUAL）已明确的档位/商家/区服冲突；回看与旧 AUTO 键复用同检查。中间页缺档位时
  023/024 首尾分离，同档 003 仍续组（商家/区服变体已补回归）。
- **迁空空组**：`GroupRecord.keepEmpty`（groups.json 内部 `keep_empty`）记录被人工编辑
  迁空的组；规则 assign 与模型 `applyPlan` 的 AUTO 清理跳过它，重启/撤销保持空组约定；
  无标记的临时 AUTO 空组仍清。空组旧报价继续不参与列表/对照/下单。
- **同品牌异商品**：同目标标题判定删除公共前缀≥4 与短词尾兜底；同标题，或去掉各自
  `selectedSpec` 后的商品主体相同且非空才比（周末写作基础班/进阶班正例保留）。原有
  「字段没有对应原文」用例补同 `comparisonKey`，断言未改。
- **满减金额语义**：价格引文上下文排除满/减/省/折/优惠/券/抵等；「满300元减60元」的
  300 门槛与 60 减免均不作应付依据，「满300元减60元，应付240元」只认 240。
- **验证**：外部 10 tests / 0 failures（ReviewProbe 5、ReviewOrderProbe 1、ReviewVariants 4）；
  新增 5 条回归（V3ManualGroupTest +3、V3DecisionComparisonTest +2）；engine 50 suites /
  387 tests / 0 failures / 2 skipped；契约 1006、边界 PASS、assembleDebug 成功；app
  143 tests / 1 failure 仍为 A 冻结名单。未测：真机三入口、在线模型；P1-04/05 未动。

## 2026-12-23 PR #38 T1 控件选档（030→031→032）

- **问题**：选项节点 text 是报价，选中态只在 desc/stateDescription（纵向「…，已选」，
  横向「selected」/「not selected」）。`A11yViewBuilder.node.text.ifBlank { node.desc }`
  丢选中态，`PageFactsExtractor.SELECTED` 只认「已选：档位」字段 → 三页 `---`。
- **修复**：新增 `A11yControlState`；`A11yViewBuilder.readableText` 对明确 selected 的
  选项控件保留 desc 的选中态；`MaterialStore.linesOf` 从结构化原树补「已选：<档位>」行
  给 PageFacts，清除选择/未选节点不补。
- **验证**：新增 `V3ControlSelectionTest` 2 条（直接读 PR #38 原包 030/031/032，断言
  View/PageFacts/归组 `AB-`；横向 selected 合成样例同样 `AB-`）；全量 engine 51 suites /
  389 tests / 0 failures / 2 skipped；前轮外部 10/0；app 143 全过；assembleDebug、契约
  1006、边界 PASS。未改 schema/fixture，未上真机/在线模型。

## 2026-12-24 全功能收口（D1 冻结 + D2—D5）

- **D1 契约冻结**：`contracts/README.md` §13.1 / 待决问题 P101。新增可选字段与枚举，7 份 schema
  `schema_version` 不升；新样例 `t3-recharge.json`、`t4-pass.json`、`m1-history-hint.json`，并给
  `t2-unit-price.json` 加 `manual_purchase` / `refund_outcomes`；`tools/check_contracts.py` 1070 项通过。
  A 需接：`OfferDraft.passPlan` / `recharge`、`Decision.passEstimate`、新 `DecisionItem.kind`
  （`RECHARGE_CREDIT` / `RECHARGE_BONUS_PENDING` / `ACTIVE_BENEFIT` / `REPEAT_PURCHASE`）与
  `relatedPurchaseId`、`JobStatus.groupingSource`、`OutcomeDraft/OutcomeEvent.refundSettled`、
  `Purchase.manual`；新方法 `recordManualPurchase(ManualPurchaseDraft)`（`EngineApiContractTest` 冻结名单已补）。
- **D2 P1-04**：T4 `PassEstimator`（8 次 ÷ 4 周 → 每周 2 次；按每周 1 次计划约余 4 次；缺起算日/到期日/周数
  拒算）；T3 `getDecision` 分列基础到账与首充赠送待核，不断言少发；充值过滤运费等实体维度、不触发课程偏好。
- **D3 P1-05**：`HttpModelClient` 映射 `E_MODEL_NETWORK` / `E_MODEL_TIMEOUT` / `E_MODEL_AUTH` /
  `E_MODEL_QUOTA`，格式错仍 `E_SCHEMA_INVALID`；`ModelClient → Pipeline → JobStatus.error` 透传；
  `JobStatus.groupingSource` 暴露 `RULE_FALLBACK`；断网原文保留，恢复 `retryAnalysis` 不重复入库。
- **D4**：`recordManualPurchase` 无会话补录（同一 state、`manual=true`、`sessionId=""`、`groupKey="MANUAL"`）、
  `refundSettled`（最后一条退款事件未结清才拒算，追加结清即恢复比价）、M1 `ACTIVE_BENEFIT` / `REPEAT_PURCHASE`
  （仅 `usePersonalHistory != false`，关闭一条不出；`relatedPurchaseId` 指回旧单）。
- **D5 OCR 容错**：`MaterialStore.pickTitle` 剥离首部状态栏时间（030 的 `615` 不再占首行，标题回「周末写作课」）；
  `GroupingFacts` 对 `靖选择班型` / `靖选擇班型` 等形近错字归一，`awaitingSelection` 正确；`清除选择` 不误判。
- **验证（本机离线）**：契约 1070；`:engine:testDebugUnitTest` 55 suites / 436 tests / 0 failures /
  0 errors / 2 skipped；外挂 `Review38` 3/3；`:app` 30 suites / 151 / 0；`:collect` 8 suites / 43 / 0；
  `collect/evaluation` 10/10；`:app:assembleDebug` 通过（`app-arm64-v8a-debug.apk`、`app-x86_64-debug.apk`）。
  **未做**：真机/模拟器，在线真实模型，A 第二波 UI 与 B 新提示词；D6 全功能封板待 A/B/C 本轮 PR 齐备后统一合并重跑。
- **2026-12-24 晚评审返工（P102）**：`EngineApiImpl.savePreference` 允许 `sessionId=""`（补录旧单）或已删会话
  旧单在带有效 `sourcePurchaseId` / `sourceOutcomeId` 时保存提醒（无来源仍 `E_SESSION_MISSING`）；
  `comparePaid` 对已结清退款按**净实付** `paidMinor − 已结清退款额` 算上次总价 / 单位价 / 涨跌幅，
  全额退款拒算并写「已全额退款」。返工后 `:engine` **55 suites / 437 tests / 0 failures / 0 errors / 2 skipped**
  （`V3ManualHistoryTest` 6）、`Review38` 3/3、`:app` 151、`:collect` 43、契约 1070、assembleDebug 通过。
- **2026-12-25 C 组离线联调反馈修复（P103，已合入 PR #42 并推进 `v3.0`）**：
  - **P0（分享多档未选档误归组，方案 A）**：`GroupingFacts.kt` 新增同族带价互斥选项识别并排除订单/结算/组合单/分期费用词，
    无选中态且无结算语境的多档候选页一律判 `awaitingSelection = true` 保持未归类；`share/07` 030→031→032 正反序均为 `AB-`、
    单导 032 为 `-`，`share/09` 033 因文本无选档诚实落 `A-`，单规格/组合单/订阅分期/结算页/人工组均不误拦。
  - **P1（截图原图视觉选档）**：新增 `VisualSelection.kt`、`ImageSelectionDetector.kt`，在 `ViewBuilder.build(IMAGE)` 依据 OCR 行框
    左邻区域检测单选圆点（`RADIO_DOT`）与勾选徽章（`CHECK_BADGE`），证据落盘至引擎内部 `views/<session>/<id>.selection.json`
    （不改 `view.schema.json`、不污染 `.view.json` 原文），`ProductGrouper` 经 `MaterialStore.visualSelectionOf` 读取。
    6 张真实原图（07 纵向 + 08 横向）经完整 `Pipeline` 识别均得 `AB-`（选档 4/4），低清/模糊/仅高亮/多选/图文冲突全部保持待确认，
    旧 View 无 `.selection.json` 时自动回退。
  - **回归命令与结果**：`gradle :engine:testDebugUnitTest :app:testDebugUnitTest :collect:testDebugUnitTest :app:assembleDebug`
    （`:engine` **56 suites / 443 tests / 0 fail / 2 skipped**，含 `V3SelectionAndVisualTest` 6 项；`:app` 151 / 0；`:collect` 47 / 0；
    Debug APK 通过）；`python collect/evaluation/replay.py`（17 项回归全过，`share07` `ABB`→`AB-`，读屏 4/4、分享 3/3、旧 View 截图回退保持）；
    `python -m unittest discover -s collect/evaluation -p "test_*.py"`（14/14）；`python tools/check_contracts.py`（1070 项 OK）。
  - **未覆盖项**：真机/模拟器实时 ML Kit OCR 端到端重跑、非圆点/非圆环样式的异形选框、A 组第二波 UI 与在线真实模型封板验收。
