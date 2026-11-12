# Emptor · 前端页面独立架构（v1.0）

## 原则

把旧的“一份 DecisionViewModel 包办决策、材料、会话、读屏、任务和导航”拆成 3 个彼此不依赖的业务模块。App 外壳只负责渲染选中页面、Dock 和顶部下拉 Logo；导航只管理目的地与返回栈，不管理业务。

## 职责和文件

| 模块 | 目录 | 唯一责任 |
|---|---|---|
| 决策 | app/src/main/kotlin/com/emptor/app/ui/decision/ | 待确认清单、详情、证据、问法复制、确认动作 |
| 材料 | app/src/main/kotlin/com/emptor/app/ui/materials/ | 材料采集入口、文字/图片预览、提交、任务轮询 |
| 会话 | app/src/main/kotlin/com/emptor/app/ui/session/ | 新建会话、读屏与权限开关及状态 |
| 设计目录 | app/src/main/kotlin/com/emptor/app/ui/design/ | 设计预览目录和通用预览框架，没有真实交易 |
| 导航 | app/src/main/kotlin/com/emptor/app/ui/navigation/AppNavigator.kt | MainTab + AppPage 类型化页面栈、返回键 |
| 应用壳 | app/src/main/kotlin/com/emptor/app/ui/DecisionApp.kt | Dock / pull-to-reveal Logo / 调用独立 Route 组件 |
| 共享契约 | app/src/main/kotlin/com/emptor/app/domain/ | ActiveSession 共享会话 ID + FeatureEvents 类型化事件 |
| 通用 UI | app/src/main/kotlin/com/emptor/app/ui/components/ | 中性列表/说明、BackRow、真实图片解码与绘制 |

各模块的 ViewModel、Route、业务内容和设计预览文件都在本模块目录。互不 import 对方的 ViewModel。

## 唯一需要的跨模块通信

- 由 SessionViewModel 调用 D 的 createSession，成功后将 ID 写入 ActiveSession。
- 决策和材料分别观察 ActiveSession.id，取消旧请求并独立刷新数据；不彼此调用。
- 材料提交走 D 的 submitMaterials → getJobStatus。只有 JobState.DONE 才发布 MaterialsProcessed(sessionId) 事件，决策模块核对当前会话后刷新摘要。
- 决策的 recordAction 和证据查询仅在决策模块完成。
- 系统分享 Intent 由 MainActivity 直接交给 MaterialsViewModel，导航到材料模块，不借用决策页面。
- AppNavigator 只管理 Dock 与子页面栈。切换 Dock 会清除子页面导航栈，但不会清空会话或业务数据。

## 页面独立与共享组件

- 证据高亮是 decision/EvidenceScreen.kt，材料预览是 materials/MaterialPreviewScreen.kt；仅共享 components/OriginalImageState.kt 的纯展示能力。两个页面分别由自身的 ViewModel 读取图片。
- 当前三大页面仍可单独进入与返回，设计目录统一提供全部 9 个子页面的入口。
- AppScopeViewModel 保留共享会话、事件和导航的实例，防止屏幕旋转后 Activity 新旧实例错位。
- UI 默认无 Fixture；当前真实 D/C 接入仍未完成，不能把页面预览视作业务闭环。
- EngineApi 正式九方法签名、BottomDock.kt、LiquidGlass.kt 均未修改。PullToRevealLogo.kt 在后续 v1.1 中独立修复了跟手卡顿，不影响业务模块边界。

## 回归验证

DecisionNavigationTest 覆盖导航及默认空态，FeatureIsolationTest 覆盖会话切换与材料完成事件，PullLogoStateTest 覆盖过拉 Logo。构建运行 :app:assembleDebug、:app:testDebugUnitTest、:app:lintDebug，并在 Pixel 7 测试全部设计页面入口和 Dock。

此文档描述实际 A 端架构，不代表 D/C 的真实读屏、上传、分析任务已完成联调。
