# 交易有据（Emptor）v4.0 前端视觉高端化与交互体验整改任务书

> **文档用途**：本任务书面向接手 `v4.0` 前端高端化改造与体验缺陷修复的交付 AI（或前端开发者）。文中汇总了 `v4.0` 最新合并基线（`ea45afd`）在 Android 15 模拟器（`emptor35`，1080×2400）实测中暴露的全部视觉质感、交互易用性、导航返回栈及数据展示问题，并给出精确到文件/组件/色值的改造标准。
>
> **编写日期**：2026-12-29（v2 雾松青悬浮玻璃增补定稿）  
> **对应分支**：`v4.0`（构建目录请使用纯 ASCII 路径，如 `F:\dsh\build\emptor-v4`；严禁改动 `v3.0` 基线分支）
>
> **状态更新**：首轮 `feat/v4-editorial` 已合入 `v4.0`，并进一步按用户拍板的 **「雾松青悬浮玻璃 v2 + 孤岛弹性滑动 3 图标 Dock + Tab 2 按会话材料分类 / Tab 3 个性化为主 + 专属会话两阶段（含带出处与缺点的参考型号）」** 完成升级。

---

## 0. 给接手 AI 的强制执行协议（必读）

> **⚠️ 硬性要求：严禁拿到文档后直接改代码！必须严格按以下三阶段顺序执行。**

### 阶段一：独立测评与现状复现（只读，不修改任何代码）

在修改第一行代码之前，你必须先独立完成一轮现状核查与实测评估：

1. **核对代码基线**：检查当前仓库分支、最新提交与本文列出的所有文件/组件是否一致；若远端已有新提交，先核对哪些问题已被修复、哪些仍然存在。
2. **亲自走查核心路径**：编译并安装当前 Debug 包到模拟器或真机（若环境支持），或结合源码与现有截图逐页审查以下 6 个核心场景：
   - 场景 A：全局聊天首页（空态、弹起键盘态、展开 `＋` 插件面板态、左侧抽屉展开态）；
   - 场景 B：全局聊天问答（发送「我想买一个人体工学椅」触发自动建会话卡片；检索历史商品触发 RAG 来源卡片）；
   - 场景 C：专属商品聊天页（刚创建的新会话空态、已有材料与待确认点的重会话态、点击附件与自动采集入口）；
   - 场景 D：侧边栏/插件面板跨页跳转（「已购与交付核验」「个人记忆」「新建商品会话」）后的系统返回键与顶部返回按钮落点；
   - 场景 E：底栏三个 Tab 切换（「聊天」「商品会话管理」「设置」），横向对比视觉风格是否统一；
   - 场景 F：断网/弱网与语音输入体验（确认通用 `AudioRecord` 语音输入及 `BasicTextField` 软键盘稳定性无回归）。
3. **补充发现与边界审查**：在核查本文问题清单的同时，主动识别本文未覆盖但影响**高端质感、操作顺手度、演示观感**的新问题，并检查是否存在跨模块边界风险（如 `:app` 是否越界导入 `:engine` 内部实现）。

### 阶段二：提交《测评确认与改造计划》等待人类确认

完成阶段一后，**必须先向用户输出一份简明清晰的《测评确认报告》并停下来等待确认**，报告至少包含：

1. **逐项复现核对表**：对本文 P0 / P1 / P2 每一项标注 `已复现 / 已变更 / 需调整方案`，并简述实测观察；
2. **你新发现的视觉或体验问题**：按优先级列出你独立测评发现的增量改进点；
3. **具体改动方案与影响文件清单**：明确说明本次打算改哪些文件、采用哪套统一的视觉 Token、哪些改动涉及 `:engine`、是否需要同步更新单测；
4. **风险与回归防护说明**：明确列出你如何防止破坏已有功能（尤其是软键盘防闪退、通用录音转写、合同门禁、v4 会话自动创建与本地引文高亮）。

**只有收到用户明确确认（或微调意见）后，才允许进入阶段三动手修改代码。**

### 阶段三：按确认方案实施、全量验证并交付对比证据

1. 按确认清单分步实施改造，保持提交粒度清晰；
2. 跑通全部工程门禁（契约校验 + 3 模块单测 + Debug APK 编译）；
3. 在模拟器/真机重新截取改造后的对应页面，给出**改动前 vs 改动后**的逐项验收结果与遗留项说明；
4. **未获用户明确指令前，不要执行 `git push`**。

---

## 1. 项目背景、演示定位与架构硬约束

### 1.1 产品与演示目标

- **产品**：交易有据（`emptor`），面向消费者的全链路购前决策与履约核对 Android App（Kotlin + Jetpack Compose）。
- **核心使用流（v4.0）**：
  1. 用户在「全局聊天」说出一句自然需求（如「我想买一个人体工学椅」），引擎自动创建专属商品聊天会话并返回 `CreatedSessionCard`（「已为你建立『XXX』聊天会话 · 进入聊天会话 ›」）；
  2. 用户点进专属会话（`TradeDialogueScreen`），先由 AI 追问预算与硬条件，明确后开启自动读屏/导入截图批量采集材料；
  3. 材料一次性喂给多模态模型结合端侧本地 RAG 产出决策卡片与引文，缺失公开参数异步查网（隔离存 `SpecCacheStore`），商家承诺严禁联网猜测；
  4. 所有留存材料与购买履约沉淀为端侧可撤权个人 RAG 记忆库，支持「本人 · 启用记忆」与「替他人 · 隔离记忆」隔离切换。
- **本次整改核心目标**：面向竞赛 Demo 录制与现场答辩评审，彻底消除“半成品/拼装感/Material 默认紫/堆叠杂乱”的观感，达到**克制、高定、轻盈、呼吸感强的一线消费级 AI 产品质感**，同时把高频交互路径打磨得顺手零阻滞。

### 1.2 绝对不可触碰的硬红线

1. **模块边界红线**：
   - `:app` 只能导入 `com.emptor.engine.api.*`（以及少量既有 `entry` 桥接），**严禁**在 `:app` 中直接导入 `HttpModelClient`、`ModelConfigStore`、`Redactor` 或直接读写 `engine` 内部文件；
   - 所有引文核对、金额计算（`BigDecimal`）、状态落盘、RAG 检索均留在 `:engine`，前端只负责展示与交互调度。
