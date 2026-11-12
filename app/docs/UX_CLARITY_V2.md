# Emptor · v0.8 Clear Navigation（A 端交互精简）

## 本轮为什么重做

v0.7 把全部子页面和操作都做成不同色块，导致“信息区域”和“可以点击的区域”视觉相似：用户无法快速判断哪里能操作，首页也因过多开发期入口干扰主流程。本轮改为“杂志式标题 + 简洁业务内容 + 标准分组列表”，把 INS 感保留在衬线字、版式留白及独立 Logo 图形，而不是铺彩色卡片。

## 参考（查看于 2026-11-12）

- Apple HIG — Lists and tables: https://developer.apple.com/design/human-interface-guidelines/lists-and-tables
  列表行适合文字信息、导航层级；右侧 disclosure indicator 用于进入子页面。
- Apple HIG — Layout: https://developer.apple.com/design/human-interface-guidelines/layout
  层级、对齐、留白和逐层披露；重要操作置于最前。
- Linear — UI refresh (2026-03-12): https://linear.app/changelog/2026-03-12-ui-refresh
  统一标题、导航和操作位置，降低装饰干扰。
- Linear mobile redesign (2025-10-16): https://linear.app/changelog/2025-10-16-mobile-app-redesign
  核心流程和工具栏保持一致、玻璃材质局限于导航。
- Material Android lists anatomy: https://github.com/material-components/material-components-android/blob/master/docs/components/List.md
  一/二/三行列表：图标/标题/说明/尾部图标/分隔线。

## 新的视觉与行为规则

1. **主操作按钮**：每一主屏只有一个优先动作，实心深色按钮，明确写动作词，如“前往添加材料 / 先创建交易会话 / 新建会话”。
2. **页面导航**：统一使用可点的列表行，左侧轻量图标、标题、说明、右侧 ›，整行可点、最小 72dp；行间浅灰分隔线。不要通过换卡片颜色暗示可点。
3. **业务信息**：淡奶油色说明面板，仅承载信息、没有点击处理，也不带 ›。未接入的接口明确显示“由哪组负责添加”。
4. **次要内容**：分组标题+少量辅助文字；业务字段不再一字段一色卡。
5. **设计入口**：全部 9 个设计子页面集中在一个“页面目录”里，由决策、材料、会话三屏的“设计工具 / 其他页面”进入；与真实业务分开。目录按“决策与依据 / 材料与分析 / 系统状态”分三组。
6. **组件状态**：任务进度的 QUEUED/RUNNING/DONE/FAILED 是**仅用于组件视觉预览**的选择控件，不能当作真实任务数据。
7. **逐层返回**：目录 → 子页面 → 返回目录；详情 → 图片/文字出处 → 返回详情。新页面切换时滚回顶部，避免从上页继承滚动位置。
8. **不碰品牌、Dock、业务契约**：顶部 Logo 在后续 v0.9 改为过拉唤出；原有 Liquid Glass Dock 的源码、背景采样和拖动全部保持；正式接口仍遵守九方法 EngineApi，默认数据源 AwaitingEngineApi 不伪造业务内容。

## 真实数据界面保持一致

- `HomeScreen.kt`：D 的真实待确认清单采用无彩色网格的分组列表；首项可复制问法、查看详情，其他事项为 › 导航行。
- `PointDetailScreen.kt`：问法区使用单一复制主按钮；原文出处用 › 行，确认/跳过/误报是独立操作按钮，不把改变状态的动作伪装成导航。
- `HighlightBox.kt`：原图、文字出处、材料信息和异常状态使用同一套中性信息面板；百分比高亮仍保留原有真实坐标计算，不构造测试框。

## 导航结构

- Dock / 决策：说明 → **前往添加材料**主按钮 → 确认点详情、当前会话两个简洁导航行 → **页面目录**。
- Dock / 材料：当前会话说明 → 主要按钮“先创建会话”或“选择图片或截图” → 粘贴 / 手动输入两行 → 当前材料列表/空态 → 页面目录。
- Dock / 会话：当前会话状态 → 新建会话表单 → 读屏状态/权限说明 → 页面目录。
- 页面目录：10 个设计路由（1 个目录 + 9 个原有子页面），每行右箭头可进入；不显示任何测试订单、风险、引用或上传任务。

## 验收及限制

- Android Gradle Debug assemble、unitTest、Lint。
- Pixel 7 模拟器检查：3 个 Dock 屏、10 个设计路由、展开文字输入、返回和 Dock 切换、无测试案例自动展示。
- 所有业务实现仍需 C/D 接入；UI 预览本身不是端到端正式联调。已编译的当前本地工程使用 app/.local-debug/engine-api 镜像；正式 engine API 仍须由 D 同步最新 v0.4。
- 开发期 UI 字符和图片不替代设计系统正式 SVG 图标资产，待品牌与功能定稿后再统一替换。

## 关联文件

- app/src/main/kotlin/com/emptor/app/ui/components/ClarityComponents.kt
- app/src/main/kotlin/com/emptor/app/ui/DesignPreviewScreens.kt
- app/src/main/kotlin/com/emptor/app/entry/MaterialInputSection.kt
- app/src/main/kotlin/com/emptor/app/ui/SessionControls.kt
