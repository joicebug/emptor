# A｜补齐全部省赛前端功能（两波交付）

基线 `v3.0@5a7a503`（仅改 `app/`，通过 `EngineApi` 交互，不私自写盘或计算业务结论）。本轮先以离线单测与 Debug 构建封板，设备录屏与重启验收留到全功能封板后集中执行。

## 第一波 · 立即可做（不依赖 D 新契约）

- [x] **A1 · M3 决策页补齐。**
  - 在 `JourneyDecisionScreen` 接入 `Decision.hasMore` 的「默认展示前 3 条 + 展开全部 / 收起」（复用 `JourneyViewModel.toggleDecisionExpanded()`）。
  - `DecisionItemCard` 增加一键「复制问法」（复用剪贴板逻辑与轻提示）。
  - 为单条已授权偏好增加「仅本次忽略」操作（仅在当前会话视图内隐藏，不修改引擎存储、不影响「我的 → 下次提醒」）。
- [x] **A2 · M4 订单与履约已有字段补齐。**
  - `JourneyCheckoutScreen` 增加选填「来源订单号（`sourceOrderNo`）」输入框；登记成功后若 `purchase.duplicateOf != null`，展示清晰提示「疑似与已有订单重复，请核对是否误重录（未自动合并）」并提供跳转对应旧单按钮。
  - `JourneyPurchaseDetailScreen` 履约追加表单补齐 `refundMinor`（退款金额，选填）、`correctsOutcomeId`（更正哪条旧履约，可选）与履约 `evidence`（复用 `AnchorEditor`），保持 P1-06 防重提交与主动追加行为不变。

## 第二波 · 接通 D1 冻结契约后执行

- [x] **A3 · T4 次卡与 T3 充值 UI。**
  - 在报价编辑与对照页接入次卡剩余次数、剩余周数、计划每周次数输入，只读展示引擎返回的每周需用频次、按计划余次或拒算原因（缺期限不自算）。
  - 确认对照页清晰分列充值「基础到账 / 面额」与「首充赠送待核条件」，以及购物前「已有同类有效权益 / 疑似重复已购」提示条。
- [x] **A4 · P1-05 错误映射、旧单补录与退款结清。**
  - 在 `UiErrorText` 与分析状态栏精准区分 `E_MODEL_NETWORK`、`E_MODEL_TIMEOUT`、`E_MODEL_AUTH`、`E_MODEL_QUOTA` 与 `E_SCHEMA_INVALID`，进入规则回退时明确提示「当前使用本地规则，恢复后可重试且不重复导入」。
  - 在「我的 → 购买历史」增加「补录历史旧单」入口，调用 D 新增的无会话补录接口。
  - 履约表单补「退款已结清（`refundSettled`）」开关。
  - 同步更新 `EngineApiContractTest` 冻结名单。

## 离线验收与交回

从 `v3.0@5a7a503` 切 `feat/<主题>` 提 PR，附以下结果：

- `:app:testDebugUnitTest` 全部通过（补齐折叠展开、复制问法、单条忽略、订单号与重复提示、履约退款/更正/依据、T3/T4 渲染、P1-05 错码文案与旧单补录回归）。
- `:app:assembleDebug` 构建通过。
- 设备端 T1–T5 录屏与重启核对标注为「待封板后集中执行」。

[返回总表](README.md) · [接口说明](../../../contracts/README.md)