2. **禁止破坏已验证的稳定性修复**：
   - **软键盘防闪退约束**：`GlassChat.kt` 中的 `Composer` 必须始终保持唯一一棵 `Column -> Row -> BasicTextField` 组件树，**严禁**在 `expanded`（键盘展开/收起）切换时拆掉旧 `BasicTextField` 重建新输入框，否则点击输入框键盘弹出后会立即失焦收起；
   - **通用语音输入约束**：保留 `VoiceRecorder.kt`（标准 `AudioRecord` 16kHz PCM → WAV）+ `EngineApi.transcribeAudio` 通用方案，禁止回退到厂商 `RecognizerIntent`；
   - **引文高亮与会话自动创建约束**：保留 `TradeDialogueScreen` 的 `onOpenCitation` 原文框选跳转、`CreatedSessionCard` 自动建会话流及 `sendSessionChat` 多轮需求问答。
3. **合规措辞与隐私卫生**：
   - 界面文案严禁出现「不可篡改」「司法效力」等越界承诺，不对第三方商家/平台作定性评价；
   - 严禁提交 `local.properties`、API Key、真实用户截图或真实订单；
   - 团队/文档保持匿名化（仅使用 A/B/C/D 代称）。
4. **构建环境注意**：
   - Windows 上 Gradle 必须在纯 ASCII 路径（如 `F:\dsh\build\emptor-v4`）执行，避免中文路径触发单测 `ClassNotFoundException`；
   - 所有源码文件保持 UTF-8 无 BOM、LF 换行。

---

## 2. 视觉“高端性”重构总纲（统一设计系统规范）

当前 App 最核心的质感问题是**视觉语言撕裂**：全 App 同时存在三套互不兼容的样式——
- `EmptorTheme.kt` 定义了 `Mono`（「纸墨与松绿」，主色 `Mono.Pine = #20503F`）；
- `EditorialComponents.kt` 定义了 `EditPalette`（主色 `EditPalette.Forest = #245548`、浅灰绿底 `Cream = #F4F6F2`、无衬线体）；
- `GlobalPage.kt` / `GlassChat.kt` 又另起炉灶，大量硬编码 `Color.Black`、`Color.White`、`Color.Gray`、厚重灰黑投影 `shadow(12.dp, black 0.16f)`、衬线体 `FontFamily.Serif`，再加上未定制主题色的 Material 3 默认淡紫色 `FilterChip`（`#E8DEF8`），导致打开首页第一眼就有“拼装/未调色”的廉价感。

### 2.1 目标美学风格：**「松绿纸墨 · 静奢编辑感（Editorial Quiet Luxury）」**

参考一线极简 AI 工具与高端数字杂志的克制质感，全 App 统一收束到以下单一设计规范：

| 维度 | 统一规范（Token 建议） | 明确禁止的反模式 |
|---|---|---|
| **主品牌色** | 深松绿 `Pine (#20503F)` / `Forest (#245548)`：用于主 CTA 按钮、选中态芯片、核心进度与品牌强调 | 禁止在 `GlobalPage` / `GlassChat` 用纯黑 `#000000` 主按钮与其它页面的松绿体系打架；禁止出现 Material 默认淡紫 `#E8DEF8` |
| **浅强调底色** | 极淡松绿雾面 `PineTint (#EDF4F0)` / `Mint (#DBEFE4)`：用于轻选中态芯片、记忆启用标识、卡片高亮底 | 禁止高饱和彩色底块 |
| **页面与卡片层级** | 画布纯白/微暖纸白 `#FAFBF9` 或 `#FFFFFF`；次级面板/用户气泡微暖灰 `#F4F5F3`；浮层卡片白底 `#FFFFFF` + `0.75.dp` 极细冷暖中性描边 `#E5E8E4` + 极轻扩散阴影（`elevation 3.dp~6.dp`，`ambient/spot alpha <= 0.06f`） | 禁止 `shadow(12.dp, black 0.16f)` 这种发脏发黑的厚重阴影；禁止同屏同时混用渐变玻璃框、实心灰块、粗线白框 3 种卡片 |
| **文字墨色层级** | 主文字墨黑 `#1C221E`；次级说明 `#5A645E`；弱提示/占位 `#8C948E` | 禁止混用 `Color.Black`、`Color.DarkGray`、`Color.Gray` 等未标定的系统默认灰 |
| **语义警示色** | 仅用于风险/录音/异常提示：陶土红 `Clay (#BE5B41)`、琥珀 `Amber (#A87B2A)`、石板蓝 `Slate (#4E6E92)` | 禁止刺眼荧光红/纯蓝 |
| **字体与排版** | 品牌主标题（首页 Logo 下「交易有据」、侧栏主标题）可保留克制的衬线或高字重无衬线，但**全 App 二级标题、正文、按钮、标签必须统一使用无衬线字阶**（`EmptorTheme` `Typography`），统一行高与负字距 | 禁止同类页面一个用 `Serif` 一个用 `SansSerif` |
| **图标体系** | **全 App 统一使用自定义 Canvas / Vector 细线线性图标**（线宽 `1.6.dp~1.8.dp`，圆头 `StrokeCap.Round`、圆角 `StrokeJoin.Round`，视觉尺寸 `20.dp~22.dp`） | **严禁使用彩色系统 Emoji（如 `🎙`）或锯齿 Unicode 字符（如 `⚙`、`☰`、`⌄`、`▤`）充当核心功能图标** |
| **圆角与留白** | 大卡片/抽屉浮层 `20.dp~24.dp`；小卡片/输入框/主按钮 `14.dp~16.dp`；胶囊芯片/全圆发送钮 `CircleShape`；主页面统一水平边距 `16.dp~20.dp` | 禁止相邻控件圆角随意跳变（如 `16/18/20/24/28/32` 混杂） |

---

## 3. 详细问题台账与逐项整改方案

按**对高端质感与主流程可用性的影响**分为 **P0（必须解决）**、**P1（强烈建议解决）**、**P2（体验打磨与说明）**。

---

### 【P0-1】全局聊天顶部双 `FilterChip` 为 Material 3 默认淡紫色，与品牌色严重冲突

