# P66 · A 端开发与接口交接（2026-11-29）

## 阶段 0（已接入正式路由）
- 决策页与材料页：使用真实会话材料数，大于 8 份时提示按商品新建会话；数量不是多商品判断。
- 新建商品会话：通过既有 `SessionViewModel.createSession`，成功后进入新会话材料添加页；不搬移旧材料，不自行生成 ID。
- 当前公开 API 不提供商品标题或多商品检测结果，标题差异提示待 D 提供可信数据。

## 阶段 1–2（仅 A 展示组件，不上线）
源码位于 `app/src/main/kotlin/com/emptor/app/ui/products/`：
- `ProductMaterialDirectory`：未归类置顶、按商品折叠、材料原文入口、修改归属入口。
- `ProductGroupPicker`：只渲染传入的可选商品；明确确认、保存中禁用、失败留在弹窗。调用方负责提交及重核。
- `ProductDecisionSections`：展示已分组的待确认点，保持 D 顺序与原确认点详情入口。
- `ProductComparison`：价格/运费/保修/退换/发货/发票横向滚动表，缺项显示「—（没写）」；已有确认点 ID 才开放详情，不排序、不推荐。

组件参数仅为 UI 渲染输入，不是网络、落盘、schema 或 EngineApi 契约。正式页面不挂载这些组件，也不注入演示数据。

## D 交付后 A 的接线验收

1. 读取 D 正式分组响应，适配到目录和决策组件；只在 D 确认组内过滤已生效后启用。未归类归属以 D 为准，不把旧版全量核对结果伪装为组内结果。
2. 将修改归属动作接到 D 的正式接口；成功后依 D 约定触发一次重核、刷新材料和决策，失败不乐观修改。已结束会话和提交中禁止变更。
3. 完整且成功的跨组表响应接到对照组件；加载/失败与真正缺项区分，不在前端重算价格、推断缺项或生成确认点。
4. 在真实两商品会话检查目录、归属修改、重核刷新、缺项确认点跳转，以及旧会话可读。无 D 接口不得声称端到端通过。

A 本轮不修改 `engine/`、`contracts/`、`contracts-kotlin/`、`collect/` 或 `prompts/`。

## 本轮验证

- Corretto JDK 17：`:app:testDebugUnitTest` 48 项全部通过，`:app:assembleDebug` 成功。
- 契约检查 501 项通过；Git 差异检查通过。
- Lint 报告 `MainActivity` 的 Instantiatable 错误（该类实际继承 ComponentActivity，Manifest 与 MainActivity 均与 main 相同）；未屏蔽该检查。
- 旧版边界脚本报告 main 已存在的 JobState 导入与已移除设计工作台相关要求；本轮没有恢复运行时演示入口。
- 本机 Android SDK 缺少可执行 adb/emulator，未完成装机或真机截图验收。
