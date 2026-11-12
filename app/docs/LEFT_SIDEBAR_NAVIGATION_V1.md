# A 端｜决策 / 材料左侧子功能导航（2026-11-12）

## 为什么修改

原决策首页同时展示概览、首要事项、清单、说明和跨模块按钮；原材料首页把图片选择、剪贴板、文字编辑、材料列表、提交状态、任务恢复全部堆在一个滚动页面里。用户难以分辨功能与操作。

本次改为**常驻左侧窄导航＋右侧独立任务面板**。用户先选功能，再完成该功能的单一操作。手机上左栏宽 66dp，保留图形与短标题；点击顶部「菜单」展开带完整名称和简短说明的浮层菜单，点击空白处收起。展开层只覆盖当前模块内容，不触碰全局 Dock。

## v1.6 移除常驻侧栏

现在决策和材料页面**不再常驻 66dp 左侧窄栏**，内容区域直接使用屏幕全宽。左上角的轻量菜单按钮提供发现入口；点击可打开抽屉，也可以从左侧激活区域横向拖动展开。展开后仍保持跟手滑动、轻色遮罩、松手吸附及点击遮罩收起，所有模块跳转功能不变。若 Android 最外缘返回手势抢先触发，直接点击顶部菜单按钮即可。

新增模拟器检查：`app/.local-debug/check_drawer_no_rail.py`。全局 Dock、Logo 和接口不改。

## v1.5 跟手抽屉与移动端设计

沿用各模块的 66dp 常驻窄侧栏，新增从左侧栏向右拖动展开、在抽屉中向左拖动收起的手势。抽屉面板采用 ChatGPT 手机版的简洁视觉原则：接近全宽的白色悬浮面板、右侧少量露出、柔和灰色遮罩、单列图标标题与短说明以及高亮选中态。点击菜单按钮也可打开；点击半透明遮罩、右上角关闭按钮和 Android 返回键都可关闭。

拖动期间直接更新 Compose 的 graphicsLayer 位移/透明度，不在每一帧启动动画；松手后根据移动距离与速度做一次弹簧吸附。只有从左侧栏或抽屉内部起始的横向手势会被接管，页面的垂直滚动、Logo 过拉、Dock 交互维持原逻辑。由于 Android 自身也提供最外缘返回手势，建议从**可见的窄栏内部**横滑以避免系统冲突。

回归脚本：`app/.local-debug/check_drawer_swipes.py`。单元测试：`FeatureDrawerGestureTest.kt`。

## 正式子模块

| Dock | 左侧子模块 | 具体显示与交互 |
|---|---|---|
| 决策 | 总览 | 未创建会话时给创建入口；有数据时展示待确认件数、首要事项和进入清单的主按钮 |
| 决策 | 清单 | 仅展示 D 正式返回的确认点列表；点击进入详情 |
| 决策 | 依据 | 从实际确认点进入详情，再查看图片/文字原文；不编造缺失的 TEXT 全文 |
| 决策 | 处理 | 从实际确认点进入详情，执行确认/跳过/误报/已补充反馈；成功状态仍由 D 的 recordAction 确认 |
| 材料 | 添加 | 选择截图/图片、粘贴剪贴板、进入文字输入；系统分享入口原样保留 |
| 材料 | 文字 | 独立文本编辑页，提交后切换到「进度」；没有有效会话则仍可查看控件，但编辑与提交禁用 |
| 材料 | 清单 | 真实材料列表和刷新；点击查看对应原图/文字预览 |
| 材料 | 进度 | submitMaterials 受理结果、getJobStatus 进度及上次任务恢复/重查入口 |

## 代码边界

- 共享的 `ui/components/FeatureSidebar.kt` **仅提供纯 UI 导航**，不调用 EngineApi、持有材料实体或操作其他模块。
- `ui/decision/DecisionSection.kt` 与 `ui/materials/MaterialsSection.kt` 为独立枚举；各自 ViewModel 只保存自己的选中子模块，不互相依赖。
- `DecisionRoute`、`MaterialsRoute` 用 `FeatureSidebar` 包裹各自内容；右侧渲染的模块真实功能完全独立。详情和原文子页面仍能进入；从子页切换左栏时返回对应模块根页面，状态保留。
- `HomeScreen.kt` 现在仅呈现当前决策子模块；`MaterialInputSection.kt` 也一次只渲染当前材料功能。没有会话、空列表、接口失败均显示正确用户状态。
- 全局 `BottomDock.kt`、`LiquidGlass.kt`、`PullToRevealLogo.kt` 和九方法 EngineApi 及其接口签名没有修改。不会在正式用户页面混入 A/B/C/D 组分工。

## 验收

```bash
source app/scripts/android-env.sh
./.tooling/gradle-8.13/bin/gradle -p app/.local-debug :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
python3 app/scripts/check_feature_boundaries.py
python3 app/.local-debug/check_sidebar_navigation.py
```

- 左侧常驻项、展开菜单、决策四子页、材料四子页、输入页、Dock 来回切换都进行过模拟器导航检查。
- 单元测试 `FeatureSidebarSectionTest.kt` 检查两个模块的独立选择与会话切换后状态保持。
- 真实 C/D 接口尚待联调；没有引入假交易、假分析结论或新接口。