- **复现路径**：打开 App 进入默认首页（全局聊天 `GlobalPage`），查看顶部右侧「本人 · 启用记忆」「模型+RAG」两个切换标签。
- **代码定位**：`app/src/main/kotlin/com/emptor/app/ui/dialogue/GlobalPage.kt`（约 L164–L180）。
- **根因分析**：直接调用 `FilterChip(...)` 未传 `colors` 参数，Material 3 默认使用 `secondaryContainer`（未在 `warmScheme` 中显式覆盖，回退为 M3 预设淡紫 `#E8DEF8`），且默认高度与勾号占位显得呆板。
- **整改方案**：
  1. 在 `EmptorTheme.kt` 的 `warmScheme` 中显式补全 `secondaryContainer = Color(0xFFEDF4F0)`、`onSecondaryContainer = Mono.PineDeep`、`surfaceContainer*` 等 M3 容器色，从根源杜绝全 App 任何组件冒出 M3 默认紫色；
  2. 将顶部两个模式开关重构为**定制轻量胶囊（高度 `32.dp`，水平内边距 `11.dp`，字号 `12.sp` `FontWeight.Medium`）**：
     - 选中态（启用本人记忆 / 模型+RAG）：淡松绿底 `#EDF4F0` + `1.dp` 描边 `#C7DBD0` + 深松绿文字 `#1D4B3B`，左侧带 `6.dp` 松绿实心圆点（指示激活状态）；
     - 切换态（替他人 · 隔离记忆）：暖琥珀极淡底 `#FDF6E9` + 描边 `#EBD7B2` + 琥珀墨色文字 `#8A6118`，左侧带 `6.dp` 琥珀圆点（视觉一眼提示“当前已隔离个人记忆”）；
     - 离线态（仅本机 RAG）：柔和暖灰底 `#F3F4F2` + 描边 `#E2E5E1` + 次级墨色 `#5A645E`，左侧带 `6.dp` 灰圆点。
  3. 同步检查 `OutputCards`（`GlassChat.kt` L440）里的材料勾选 `FilterChip`，统一应用同套松绿选中样式。

---

### 【P0-2】输入框 `Composer` 与全局图标廉价感严重（彩色 Emoji `🎙`、锯齿 `⚙`、纯黑硬发送钮）

- **复现路径**：全局聊天首页、专属会话聊天页底部的 `Composer` 输入栏，以及侧边栏底部的设置按钮。
- **代码定位**：
  - `app/src/main/kotlin/com/emptor/app/ui/dialogue/GlassChat.kt`（L45–L276，`glass()`、`Composer()`）；
  - `app/src/main/kotlin/com/emptor/app/ui/dialogue/GlobalPage.kt`（L79–L83 `FloatButton`、L139 `"⚙"`、L159 `"☰"`）。
- **现状缺陷**：
  1. 语音按钮直接渲染系统彩色 3D 蓝色麦克风 Emoji `"🎙"`、停止用 `"⏹"`，与极简黑白松绿界面极度违和；
  2. 侧栏左上角 `"☰"`、左下角 `"⚙"`、输入框 `"＋"`/`"⌄"`/`"↑"` 全用 `Text` 渲染字符，在不同安卓字体上会出现粗细不均、垂直偏心、锯齿感；
  3. `glass()` 的 `shadow(12.dp, alpha=0.16f)` 加上 `verticalGradient` 在白底上发灰发脏，且不可用/可用态的发送按钮缺乏精致的品牌色层次。
- **整改方案**：
  1. **封装一套统一的高精度线性矢量图标组件**（如 `EmptorIcons.kt` 或扩展 `StudioGlyph`，使用 Compose `Canvas` 矢量路径，`1.75.dp` 线宽、`StrokeCap.Round`）：
     - 麦克风（简洁线性话筒）、停止录音（圆角实心方块）、发送上箭头（精准居中矢量箭头）、加号/展开收起（旋转动效 `＋` → `×` 或 `⌄`）、汉堡菜单（三道不等长优雅横线）、设置齿轮（干净线性矢量，复用或对齐 `BottomDock` 精细度）。
  2. **升级 `Composer` 视觉与语音交互态**：
     - 精简外框为高定悬浮胶囊：纯白底 + `1.dp` 细描边 `#E3E7E3` + 柔和阴影 `shadow(4.dp, ambient=0.05f, spot=0.06f)`；获得焦点/键盘展开时描边微亮为松绿 `Pine.copy(alpha = 0.35f)`；
     - 发送按钮：有内容时为深松绿 `Mono.Pine` 圆形实底 + 白色精细箭头；无内容时为极淡灰 `#EEF0EE` + 淡墨色箭头，去掉厚重纯黑；
     - 录音中状态条：采用淡陶土红圆角胶囊底 `#FDF2EF` + 呼吸闪烁红点 + `正在录音 00:05 · 轻点完成` + 右侧简洁「取消」；转写中显示柔和松绿进度指示。
  3. **⚠️ 严守软键盘防闪退红线**：重构 `Composer` 时，**绝对保持当前唯一一棵 `Column -> Row -> BasicTextField` 结构**，不得因 `expanded` 改变而把 `BasicTextField` 放进不同 `if/else` 分支！

---

### 【P0-3】全 App 三套视觉体系割裂，且 `BottomDock` 缺文字标签、中间图标表意模糊

- **复现路径**：依次点击底栏 3 个 Tab（「聊天」`GlobalPage` → 「商品会话管理」`SessionDirectoryScreen` → 「设置」`MyScreen`），以及进入 `TradeDialogueScreen`。
- **代码定位**：
  - `app/src/main/kotlin/com/emptor/app/ui/navigation/BottomDock.kt`（L60–L174）；
  - `app/src/main/kotlin/com/emptor/app/ui/dialogue/GlobalPage.kt`（全文件硬编码 `Color.Black` / `Color.Gray` / `FontFamily.Serif`）；
  - `app/src/main/kotlin/com/emptor/app/ui/session/SessionDirectoryScreen.kt`；
  - `app/src/main/kotlin/com/emptor/app/ui/session/MyScreen.kt`。
- **现状缺陷**：
  1. `BottomDock` 仅画 3 个无文字图标，且中间 `MainTab.DECISIONS` 的托盘路径（L137–L157）实测视觉极像“垃圾桶”或“水杯”，评审/新用户完全不知道点进去是什么；
  2. `BottomDock` 激活色是纯黑 `#191919`，与松绿主色脱节，且缺少与页面主体的精致分隔（柔和顶部分割线或浅背景过渡）；
  3. `GlobalPage` 的卡片 CTA 按钮用纯黑（`ButtonDefaults.buttonColors(containerColor = Color.Black)`），而 `SessionDirectoryScreen` / `MyScreen` 用松绿 `EditAction`；`GlobalPage` 空态居中大 Logo + 衬线字，而 `SessionDirectoryScreen` 是左对齐大标题 + 线条插画，割裂感明显。
