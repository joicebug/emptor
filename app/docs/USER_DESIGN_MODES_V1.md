# A 前端双模式与解耦验收（v1.2，2026-11-12）

## 交付原则

A 负责设计所有用户可见界面、导航、状态反馈及操作；B/C/D 只通过既定接口提供问法、采集能力和业务数据。不能因为外部模块尚未接入，就用“由 X 组负责添加”替代正式用户页面。

本版本以《分工》v0.2、《项目约定》v0.4 的九方法 EngineApi 为边界，未修改 engine/、contracts/、team/、docs/plan 或其他组代码。

## 两种界面：严格隔离

| 场景 | 正式用户页面 | A 组设计工作台（Debug only） |
|---|---|---|
| 无会话 | “还没有开始的交易” + 创建会话入口 | 可查看确认点详情/原文/材料/任务状态/权限等全部 9 个子页面 |
| 无材料 | “还没有已收集的材料” + 添加操作 | 可以切换加载/空态/失败/正常组件状态 |
| 功能未接通 | 保留真实操作入口，失败时给可理解的提示，不假报成功 | 显示各组分工、接口待接入提示、明确标注设计样例 |
| 确认点详情 | 仅使用正式接口返回的数据 | 本地临时样例渲染**真实 PointDetailScreen**，确认/跳过/误报只改变本地预览状态 |
| 图片与文字材料 | 仅展示真实材料 | 本地预览 MaterialPreviewScreen，未接入图片时不伪造截图 |
| 读屏与权限 | 正式 ScreenPermissionScreen，可查看授权说明，按钮受会话状态限制 | 使用相同组件测试不同状态，不会真的调用采集 |
| 发布版本 | 没有开发工作台入口 | 入口只在 Android FLAG_DEBUGGABLE 为真时出现，路径为 Dock → 会话 → 页面设计工作台 |

正式用户端没有“由 D 组负责添加”“由 B 组提供”等团队文案。正式数据仍然通过 AwaitingEngineApi / 九方法接口接入；E_NOT_CONNECTED 等错误转换为用户友好反馈。预览样例保存在 design/ProductionComponentShowcase.kt 中，与任何 EngineApi、ViewModel 或业务存储互不连接，不会生成正式会话或任务。

## 按模块单向依赖

```
App shell: DecisionApp (Dock + top pull Logo)
                 ↓
AppNavigator 仅记录目的地 / ID，不存储 Anchor、MaterialInfo
                 ↓
decision/ DecisionScreen + Route + ViewModel
materials/ MaterialsScreen + Route + ViewModel
session/ SessionScreen + Route + ViewModel
                 ↓
ActiveSession（共享 sessionId）、FeatureEvents（MaterialsProcessed）
                 ↓
EngineApi 九方法（正式 D/C 尚待接入）

design/ 单独预览正式 UI 组件（Debug-only，不调用 EngineApi）
```

- DecisionRoute 不知道 MaterialsRoute、SessionRoute 或 AppNavigator 的具体实现，只接收回调。
- MaterialsRoute 不知道 DecisionViewModel、SessionViewModel 或 AppNavigator 的具体实现，只负责图片/文字选择和材料状态。
- SessionRoute 只负责会话与权限界面，ScreenPermissionScreen 独立。
- AppNavigator 的 Evidence 目的地不保存 Anchor，Material 目的地只保存 materialId；对应业务模型由本模块持有。
- 真实业务错误映射集中在 ui/UiErrorText.kt，避免接口开发提示进入用户界面。
- 仅 App shell 负责将类型化目标与各模块自身 Screen 关联；各模块互不调用对方业务逻辑。

## 本地验证

运行：

```bash
python3 app/scripts/check_feature_boundaries.py
source app/scripts/android-env.sh
./.tooling/gradle-8.13/bin/gradle -p app/.local-debug :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
python3 app/.local-debug/check_user_workbench.py
```

UIAutomator 已验证：决策首页 → 材料页 → 会话页 → 正式隐私页；调试工作台 → 9 个设计子页面，依次进入并返回；没有旧测试交易和团队开发文案出现在正式用户路径。

## 尚未联调的能力

- 本地正式 engine/ 仍是旧四方法，调试构建继续使用 app/.local-debug/engine-api 九方法镜像。需要 D 提供可直接依赖的正式模块。
- 上传、去重、全文材料读取、任务进度、模型推理、读屏实际授权和采集尚未获得 C/D 的真实端到端服务。A 不伪造完成结果。
- 已完成的是 A 的 UI、导航与状态结构，不应宣称整个项目 MVP 或后端业务已交付。

视觉约束：白底 INS 编辑式标题、标准列表式导航、用户透明 Logo 到顶下拉显示和松手回弹；BottomDock.kt 和 LiquidGlass.kt 未修改。
