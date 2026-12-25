# 1225 真机整改 · A 组交回记录

基线 `v3.0@9540659`，分支 `feat/a-v3-rectify-20261223`。提交：

- `2585a14` P1-05/A4 模型错码细分与规则回退提示
- `4388b9f` A1–A4 全量 + P0-01/P1-03/05/06/08 + P2-01 前端整改

离线验收：`:app:testDebugUnitTest` 164/164 通过（收口前 151），`:app:assembleDebug` 通过（JDK 17，`--offline`）。设备端复测（PLA-AL10 两轮场景回放）**待联调后集中执行**，本记录只交代码与离线证据。

## 1225 各项状态

```text
1225-P0-01｜A｜处理中（A 侧已完成，待 C 侧时序修复后联调）｜feat/a-v3-rectify-20261223@4388b9f
复现条件：自动读取开启 → 交易内监听 → 返回目录 → 浏览其他应用页面。
预期：目录态对新交易的材料与任务增量为 0；明确开始新交易读取后只写新交易。
修复前：ManualCapture.onAutoFrame 无暂停门，EmptorApplication 丢弃 C 传入的 stillActive。
修复后：① DecisionApp 进入交易目录即 manualCapture.pauseAutoReading()；② onAutoFrame 三道门
（暂停态、会话未变、stillActive），写盘前后与触发核对前后各复查一次；③ onAutomaticCapturePaused
同步 UI 状态；④ start()/bind() 在新交易明确开始后解除暂停；⑤ 采集设置文案改为「仅在当前监听
交易内自动读取，回目录自动暂停」。
未验项：C 的 CaptureService 停止/重连时序修复未合入前，快速切换与重连场景需联调复测。
```

```text
1225-P0-02｜A｜配合完成（无代码改动，说明如下）｜feat/a-v3-rectify-20261223@4388b9f
A 侧现状核查：旅程各页（报价依据、购买凭据、履约依据、决策条目、对照）的引文全部经
decisions.loadAnchor(anchor, verified=false) 打开，原文页按「模型转述（未逐字核对）」展示，
不会把引文标成原文；真正的原文定位以 D 校验通过的同源引文为准。满足「A 只展示通过校验的
同源引文、不把改写字符串标成原文」。待 D 的 P0-02 链路修复合入后，用 J2–J4 三例在设备端复测。
```

```text
1225-P1-03｜A｜复验通过（离线）｜feat/a-v3-rectify-20261223@4388b9f
交易首页③改为「本次待办 N 件」与「材料未写明/读不清 M 项」分开计数；待办为 0 时明确提示
「不代表资料完整，缺失项在完整对照里可查」，不自动生成必须问。splitDecisionReminders 纯函数
有单测（JourneyPresentationTest）。设备端用淘宝 50 份材料回放核对三处缺失可查。
```

```text
1225-P1-05｜A｜复验通过（离线）｜feat/a-v3-rectify-20261223@4388b9f
① UiErrorText 区分 E_MODEL_NETWORK/TIMEOUT/AUTH/QUOTA 与 E_SCHEMA_INVALID，均说明「已改用
本地规则，恢复后重试不重复导入」（2585a14 + UiErrorTextTest）；② 选档页应付金额输入注明
「多价格并存时填本次真要付的数，价格类型与条件写进档位/期限原文」；③ 对照页档位卡增加口径
提示并附档位原文依据入口；④ 横向对照表头下加价格口径与选档核对提示。引擎侧「无依据点丢弃
计数」归 D。设备端用 J2 同屏四价回放核对。
```

```text
1225-P1-06｜A｜处理中（A 侧提示已上，逐层定位待 D 选档检测联调）｜feat/a-v3-rectify-20261223@4388b9f
对照页与档位卡明确「颜色/规格以已确认选档为准，候选项不算已选，选中态不明时人工核对」；
档位卡展示所选档位原文。识别结果逐层定位（输入图→View→报价）依赖 D 的 ImageSelectionDetector
输出字段，当前契约未透出选中态，D 补契约后 A 接展示。
```

```text
1225-P1-08｜A｜复验通过（离线）｜feat/a-v3-rectify-20261223@4388b9f
决策条目按类型给可执行动作（decisionItemActionHint）：MISSING→补图或直接问卖家；ISSUE→定位
补图重核；REPEAT_PURCHASE→核对旧单再决定；RECHARGE_BONUS_PENDING→按待核处理。识别/资料类
条目与交易待办在首页③分开计数；用户无需查内部点文件。8 条识别提示与 4 件待办的分类计数依赖
B 的提示词拆分与 D 的条目类型，联调时用 J1–J4 回放核对。
```

```text
1225-P2-01｜A｜复验通过（离线）｜feat/a-v3-rectify-20261223@4388b9f
原文页返回文案按入口生成（evidenceBackLabelFor，AppNavigator.previousPage）：横向对照→「返回
横向对照」、确认点→「返回确认点」、旅程各页与商品详情各有对应文案，未知入口回退「上一页」不
谎报来源。EvidenceBackLabelTest 4 例覆盖；设备端按清单分别从横向对照、确认点详情进入，页头与
系统返回各测一次。
```

```text
1225-P1-01/02/07/09｜A｜配合待联调
A 侧无独立改动：P1-01 重复页面统计归 C；P1-02 未归类原因需 D 在契约透出原因字段后 A 接入
展示与手动调整入口（现有拆组/撤销入口保留）；P1-07 参数卡区分原文/未见/未核验依赖 B 拆分与
D 输入范围；P1-09 OCR 合成图归 C，引擎修复归 D，A 侧无改动点。
```

## 12-24 收口 A1–A4 完成情况

- A1：决策页默认前 3 条 + 「展开全部 N 条 / 收起」（复用 `toggleDecisionExpanded`）；每条提醒「复制问法」（无建议问法时复制标题，不自造）；已授权偏好与偏好类条目「仅本次忽略」（仅 `DecisionUiState.ignoredPreferenceIds` 视图层，不写引擎，重载即恢复）。
- A2：登记页选填「来源订单号」；保存后 `duplicateOf != null` 展示「疑似与已有订单重复（未自动合并）」并可跳转旧单；履约表单补齐退款金额、更正旧履约、履约依据（AnchorEditor），P1-06 防重提交与主动追加行为不变（新增 refundSettled 进幂等指纹）。
- A3：选档页按交付方式展示 T4 次卡输入（剩余次数/周数/计划频次/起算日/到期日，缺字段留给引擎拒算）与 T3 充值分列（基础到账/首充赠送/资格条件）；对照页只读展示 `PassEstimate`（可算给数字与公式，不可算只列原因）与充值分列、REPEAT_PURCHASE/ACTIVE_BENEFIT 跳旧单。
- A4：`E_MODEL_*` 四码与 `E_SCHEMA_INVALID` 分开映射；「我的→购买历史」新增无会话补录旧单表单（`recordManualPurchase`，失败重试复用请求号）；履约表单「退款已结清」开关（未结清提示拒算、已结清按净实付）。`EngineApiContractTest` 冻结名单 D 已同步，A 复核无缺漏。

## 未覆盖项（留待联调/封板后）

- 设备端 T1–T5 录屏、重启核对、J1–J4 场景回放。
- P0-01 与 C 的时序修复联调；P0-02 与 D 的校验链路联调。
- P1-02/P1-06/P1-07 依赖 D 补契约字段后接线。