- **整改方案**：
  1. **重塑 `BottomDock`**：
     - 保留水平滑动切换手势与弹簧动效；
     - 每个 Tab 下方增加极简精致中文标签（`10.sp~11.sp`，字重 `Medium`）：「对话」「商品」「我的」（或「聊天」「商品」「设置」，简短双字最显高级）；
     - 重绘中间 `MainTab.DECISIONS` 图标：改为清晰优雅的**“商品清单 / 对比档案卡片”或“购物袋/卡片叠层”矢量图标**，彻底告别“垃圾桶/水杯”错觉；
     - 激活态图标与文字统一采用品牌深松绿 `Mono.Pine`，非激活态采用柔和墨灰 `#8A928C`；顶部增加 `0.5.dp` 极细分割线 `#EAECE9` 与纯净底色。
  2. **统一卡片与按钮视觉语言**：
     - 将 `GlobalPage` 中的 `CreatedSessionCard`、`SuggestedPlan` 卡片、RAG 来源卡片统一改用新设计的「高定卡片样式」（白底 + 细描边 + 轻阴影 + 松绿主按钮 `Mono.Pine` + 清晰信息层级）；
     - `GlobalPage` 空态优化：Logo 尺寸与呼吸留白更克制，下方可补充 2–3 个极简浅灰圆角快捷提问提示胶囊（如「我想买一个人体工学椅」「查一下之前看过的手机」「帮我对比两款耳机」），既大幅提升首页完成度与高级感，又让 Demo 演示一键可点、无比顺手！
     - 检查 `SessionDirectoryScreen`、`MyScreen`、`TradeDialogueScreen` 的顶栏高度、标题字号、边距（统一 `16.dp~20.dp`）和卡片圆角（统一 `16.dp~20.dp`），消除页面切换时的“换了个 App”的跳变感。

---

### 【P0-4】专属商品聊天页（`TradeDialogueScreen`）严重臃肿杂乱，空会话出现巨型旧仪表盘，底部 4 层堆叠

- **复现路径**：
  - 路径 1：在全局聊天说「我想买一个人体工学椅」→ 点击「进入聊天会话 ›」进入新建的专属会话；
  - 路径 2：从侧边栏或商品目录进入一个已有材料和待确认点的老会话（如「荣耀 X70」）。
- **代码定位**：
  - `app/src/main/kotlin/com/emptor/app/ui/dialogue/TradeDialogueScreen.kt`（L295–L480）；
  - `app/src/main/kotlin/com/emptor/app/ui/components/AnalysisProgress.kt`（L25–L58）。
- **现状缺陷（实测最严重的体验痛点）**：
  1. **顶栏割裂**：返回按钮是个玻璃椭圆 `TextButton`，中间标题，右边刷新图标；紧接着下面又挂了一条全宽玻璃条 `设置预算和必要条件    编辑 ›`，顶部占高过大且视觉杂乱；
  2. **新会话空态塞进巨大旧版 v3 仪表盘**：在 `TradeDialogueScreen.kt` L374，`AnimatedVisibility(status != null)` 渲染了包含 `AnalysisProgress(intake.analysis, job)` 的大框——即便会话刚建好、用户还没采集任何材料，聊天区下方仍会赫然显示一个占屏 1/3 的大框，写着 `0 已保存 / 0 待分析 / 添加 — 核对 — 查看 / 第一步 · 添加原始材料 / 查看任务进度`，严重打断“先聊天明确需求”的沉浸感；
  3. **底部 4 层控件堆叠，吃掉约 25% 屏幕高度**：从上到下依次堆了：
     - `查看最新内容 ↓`（独占一行 `48.dp`）；
     - `正在确认任务状态  重新读取`（独占一行）；
     - `自动采集与应用选择 ›`（独占一行 `TextButton`）；
     - `Composer` 输入栏。
     聊天可视区域被压得极窄！
  4. **待确认事项卡片极度臃肿且暴露哈希文件名**：
     - 在 `TradeDialogueScreen.kt` L403–L418，每个待确认点卡片内部竖向堆叠了多达 3 个 `TextButton`（`展开建议` + `查看确认点及原文依据` + `复制问法`），单张卡片高达半屏；
     - 实测老会话中卡片标题或说明直接露出诸如 `「01530c80a020fe6e.png」的保修还没写` 的原始哈希图片文件名，极不专业。
- **整改方案**：
  1. **重塑顶栏为“简洁单行顶栏 + 可折叠轻量摘要条”**：
     - 顶栏左：极简线性返回箭头图标（去掉厚重玻璃胶囊框）；中：会话标题 + 副标题微标（显示当前会话记忆模式，如 `本人记忆` / `替他人 · 隔离`，见 P1-3）；右：更多/进度入口（收纳「材料与核对进度」「需求条件编辑」「刷新」）；
     - 需求摘要条改为单行极简松绿淡底信息条（高度 `36.dp`，圆角 `12.dp`，仅在有需求条件或非空时展示精炼摘要 + 右侧「编辑」），不再使用厚重玻璃大按钮。
  2. **清理聊天区中的巨型 v3 仪表盘（核心减负）**：
     - 当 `rows.isEmpty()` 且无运行中/失败任务（`AnalysisPhase.NO_MATERIALS`）时，**绝对不要在聊天流里渲染 `AnalysisProgress` 大卡片**！让刚进入的新会话干净聚焦在 AI 的首轮追问对话上；
     - 当存在运行中任务、错误任务或已有材料时，用一条**紧凑的单行可展开进度胶囊**（例如：`● 已保存 2 份材料 · 点击查看核对详情 ›`）替代常驻的大块 `MetricStrip + 三步条`，点击展开或进入详情再看完整进度。
  3. **彻底消灭底部 4 层堆叠（目标：底部只保留 `Composer` + 必要时 1 条紧凑状态/快捷条）**：
     - `查看最新内容 ↓`：改为叠加在 `LazyColumn` 右下角（`Composer` 上方 `10.dp`）的**轻量悬浮小圆胶囊**（仅在用户向上翻看历史时出现），不占独立垂直布局行；
     - `自动采集与应用选择 ›`：不再常驻为独立文本行，改为整合进 **① AI 判断需求明确后的引导卡片 `需求已明确 · 开启自动采集 ›`、② 顶栏右侧轻量「自动采集」快捷图标、③ 输入框 `＋` 附件面板首项**；
     - `正在确认任务状态` / `待提交材料` / `暂存图片`：合并为一条**仅在确实异常或进行中才出现的极简细条（高度 ≤ 32.dp）**，平时完全隐藏，释放 20%+ 聊天阅读空间。
  4. **重构待确认事项卡片 + 清洗哈希文件名**：
     - 每张卡片采用清晰的三段式排版：顶部（语义色小徽章如 `必须问` + 一行精炼标题）→ 中部（可折叠建议正文，默认 2 行，点击正文区域即可展开/收起，省掉单独的 `展开建议` 按钮）→ 底部（**单行水平操作栏**，左右并排 2 个轻量按钮：`查看依据` + `复制问法`），卡片高度压缩 50% 以上；
     - 编写展示层文件名清洗辅助函数（仅展示层美化，不改底层存储）：若文案/标题中出现 `^[0-9a-f]{12,}\.(png|jpg|jpeg|webp)` 类哈希文件名，替换为友好的 `「截图材料」` 或对应 `#序号 截图`；同时排查 `MaterialCard` 与确认点生成来源，避免后续新生成的确认点再暴露原始哈希文件名。

---

### 【P0-5】侧边栏抽屉（`GlobalPage` `FullScreenFeatureDrawer`）呈半成品草稿感

- **复现路径**：在全局聊天首页点击左上角 `☰` 或右滑打开侧边栏抽屉。
- **代码定位**：`app/src/main/kotlin/com/emptor/app/ui/dialogue/GlobalPage.kt`（L108–L151）。
- **现状缺陷**：
  1. 列表中多个会话直接显示重复的 `未命名会话`，既没有创建时间、也没有商品/待确认数量副标题，无法区分；
  2. `已购与交付核验`、`个人记忆与 RAG 授权`、`＋ 新建商品会话` 三个功能入口直接用松绿色 `TextButton` 混排在黑色会话列表的最后一项，视觉结构极其混乱；
  3. 底部搜索框使用厚重 `glass()`，左右配锯齿 `"⚙"` 与 `"＋"`，且点击「＋ 新建商品会话」会跳进旧版「新建交易」表单而不是顺滑的对话式建会话。
- **整改方案**：
  1. **清晰的三段式侧栏布局**：
     - **顶部区**：品牌标题「我的会话」+ 紧凑圆角搜索框（浅灰底 `#F3F4F2` + 放大镜线性图标，移到顶部更符合用户心智）+ 右上角「新对话」图标；
     - **中部会话列表区**：
       - 按日期分组（`今天` / `昨天` / `更早`），每行采用圆角轻卡片/选中态高亮行；
       - 每条会话展示：**标题**（复用 `sessionDisplayTitles` 避免同名混淆，空标题友好兜底）+ **次行元信息**（如 `12-29 18:10 · 2 份材料 · 3 待确认` 或 `已结束`），不再光秃秃一行字；
     - **底部固定功能区（带细分割线与线性图标，固定在抽屉下方不随会话列表混滚）**：
       - `已购与交付核验`（配订单核验线性图标）；
       - `个人记忆与 RAG 授权`（配记忆/盾牌线性图标）；
       - `新建商品会话`（配加号线性图标，与底部 `设置` 入口和谐对齐）。

---

### 【P0-6】跨页导航返回栈 Bug：从全局聊天侧栏/插件进入功能页后按返回误落入「商品会话管理」Tab

- **复现路径**：
  1. 在默认首页（`MainTab.CHAT`）打开侧边栏或 `＋` 插件面板；
  2. 点击「已购与交付核验」或「个人记忆与 RAG 授权」或「新建商品会话」；
  3. 点击左上角返回或系统物理返回键。
  4. **实际结果**：没有回到 `MainTab.CHAT`，而是跳到了 `MainTab.DECISIONS`（商品会话管理目录）。
- **代码定位**：`app/src/main/kotlin/com/emptor/app/ui/navigation/AppNavigator.kt`（L71–L74 `reviewPage`、L110–L118 `openJourneyPurchases` / `openJourneyPreferences` / `journeyPage`、L136 `openNewProductSession`）。
- **根因分析**：
  - `journeyPage(page)` 仅判断 `if (tab == MainTab.SESSION) myPage(page) else reviewPage(page)`；
  - 而 `reviewPage(page)` 会把所有非 `MainTab.DECISIONS`（且非 `TradeDialogue` 栈首）的请求强行执行 `openDirectory()`，把 `tab` 改写为 `MainTab.DECISIONS`；
  - `openNewProductSession()` 同样直接走 `reviewPage(...)`。
- **整改方案**：
  1. 修复 `AppNavigator.kt`：当 `tab == MainTab.CHAT` 时，`journeyPage(page)`、`openNewProductSession()` 等由聊天侧栏/插件触发的页面应当**保持在 `MainTab.CHAT` 下直接 `push(page)`**（或者支持 `chatPage(page)`），确保按一次返回后精准回到 `MainTab.CHAT` 原页面及原滚动位置；
  2. 同时核对 `DecisionApp.kt` 中 `when (page)` 的渲染条件，确保 `MainTab.CHAT` 栈顶为 `AppPage.JourneyPurchases` / `AppPage.JourneyPreferences` / `AppPage.SessionNewProduct` 时能正确渲染且不隐藏页面内容；
  3. 同步补充并更新 `app/src/test/kotlin/com/emptor/app/ui/navigation/DecisionNavigationTest.kt`，增加从 `MainTab.CHAT` 进入上述页面再 `back()` 必须回到 `MainTab.CHAT` + `AppPage.Root` 的回归单测。

---

### 【P1-1】全局聊天 RAG 检索来源卡片重复出现同一商品，且暴露杂乱 SEO 长标题

- **复现路径**：在全局聊天询问与历史商品相关的问题（如「我之前看过的荣耀手机怎么样」），查看回答下方的来源卡片。
- **代码定位**：
  - `engine/src/main/kotlin/com/emptor/engine/chat/ChatOrchestrator.kt`（L271–L284 `askGlobal`、L807 `cited.distinctBy { it.chunkId ?: it.sessionId }`）；
  - `app/src/main/kotlin/com/emptor/app/ui/dialogue/GlobalPage.kt`（L266–L284 来源卡片渲染）。
- **根因分析**：
  1. 同一个商品会话在 RAG 库中存在多条 `chunk`（如 `SESSION_SUMMARY` + `MATERIAL_SUMMARY` + `OFFER`），`distinctBy { it.chunkId ?: it.sessionId }` 按 `chunkId` 去重而非按 `sessionId` 聚合，导致 UI 连续渲染出两张几乎一模一样的「荣耀 X70」来源卡片；
  2. 来源详情直接截取原始网页/OCR 里的杂乱 SEO 标题（堆满促销关键词），观感粗糙。
- **整改方案**：
  1. **引擎侧聚合去重（`ChatOrchestrator.kt`）**：在返回给前端的 `GlobalChatAnswer.sources` 中，按 `sessionId`（非空时）分组去重，每个会话优先保留评分最高/最具可读性的 1 条摘要片段（必要时合并关键信息），且对 `title` 和 `detail` 做首行/空白与噪声符号清洗；
  2. **前端来源卡片美化（`GlobalPage.kt`）**：增加小型来源类型微标（如 `会话总结` / `商品材料` / `历史报价`）、最多 2–3 行干净摘要、右侧精致矢量 `›` 箭头；点击「进入该会话」时，优先明确引导进入该会话（核查是否应进入 `openChat` 或 `open`，保持语义一致）。

---

### 【P1-2】`ChatPluginSheet` 与顶栏存在重复开关，且面板缺乏承托容器显凌乱

- **复现路径**：在全局聊天首页点击输入框左侧 `＋`，展开「功能与模式」面板。
- **代码定位**：`app/src/main/kotlin/com/emptor/app/ui/dialogue/GlassChat.kt`（L282–L335 `ChatPluginSheet`）。
- **现状缺陷**：
  1. 面板内再次放了一个 `联网调用模型 · 结合本机 RAG 摘要回答` 的 `Switch`，与首页顶栏右侧的 `模型+RAG` 胶囊完全重复；
  2. `ChatPluginSheet` 外层没有独立的浅色卡片承托容器，4 张横向滚动的玻璃卡片直接浮在聊天内容之上，边缘杂乱；右侧第 3 张卡片还易与系统边缘交互区冲突。
- **整改方案**：
  1. 删除 `ChatPluginSheet` 里冗余的 `联网调用模型` 开关行（状态切换统一收归顶栏双胶囊，保持单一事实来源）；
  2. 将面板升级为**圆角 `20.dp` 精致浮层容器**（纯白/微暖灰底 + 细描边 + 柔和阴影），内部采用 **2×2 网格布局**（而非横向截断的 `LazyRow`）：
     - 每格配专属松绿淡底线性图标 + 简洁标题 + 单行副标题（`会话检索` / `新建对比` / `履约追踪` / `个人记忆`），一屏完整露出全部 4 项、零截断、对称高级。

---

### 【P1-3】专属会话记忆隔离状态不透明 & 冗余入口收敛

- **复现路径**：从全局聊天自动创建进入专属会话后，查看 `TradeDialogueScreen` 界面。
- **代码定位**：`app/src/main/kotlin/com/emptor/app/ui/dialogue/TradeDialogueScreen.kt`（L157 `buyerTarget`）、`app/src/main/kotlin/com/emptor/app/ui/products/ProductDirectoryScreens.kt`。
- **现状缺陷**：
  1. 自动新建的会话若 `initialIntent.usePersonalHistory` 为 `false`（替他人模式），用户在 `TradeDialogueScreen` 里完全看不到任何明显提示，容易困惑为什么没用到自己的历史偏好；
  2. 需求输入入口分散（聊天多轮问、顶栏 `JourneyIntent` 表单、旧商品目录「这类商品该看什么」），用户心智负担高。
- **整改方案**：
  1. 在 `TradeDialogueScreen` 顶栏副标题或需求胶囊右侧明确展示当前记忆状态徽章（`本人记忆` 松绿微标 / `替他人 · 已隔离记忆` 琥珀微标），点击可直接进入需求编辑页切换；
  2. 保持聊天多轮追问为主路径，旧表单页仅作为点击「编辑」时的兜底精修入口，不在聊天主界面再重复堆放引导按钮。

---

### 【P1-4】断网/弱网与模型异常报错过于笼统

- **复现路径**：模拟器处于 `3G / PARTIAL_CONNECTIVITY` 或断网状态，在全局聊天/专属会话发送消息。
- **代码定位**：`engine/src/main/kotlin/com/emptor/engine/chat/ChatOrchestrator.kt`（L812–L816 `callGlobalModel`、`sendSessionChat` 异常兜底分支）。
- **现状缺陷**：无论无网络、DNS 解析失败、请求超时、401 密钥错误还是模型返回非法 JSON，全部笼统提示「模型暂时无法回答，以下是端侧本地 RAG 检索结果」，用户和评委无法判断是没网还是配置坏了。
- **整改方案**：在 `ChatOrchestrator` 中根据异常类型（`UnknownHostException` / `ConnectException` → 网络未连接；`SocketTimeoutException` → 请求超时；HTTP 401/403 → 密钥或模型权限无效；其他 → 服务暂不可用）映射简洁、友好且可操作的中文提示（例如：「当前网络不可用，已切换为端侧本机 RAG 检索」），不泄露底层堆栈或密钥。

---

### 【P2-1】关于屏幕右侧边缘 `[=]` 悬浮球遮挡的真相说明与避让建议（⚠️ 必看，防误改）

- **重要查证结论**：在 Android 15 模拟器截图中，屏幕右侧偏下出现一个贴边半圆白色阴影 + 灰绿色 `[=]` 图标，它会遮挡列表右侧的「⋯」「›」及第 3 张横滑卡片。**经源码核实，这不是 App 自己绘制的 Compose FAB，而是 Android 15 系统级「无障碍快捷方式悬浮菜单（Accessibility Floating Menu）」**（当用户在系统设置里误开了 `CaptureService` 的“无障碍快捷方式”时由 SystemUI 强制绘制在所有应用上层）。
- **处理要求**：
  1. **不要**去 `:app` 里找不存在的 FAB，也**不要**擅自修改 `:collect` 的 `capture_service.xml` 破坏自动读屏权限；
  2. 在 `ScreenPermissionScreen.kt`（无障碍权限引导页）补充一句清晰提示：「只需开启服务开关即可，无需勾选系统“无障碍快捷方式”悬浮球，以免遮挡页面」；
  3. 列表行末尾操作按钮（如 `SessionDirectoryScreen` 的 `⋯`、`MyScreen` 的 `>`）与关键浮层保留合理的右侧触控安全区（`padding(end = 4.dp~8.dp)`），并通过 P1-2 将 `ChatPluginSheet` 改为 2×2 网格，自然避免右侧边缘内容被遮挡。

---

### 【P2-2】微交互与视觉细节打磨（锦上添花，提升答辩高级感）

1. **统一空态与加载态美学**：
   - 替换裸奔的灰色 `CircularProgressIndicator` 为松绿纤细 `CircularProgressIndicator(strokeWidth = 2.dp, color = Mono.Pine)`；
   - 聊天等待回复态（`正在整理需求…`）增加轻盈的 3 点微呼吸动画或柔和松绿指示，避免生硬纯灰字；
2. **聊天气泡质感**：
   - 用户气泡：微暖灰 `#F2F4F1`（非冷白灰 `#F3F3F4`），圆角 `RoundedCornerShape(18.dp, 18.dp, 6.dp, 18.dp)`，右下角小圆角体现对话指向感；
   - AI 回复：保持无气泡大留白杂志排版，优化段落间距与首句重点层级；
3. **无障碍与自动化测试语义保留**：
   - 所有被替换为矢量图标的按钮（打开侧栏、设置、语音输入、停止录音、发送、底栏 3 Tab）必须保留清晰的 `semantics { contentDescription = "..." }`，确保无障碍与 UI 测试不受影响。

---

## 4. 关键文件索引地图

| 涉及文件（相对仓库根路径） | 对应任务编号 | 改动重点 |
|---|---|---|
| `app/src/main/kotlin/com/emptor/app/ui/theme/EmptorTheme.kt` | P0-1, P0-3 | 补全 M3 容器色（杜绝默认紫），统一纸墨松绿 Token |
| `app/src/main/kotlin/com/emptor/app/ui/components/EditorialComponents.kt` | P0-3 | 对齐 `EditPalette` 与 `Mono` 色值/圆角/卡片规范 |
| `app/src/main/kotlin/com/emptor/app/ui/components/`（新增 `EmptorIcons.kt` 或扩展） | P0-2, P0-5 | 统一线性矢量图标替代 `🎙`、`⚙`、`☰`、`＋`、`↑` 等 |
| `app/src/main/kotlin/com/emptor/app/ui/dialogue/GlassChat.kt` | P0-2, P0-3, P1-2 | 升级 `glass()`、`Composer`（守住单树防键盘闪退）、2×2 `ChatPluginSheet`、`OutputCards` 芯片样式 |
| `app/src/main/kotlin/com/emptor/app/ui/dialogue/GlobalPage.kt` | P0-1, P0-3, P0-5, P1-1 | 顶部定制松绿胶囊、三段式侧边栏抽屉、首页快捷提示、统一卡片按钮、来源卡片美化 |
| `app/src/main/kotlin/com/emptor/app/ui/dialogue/TradeDialogueScreen.kt` | P0-4, P1-3 | 顶栏简化、空态隐藏 v3 仪表盘、消除底部 4 层堆叠、单行横向确认卡片、哈希文件名清洗、记忆状态徽章 |
| `app/src/main/kotlin/com/emptor/app/ui/components/AnalysisProgress.kt` | P0-4 | 配合提供紧凑单行进度胶囊变体 |
| `app/src/main/kotlin/com/emptor/app/ui/navigation/BottomDock.kt` | P0-3, P2-2 | 增加双字中文标签、重绘中间 Tab 图标、改松绿激活色 |
| `app/src/main/kotlin/com/emptor/app/ui/navigation/AppNavigator.kt` | P0-6 | 修复从 `MainTab.CHAT` 进购买/记忆/新建页后返回错落 `DECISIONS` 的返回栈 Bug |
| `app/src/main/kotlin/com/emptor/app/ui/DecisionApp.kt` | P0-6 | 核对 `MainTab.CHAT` 子页渲染与返回栈联动 |
| `app/src/main/kotlin/com/emptor/app/ui/session/SessionDirectoryScreen.kt`、`MyScreen.kt`、`ScreenPermissionScreen.kt` | P0-3, P2-1 | 统一视觉间距与圆角、补充无障碍快捷球引导提示 |
| `engine/src/main/kotlin/com/emptor/engine/chat/ChatOrchestrator.kt` | P1-1, P1-4 | 全局 RAG 来源按 `sessionId` 去重与标题清洗、区分断网/超时/鉴权异常文案 |
| `app/src/test/kotlin/com/emptor/app/ui/navigation/DecisionNavigationTest.kt` 及引擎单测 | P0-6, P1-1, P1-4 | 新增返回栈回归测试、RAG 去重与错误分类单测 |

---

## 5. 验证门禁与最终交付标准

### 5.1 必跑自动化门禁（全部 0 失败）

在纯 ASCII 构建目录（如 `F:\dsh\build\emptor-v4`）依次执行并贴出真实结果：

1. **契约与 Fixture 自洽校验**：
   ```powershell
   F:\python\python.exe tools\check_contracts.py
   ```
   预期：`OK: 契约与 fixture 自洽`
2. **三模块全量单元测试**：
   ```powershell
   .\gradlew :collect:testDebugUnitTest :engine:testDebugUnitTest :app:testDebugUnitTest
   ```
   （本机可使用 `F:\dsh\toolchain\gradle-8.9\bin\gradle.bat`，JDK 17 + `GRADLE_USER_HOME=F:\dsh\toolchain\gradle-home`）
   预期：全部通过，0 Failures。
3. **打包 Debug APK**：
   ```powershell
   .\gradlew :app:assembleDebug
   ```
   预期：成功产出 `app-arm64-v8a-debug.apk` 与 `app-x86_64-debug.apk`。

### 5.2 模拟器 / 真机实测验收清单（需附截图验证）

安装新包后逐项核验并保存对比截图：

- [ ] **01 首页空态**：无任何默认淡紫；顶部双胶囊松绿/暖灰克制高级；无彩色 `🎙` Emoji；首页含快捷提问胶囊；底栏 3 Tab 图标清晰（中间不再像垃圾桶）且带双字标签。
- [ ] **02 键盘弹起态**：点击输入框弹出软键盘后稳定保持，**绝不闪退关闭**；语音输入点击录音、取消、转写正常。
- [ ] **03 插件面板态**：点击 `＋` 呈现精致圆角 2×2 网格面板，无重复联网开关、无右侧裁切。
- [ ] **04 侧边栏抽屉态**：顶部搜索 + 按日期分组带时间/摘要的会话列表 + 底部带线性图标的固定功能区；无锯齿 `⚙`。
- [ ] **05 返回栈验收**：从首页侧边栏分别打开「已购与交付核验」「个人记忆」「新建商品会话」，按返回键后 100% 精准回到「全局聊天」Tab。
- [ ] **06 自动建会话 & 新会话对话页**：输入「我想买一个人体工学椅」→ 弹出精致松绿风格 `CreatedSessionCard` → 进入专属会话后，**空态不再出现巨大 `0 已保存 / 0 待分析` 仪表盘**，底部无 4 层堆叠，清晰展示当前记忆隔离状态。
- [ ] **07 已有材料/确认点的重会话页**：确认卡片紧凑为单行横向操作栏，无 `01530c80a020fe6e.png` 类哈希文件名裸露；`查看最新内容 ↓` 以轻悬浮小胶囊展示。
- [ ] **08 全局 RAG 回复与断网提示**：同一商品不再重复渲染两张相同来源卡片；断网时明确提示网络不可用并降级端侧 RAG。

### 5.3 交付回复格式要求

最终交付时请输出：
1. **改动摘要**（按 P0 / P1 / P2 勾选完成状态与涉及文件）；
2. **前后视觉与体验对比说明**（附新截图路径）；
3. **测试与构建命令实测结果**（精确到套件数/用例数）；
4. **未改动/留待后续确认的事项**（并确认未越界提交 `local.properties`、未擅自 `git push`）。

---

## 6. 2026-12-30 增补验收口径（极净瓷白锐边炭黑主钮与 6 大高定会话组件）

在合入 `origin/4.0`（关注参数联动、引擎参数核对隔离、日夜模式、新手使用指南）的基础上，视觉、动效与 6 大会话组件按网页样板 `emptor_v4_ceramic_components_mockup.html`（炭黑主钮版）执行以下统一验收标准：

- [x] **日夜双套瓷白炭黑体系（零科技蓝残留）**：日间 `#FCFCFB` 极净瓷白画布 + 纯白卡片 + `0.8dp` 银边 `#E7E8E7` + 极简炭黑主钮 `#141716`；夜间 `#0C0F0E` 黑曜底 + `#151B19` 烟熏主卡 + 极轻银白顶光 + 月白主钮 `#EEF2F0`，所有 `ModalBottomSheet` 与 `Switch` 同步高对比适配。
- [x] **6 大专属白名单会话组件 + 缩略图待发队列**：`CeramicCards.kt` 实现需求摘要、商品对比、待确认、结算核对、交付核验、记忆提醒 6 套专属卡片布局，并落地 `AutoCapturePendingStrip`（自动采集开关 + `待发送 N 张` + 右上角 `×` 可删截图缩略图横排）。
- [x] **物理动效与底栏统一**：卡片、瓷釉胶囊与参数按钮统一接入 `Modifier.pressBounce` 弹簧回弹；瓷釉浮岛底栏带极简双字标签（`聊天 / 材料 / 我的`）与弹性滑块；`+` 2×2 功能表平滑展开；`SpatialPage` 淡入弹簧阻尼切屏。
- [x] **原 Logo 与专属图标收口**：恢复原手提袋放大镜 `emptor_logo.webp`；「我的」页补齐 `Mark.Moon/Sun`（深色黑曜 Switch）与 `Mark.Book`（新手指南），无图标撞车；新手引导弹窗统一瓷白炭黑日夜配色。
- [x] **`design-studio` 场景 A 精修复检（基于 `7b3f313` 叠加落地）**：
  - 去除 `GlassChat.kt` 多段绿灰斜光与 `BottomDock.kt` 径向白光斑，保留 `snap/spring` 拖拽跟手物理动效，并修复切换夜间模式瞬间底栏激活色闪黑；
  - 新增语义状态 Token（`StatusOkBg` / `StatusOkFg` / `SurfaceTopRim` / `SubcardBg` / `SubcardBorder`）与 `Mark.Check`，消除 `ManualCaptureScreen.kt` 及通用修饰器裸色硬编码；
  - 严格统一同心圆角（主卡 `24dp = 12dp + 12dp`、底栏 `30dp = 24dp + 6dp`）与数值 `tnum` 对齐，读屏页补齐图标+文字状态徽章及一屏单炭黑主按钮层次。
- [x] **2027-01-02 省赛全套高端化与四层防脏文本门禁验收**：
  - L1–L4 四层防脏文本管道落地并附回归单测（`MaterialTextSanitizerTest`），搜索栏词、追踪 URL、哈希文件名与未命名占位名永不污染 RAG 与首页；
  - 材料页直进新版极净瓷白会话页，终结 v3/v4 割裂；
  - 会话 0ms 预算滑块 + 单价切换 + 合并问法 + 3 步推理微进度 + 「替爸妈把关」大字与语音朗读 + 原图 `bbox` 自动缩放 + 脱敏核对单长图导出 + 跨应用随身待核通知 + 「数据与隐私透明仪 & 性能看板」全部按 `design-studio` 日夜双套规范实装验收。
- [x] **2027-01-02 晚用户实测 4 项精修验收**：
  - 彻底清除 `ParameterData` JSON 参数裸露与 `Web View` 占位分组，A 类公开规格联网带明确出处直接作为真实信息展示并保留链接证据；
  - 彻底区分「① 需求对话」与「② 有据终审」两屏构图（切 Tab 自动回顶立见变化），② 屏 1:1 还原样板 2 列并排商品对比卡；
  - 重绘 `JourneyIntentScreen` 交易条件页并大幅砍减冗余解释文字，`GlobalPage` 对齐样板极简构图。
- [x] **2027-01-02 深夜纯 AI 结构化提纯收口验收**：
  - 彻底废除 `ParameterData.sources()` 前端关键词暴力硬抠与乱码分组展示，接入引擎侧 `StructuredCompareApi` / `AiStructuredExtractor`（一次喂给 AI 去噪、同款合并、干净数值与待问清单提取 + 真实 `material_id` 引用防幻觉 + 指纹 0ms 缓存）；
  - `② 有据终审` 统一消费单一 AI 结构化结果，点击任意价格/参数直达本机原图/原文依据，消除新旧双轨卡片重复堆叠，并补齐 `AiStructuredExtractorTest` 与 `ParameterLinkTest` 回归单测。
- [x] **2027-01-03 台账增量合并与统一 RAG 双路 Meta 路由验收**：
  - `StructuredCompareSnapshot` 追踪 `processedMaterialIds`，新增材料仅将既有台账 `existing_products` + 本次新增材料 `new_materials` 送入 AI 增量合并，代码层保底保留存活既有商品（防漏丢、省 token）；
  - 提纯同步将有效原材幂等写入统一 RAG 库；`RagKnowledgeStore.search` 支持跨会话个性化（`excludePlanId`）与本会话冷门细节回查（`onlyPlanId`）双路 Meta 路由，`sendSessionChat` 同步挂载 `session_products` 台账与 `session_rag_details`。
- [x] **2027-01-03 平板真机实测 9 项整改验收**：
  - 彻底重绘极净黑白 `ManualCaptureScreen`（去除旧大绿靶心与大块绿底，明确显示「截图 X 张 · 纯文本 Y 份」+ 横向缩略图/文本预览弹窗）；
  - 升级「需求对话」自适应炭黑用户气泡 + 极净瓷白/黑曜 AI 卡片 + 搜词胶囊 + 平板宽屏限宽居中；
  - 接入 `TYPE_ACCESSIBILITY_OVERLAY` 顶部随身核对微胶囊（零额外权限）、防系统瞬态弹窗误退出（3.5s 宽容防抖）、防静止连拍及 `svg+xml;base64` 源头清洗；
  - AI 提取结果自动回查原图 `box` 坐标并在 `FullImageViewer` 绘制高对比双环「AI 提取位置」框；修复预算滑块拖动卡顿、对话自动同步任意品类关注项、单商品自适应铺宽及「我的」页 RAG 经验与原材切片区分展示。
- [x] **2027-01-03 三态参数（`AMBIGUOUS`）风险体检与真机缩略图收口验收**：
  - 对比卡升级为三态渲染（`✓ 已采集` / `⚠ 原文词` 陶土微标 / `! 待问`），点击 `AMBIGUOUS` 参数弹层展示「⚠ 表述偏泛 · 建议向客服核实」、结合价位与品类常识的客观核查提醒卡片、`复制针对性追问` 及 `定位原图 / 原文 ›`；
  - 修复读取页落盘截图路径与头部计数 100% 同步、清洗摘要中的 PUA 图标字符与导航壳短行；「本会话材料」横条加载真实截图缩略图；`MergedCustomerAskCard`「去采集」按钮避让平板右侧系统悬浮球。
