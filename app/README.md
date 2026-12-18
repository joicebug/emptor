# app · A 的工作区

> **本机正式开发目录**：`/Users/hans/Desktop/软件创新大赛/emptor/app/`。已从 GitHub 克隆；旧原型的前端功能已经迁入本模块，所有本机开发工具和源码现统一在 `emptor/` 下。迁移与编译说明见 [LOCAL_DEVELOPMENT.md](LOCAL_DEVELOPMENT.md)、[docs/README.md](docs/README.md)。


把判断变成能看懂的东西：首屏「还有 N 件事没确认」、详情页、点开原文高亮，以及用户选图 / 分享 / 粘贴的入口。

## 2026-12-18 · 删除交易：行尾「⋯」菜单、硬删不可恢复（2.0）

交易目录每行尾新增「⋯」菜单，选「删除交易」先弹确认框：标题会从交易目录消失，材料原文、核对记录与报告会一起从本机删除，无法恢复。确认后走 `EngineApi.deleteSession(sessionId)`，整笔交易硬删（材料索引与原文、任务、视图、核对报告、抓屏交接包、Precaution 一起清），其他交易不受影响。

- 删除当前打开的会话会清空当前会话状态并回到目录，恢复提示指向上一笔未删会话；商品目录里的删除入口沿用同一确认文案与硬删口径。
- 有处理中任务时 D 回 `E_JOB_BUSY`，不存在回 `E_SESSION_MISSING`；界面显示错误，不假装已删。
- 验证：`EngineApiSessionTest` 3 项硬删、`SessionDirectoryTest` 新增 1 项；`:engine:testDebugUnitTest`、`:app:testDebugUnitTest`、`:app:assembleDebug` 通过。平板（设备 0302105046581540）已安装本次 APK，实测行尾「⋯」→「删除交易」→ 确认框显示与取消正常。

## 2026-12-17 · 联网补充信息：摘要先行、出处可点、按来源归并（2.0）

2.0 接进商品级外部标称后，商品页每个参数要贴两份来源块，同一个规格页重复三四遍，而网址本身一次都没出现。这一轮按「摘要先行、详情折叠、按来源归并去重」重做展示层：

1. **归并**：会话级维度来源、每条 `external.source`、特有项来源先按网址归一化（scheme＋host 小写、保留端口、去 fragment 与末尾斜杠）再合并，同一网址只出一张来源卡；fixture 的三条同网址来源归并后只剩一张，覆盖「快门数、视频规格」。
2. **出处显式**：每条外部标称与每个参数卡都带一行网址原文，整行可点、「复制网址」另给；长网址在 `/`、`?`、`&` 后插零宽空格折行，打开与复制仍用原串（`SelectionContainer` 会吃掉整行点击，已不用）；协议或主机名不合法（`intent://` 等）不渲染可点行，退化成纯文本并标「未核验 · 出处网址打不开」，计数与摘要一律按未核验处理。`UnverifiedLeadsSection` 的网页来源同一套组件。
3. **两轴可信度**：出处核验（已核验 / 未核验 / 模型常识·无外部出处）与型号匹配（同型号 / 同系列，未确认具体版本）分开显示。归并时来源卡取该网址最强状态，单条参数取自己最弱状态——快门数那条外部值是 `UNVERIFIED`，chip 仍写「快门数 · 该条未核验」，不允许被官方页洗白。
4. **折叠**：参数卡默认只显示名称＋徽章＋两行摘要（徽章与名称同行，标题最多两行省略，放不下由 `FlowRow` 换行），材料没写（`ABSENT`）或低于参考要求的项才默认展开，`UNVERIFIABLE` 不再当作材料没写；用途输入收进「修改用途与购前参数」按钮，核验口径的补充说明收进「这些状态怎么来的」按钮（定义与来源卡口径常驻两行）；来源详情有单卡展开与「展开全部来源详情」，展开态按来源 key 保存，来源刷新后仍跟着内容走。会话页不再重复打印两遍用途。
5. **不重复**：顶部数量条报过的数字，摘要行不再报第二遍；徽章写过的「同系列，未确认具体版本」，摘要里删掉；有现成问法就不再补「可向卖家询问」；来源区不再自带数量条；外部标称块删掉「出处」标签行，展开块不再重复折叠摘要里的参数值。

A 端不联网复抓，只能判断网址协议与能否打开，内容真伪仍归 D；D 侧的确认与处理结果见 [PRECAUTION_EXTERNAL_SOURCE_UI_20261217.md](docs/PRECAUTION_EXTERNAL_SOURCE_UI_20261217.md)。验证：`:app:testDebugUnitTest`（19 项）、`:app:assembleDebug`、`:app:lintDebug`、两个 `check_*.py` 全绿；模拟器两态渲染逐张截图核过（折叠展开、徽章换行、长网址折行、复制与整行点击、说明按钮开合）；整行点击实测起 `ACTION_VIEW`，Chrome 按原串打开真实页面。第二轮收密度后商品页顶部摘要与卡内摘要各短一截，`PrecautionPresentationTest` 19 项仍全过。另：契约 fixture 里那条出处网址实测 404，D 已换成可打开的 sonystyle 规格页（2026-12-18）。

## 2026-12-03 · 分组改到核对之后，组名由模型判（P72）

上一轮把组名从「商品」修成了型号，但分组仍发生在核对之前：先按页面骨架猜组，再逐份调模型看内容。用户指出这是顺序问题——分组本该先看过内容。D 侧已把 `Pipeline` 改成 ②③④⑤ 跑完再归组，并让模型直接判「哪几页是同一个商品」。A 侧不用改代码，行为变化有三点：

1. 新会话核对完，商品目录里的组名会带型号（`iPhone 17`、`vivo x300`），「待命名 1/2/3」连号不再常见；
2. 组在核对之后才生成，所以「处理进度」显示完成时目录已经是分好的，用户不用手动刷新；
3. 模型判组失败会退回纯规则分组，界面表现与上一轮一致（可能仍出现「待命名 N」）。

## 2026-12-03 · 读屏被系统重启后自动恢复，加 adb 调试控制面

真机上「一按开始监听就停」的根因不在按钮，而在无障碍服务：切页、拉通知栏、`uiautomator dump` 都会让 Android 销毁并重建服务，旧代码在 `onServiceConnected()` 里无条件 `stop(null)`，于是用户看到「刚开始就结束」。这一轮：

1. **恢复**：`ManualCapture.start()` 先登记 `EmptorApplication.desiredRead`（会话 + 目标 + 是否自动）再去等服务的 2.5 秒握手，避免握手期间的重建读到空值；服务重建后 `onServiceConnected()` 按它续上并打 `resume read target=…`。`onCaptureStopped(reason, recover)` 的 `recover = true` 表示「服务没了但用户还想要」，界面改为提示「读屏被系统重启，正在自动恢复…」并每 200ms 轮询到 `isReading`，15 秒没恢复才提示去系统设置里重开无障碍。用户主动「停止监听」才清 `desiredRead`。
2. **目标应用记忆**：选过的应用写进 `AutoReadPrefs`（`target`），重启 App、换会话不用每次重选；选「其他」时的空白不落盘。
3. **adb 调试控制面**（仅 `src/debug`，release 不含）：`DebugControlReceiver` 支持 `com.emptor.app.DEBUG_START / DEBUG_TARGET / DEBUG_STOP / DEBUG_SAVE / DEBUG_STATUS`，状态同时写 logcat（tag `EmptorDbg`）和 `filesDir/debug_capture.log`。联调只用广播 + `logcat -s EmptorDbg:*`，不要用 `uiautomator dump` 定位控件——dump 会打断服务，坐标也随横竖屏缩放漂移。

示例：`adb shell am broadcast -a com.emptor.app.DEBUG_START -p com.emptor.app`（不带 target 就用上次选的应用），随后 `adb shell monkey -p com.taobao.taobao -c android.intent.category.LAUNCHER 1`，`DEBUG_STATUS` 看 `reading/pages/notice`，`DEBUG_SAVE` 保存。

## 2026-12-03 · 商品可以改名，抽不到名字显示「待命名 N」

原来读屏抓的商品组名几乎全是「商品」，界面分不出是 iPhone 17 还是别的——根因在 D 侧没从无障碍树里抽到标题（淘宝把标题放在 `desc` 字段），修法见 [P71](../docs/plan/待决问题.md)。A 这一轮补两处：

1. **兜底文案**：组名为空时不再显示「商品」，改成「待命名 1」「待命名 2」——明确告诉用户「这个还没认出来」，而不是假装有个名字。
2. **改名入口**：商品详情页标题右侧「改名」按钮，`AlertDialog` + 输入框，最多 24 字；核对中或已结束时灰掉。提交走 `SessionViewModel.renameGroup(sessionId, groupKey, title)` → `EngineApi.renameGroup`，成功的组在 `groups.json` 里标 `source = MANUAL`，之后重新分组不再覆盖。

改名的不是契约字段，不升 `schema_version`；`EngineApi.renameGroup` 的基类默认实现返回 `E_INVALID_ACTION`，老引擎接上也不会崩。

调试入口新增 `com.emptor.app.DEBUG_ANALYZE`（强制重跑分析，用来让分组按新材料重算），同样只在 `src/debug`。

## 2026-11-30 · 多商品分组（实施中，阶段 A，界面为三层目录）

一个会话里可以有多个商品。A 这一轮把界面改成**三层目录**，数据全来自 D 的新接口，**A 不自己做分组、不跨组算数**：

1. **第 1 层 · 首页 = 会话目录**：一行一个会话（会话名 + 「2 个商品 · 3 件待确认」/「核对中…」/「已结束」+ 时间），首页不出现商品名与价格；没有会话时只有新建引导。数据用 `listSessions()` 的 `groupCount` / `pendingCount`。
2. **第 2 层 · 会话详情 = 商品目录**：第一行固定「横向对照」（少于 2 个商品灰掉并注「至少需要两个商品」）；中间每个商品一行「18 份材料 · 2 件待确认」；最后一行「未归类 · 3 份 · 不参与核对」。数据用 `listGroups()` 的 `materialCount` / `pendingCount`。
3. **第 3 层 · 商品详情**：`‹ 返回` + 商品名 + 汇总；页内三小节「待确认 / 材料 / 原文依据」，去掉左侧分区栏；材料行「修改归属」（`setMaterialGroup`）改完刷新本页与目录数字。
4. **横向对照页**：`getGroupTable` 六维 × 商品，缺项按 `CellStatus` 分「—（没写）」与「未分析」两种；前者可点开对应确认点，后者不可点。**不排序、不标红、不写推荐语。**
5. **Tab 调整**：底部两个 Tab——**核对**（分层审阅台首页）与**我的**（我的材料归档 / 数据与隐私 / 采集设置 / 模型设置 / 关于）；删原「决策 / 材料 / 会话」三 Tab；删 `MultiProductNotice`。**「我的」里不放任何业务动作**（不处理确认点、不改归属、不新建交易），「我的材料」只读。
6. **投料与采集**：会话级「新建交易」把材料交给分组器；商品级「补充材料」直接归到该组、不跑分组；持续读屏采集的「开始监听」只在会话详情顶部；商品级要采集只给「抓一张当前页面」（单次、归属明确，不会串组）。

接口：`listSessions`（`groupCount` / `pendingCount`）/ `listGroups`（`materialCount` / `pendingCount`）/ `setMaterialGroup` / `getGroupTable`，`MaterialInfo` 加 `title`、`groupKey`。口径见 [contracts/README.md](../contracts/README.md) §10 与 [功能流程 md](../docs/plan/多商品分组与横向对照_功能流程_20261130.md) §3–§4。

## 2026-11-18 · A 正式引擎对接与修复（功能分支）

> **当前提交与待决状态**：[2026-11-18 仓库状态快照](docs/STATUS_SNAPSHOT_20261118.md)；该文件区分 A 已验证、D/C/B 待交付、队长待裁决以及 PR 合并状态，不代表项目全部完成。

- 正式 `MainActivity` 通过 `EmptorApplication` 的进程级 `EngineApiImpl` 访问 D 的真实会话、送料、材料和任务接口，不再把生产操作接到 `AwaitingEngineApi`。应用只负责 UriReader 与注入，实际落盘归 D；**由于 D 尚未完成出站前 L2/L3 脱敏门禁，目前不在 A 端接任何联网模型/分析链，DONE 仅表示已入库，绝不伪造确认点。**
- D 返回的 `AnchorImage.rect` 现在是**原图像素**，A 用原图宽高做屏幕映射，包含降采样后仍能定位；与 fixture 演示数据保持相同单位。
- 尚未创建会话时接收系统分享，临时保留在材料 ViewModel，创建会话后让用户手动提交并**自动切到任务进度**，避免入口错误导致分享直接丢失；不存到本机偏好中。
- DONE / EMPTY / 读屏开关措辞避免将「已落盘」「部分材料可能未看」「已请求开启」夸大成「已全部核验」「已实际启动服务」。
- `getMaterialText`、`listPoints` 两个新增接口**明确批准**，仍待 D 在其代码区实现；对应 A 的缺口和验收在 [A → D 11 月 18 日交接](docs/A_TO_D_DECISIONS_20261118.md)。A 不擅自扩写九方法契约。


## 当前交互（v1.6 取消常驻左侧栏）

- **页面全宽展示**：决策和材料的常驻 66dp 侧栏已经取消，页面不再被左侧导航挤占；顶部仅保留一个菜单按钮和当前模块/子功能的轻量标识。
- **导航仍然可用**：点击左上角菜单或从左侧激活区域向右滑动可展开 ChatGPT 手机版风格抽屉；在抽屉中左滑、点遮罩、关闭按钮或系统返回可收起。
- **不影响业务**：四个决策子功能和四个材料子功能保留，各自状态不丢失。全局 Dock、Liquid Glass、Logo 下拉手势和 EngineApi 保持不变。
- **验证**：运行 `python3 app/.local-debug/check_drawer_no_rail.py` 检查全宽展示、菜单开关、双向拖动、子功能跳转及 Dock。

## 上一版（v1.5 左侧抽屉跟手滑动）

- **从左侧栏向右拖动**，浅色抽屉会根据手指位移实时跟进；在抽屉内**向左拖动**，逐步收起。松手按滑动距离和速度一次性回弹吸附，不会在拖动时启动追随动画。
- **ChatGPT 移动端式简洁导航**：接近全宽的柔和米白色侧栏、单列功能入口、轻灰选中态、右侧露出内容及随展开程度变化的背景遮罩。点击「菜单」可打开，点击遮罩、关闭按钮或 Android 返回键可关闭。
- **手势互不抢占**：只识别左侧栏或抽屉内开始的**横向**手势；屏幕内容垂直滑动、顶部继续下拉 Logo、底部 Dock 的源码和动效保持不变。Android 仍保留系统边缘返回手势，请从可见的窄侧栏内横滑打开抽屉。
- **验证**：`FeatureDrawerGestureTest` 检查跟手位移、边界/速度阈值、触发区域；`app/.local-debug/check_drawer_swipes.py` 在 Pixel 7 模拟器验证左右滑动、遮罩、系统返回、竖向手势与模块切换。

## 上一版（v1.4 决策/材料左侧子模块导航）

- **左侧功能栏**：决策分「总览 / 清单 / 依据 / 处理」，材料分「添加 / 文字 / 清单 / 进度」。默认显示窄图标栏和短名称；点击「菜单」可以展开完整功能介绍。选择后右侧只呈现对应功能，不再把所有模块堆成一张长页面。
- **功能真实可达**：清单可进入确认点详情/原文；材料清单可进入材料详情；选择图片、粘贴/文字提交后可在「进度」查看真实 D 返回状态与恢复入口。没有会话时仍可查看各子模块的结构，但需要接口的操作不可伪造完成。
- **功能隔离**：选中的子模块由决策或材料各自的 ViewModel 保存，切换 Dock 不丢失选择；共用 `FeatureSidebar` 只处理导航视图，不持有业务数据。
- **保持原样**：Liquid Glass Dock、下拉 Logo、正式 EngineApi 九方法签名以及 Debug 设计工作台不变。
- **详见**：[左侧子模块导航说明](docs/LEFT_SIDEBAR_NAVIGATION_V1.md)。

## 上一版（v1.3 错误状态、反馈与任务恢复）

- **错误文案与处理办法**：`ui/UiErrorText.kt` 逐项覆盖 `origin/main` v0.4 的公开错误码，对文件过大、隐私遮盖不完整、引用不匹配等给出可执行的下一步；不直接展示 D 的内部错误内容。
- **确认点反馈闭环**：`CONFIRMED / SKIPPED / FALSE_POSITIVE / SUPPLEMENTED` 全部可通过正式 `recordAction` 提交，误报和已补充有二次确认，提交期间禁止重复点击，只有收到 D 的 `EngineResult.Ok<ConfirmPoint>` 后才更新状态。补充材料上传和“已补充”反馈是用户明确执行的两步动作。
- **会话/任务恢复界面**：`domain/RecoveryJournal.kt` 仅保留 D 返回的本机 sessionId 和最近一个待查询 jobId（App 私有存储）；会话页可手动载入上次编号，材料页可手动继续查询任务状态。存储的 ID 本身不代表恢复成功；是否 DONE/FAILED 仍以 `getJobStatus` 为准；忽略本机记录不取消后台。
- **设计工作台仍独立**：`TaskRecoverySection` 与正式材料页复用；可预览待恢复、查询失败及 QUEUED/RUNNING/DONE/FAILED，另增加“会话恢复”页面。无真实接口数据时绝不造会话或任务。
- **待 D 确认的接口**：TEXT 全文及 quote 定位、`hasMore` 剩余确认点、正式九方法模块同步、`SUPPLEMENTED` 语义和历史任务恢复能力。见 [D → A 对接清单](docs/D_INTERFACE_HANDOFF_20261112.md)。
- **本地验收**：单元测试、Lint、193 项 schema/fixture 检查、`check_feature_boundaries.py` 及模拟器页面导航回归。

## 上一版（v1.2 正式用户页面与设计工作台隔离）

- **A 负责所有 UI**：决策、材料、会话、读屏与权限、错误状态均保留真实页面，不再用“由某组负责”占位代替正式界面。
- **正式用户路径**：无会话、无材料、无确认点等显示完整用户空态；API 未接入时不伪造成功状态，错误统一转换为用户友好说明。
- **独立设计工作台**：仅 Debug 版在「会话 → 页面设计工作台」提供入口，九个设计子页面可进入；详情、材料、权限预览直接复用正式组件，可切换加载、空态、失败、正常状态，所有样例仅保存在预览局部状态。
- **彻底降低导航耦合**：DecisionRoute、MaterialsRoute、SessionRoute 仅接收自身屏幕与导航回调；AppNavigator 只持有页面类型或 ID，不再存储材料及原文业务对象。模块边界可运行 `python3 app/scripts/check_feature_boundaries.py` 验证。
- **不改 Dock/Logo**：继续使用原 Liquid Glass Dock 与顶部下拉 Logo，不修改 D/C/B 代码。
- **详见**：[用户与设计模式、模块架构及验收](docs/USER_DESIGN_MODES_V1.md)。

## 上一版交互修复（v1.1 顶部 Logo 跟手优化）

- **拖动阶段不再重启弹簧**：用户滚动到顶部后继续下拉，按未被列表消费的手势位移直接更新 Logo 和内容图层；不对每一次拖动做 `animateFloatAsState`。
- **松手后单次回弹**：释放时仅执行一次 `Animatable` 弹簧；反方向滑动按距离逐渐收起，避免微小反向位移突然清零。
- **避免无关重组**：只在 `graphicsLayer` 中读取位移与透明度，内容区域不因每帧的 Logo 偏移重复组合；切换页面立即复位，Dock 文件与透明 Logo 资源不变。
- **验证**：`PullLogoStateTest.kt` 覆盖越界触发、反向手势、释放与换页清零；Pixel 7 模拟器检查拉出 / 回弹 / 正常隐藏。实机流畅度仍受设备刷新率与实时玻璃模糊性能影响。

## 上一版架构（v1.0 页面独立、按功能分组）

- **决策模块**：ui/decision/ 只负责清单、确认点、问法与原文，独立 DecisionViewModel。
- **材料模块**：ui/materials/ 只负责截图、文字、提交、材料预览和任务进度，独立 MaterialsViewModel。
- **会话模块**：ui/session/ 只负责创建会话、读屏与权限，独立 SessionViewModel。
- **轻量导航与共享契约**：AppNavigator 只保留 Dock/页面栈，ActiveSession 只共享当前会话 ID；材料 DONE 通过 FeatureEvents 通知决策刷新，各模块不互相调用 ViewModel。
- **共享图片渲染不共享业务逻辑**：decision/EvidenceScreen 与 materials/MaterialPreviewScreen 各自负责自己的业务与图片请求，仅共用 components/OriginalImageState。
- **不改视觉与真实 API**：到顶继续下拉 Logo、Liquid Glass Dock、正式九方法 EngineApi 定义与无测试数据状态保持，设计目录及所有子页面仍可进入。
- **详见**：[页面独立架构与模块边界](docs/FEATURE_ISOLATION_V1.md)。

## 上一版交互（v0.9 顶部下拉显示 Logo）

- **正常隐藏**：移除固定 `Scaffold.topBar` 品牌栏，顶部不再占位，也不显示“交易有据”名称或“设计中”标记。
- **到顶继续下拉**：页面滚动到起点后额外向下拉，才渐显用户选定的透明购物袋放大镜 Logo；页面内容随手指轻移，松手回弹后隐藏；中途正常滚动不会触发。
- **全页面复用**：决策、材料、会话及滚动子页面共用 `PullToRevealLogo.kt` 的嵌套滚动逻辑；Logo 资源依旧为 `res/drawable-nodpi/emptor_logo.webp`，不改变 Dock 原有 Liquid Glass 样式和交互。
- **测试**：可在 Pixel 7 模拟器中持续下拉检查显示与释放复位，附有 `PullLogoStateTest.kt` 对触发、限幅、反向滚动和释放的单元测试。

## 上一版 UI（v0.8 清晰导航 · 主流列表式交互）

- **交互重排**：原先满屏独立彩色卡片改为统一中性色信息面板、标准列表导航行（带 › 箭头）及明确的主操作按钮；保留 INS 风格标题与留白。真实数据下的决策清单、详情、原文也同步统一。
- **设计入口收纳**：九个子页面集中到“页面目录”，首页不再展示全部开发期入口；材料、会话仍可访问目录。
- **无测试结果**：保持 AwaitingEngineApi，不自动展示 Fixture，不伪造订单、会话、确认点或处理任务。
- **Logo/Dock 保留**：品牌顶部固定居中，Liquid Glass Dock 源码与行为未变。
- **设计依据及路由说明**：见 [docs/UX_CLARITY_V2.md](docs/UX_CLARITY_V2.md)。

## 上一版 UI（v0.7 协作占位与完整设计入口）

- **移除测试展示**：`MainActivity` 不再自动注入 Fixture 病例或测试 sessionId；默认注入 `AwaitingEngineApi`，由 D/C 未接通的接口返回明确“由对应组负责添加”提示，禁止假任务、假判断。
- **保留可编辑页面**：决策首页含 9 个子页面设计路由（确认详情、图片和文本原文、图片和文本材料预览、任务进度、读屏权限、空态、错误态），材料页与会话页也提供直达入口；所有设计预览均标记“非实际业务结果”。
- **品牌和 Dock 无变动**：固定居中购物袋 Logo 及原有 Liquid Glass Dock 样式、滑动与切换逻辑全部保留。
- **完整路由与分工**：见 [docs/A_FRONTEND_COMPLETENESS.md](docs/A_FRONTEND_COMPLETENESS.md)。正式 API 接入后，真实业务仍通过原有 ViewModel 和 EngineApi 访问。

## 上一版 UI（v0.6 INS Editorial 改版 · Dock 原样保留）

- **视觉**：Instagram 式杂志编辑排版：衬线标题、奶油黄/丁香紫/暖桃/薄荷绿拼贴、不对称双栏、混合字号与照片墙式材料卡。顶栏使用用户提供的透明购物袋放大镜 Logo，图标及「交易有据」在屏幕顶部正中固定显示（`res/drawable-nodpi/emptor_logo.webp`）；页面重排但没有改动 `navigation/BottomDock.kt` 或 `navigation/LiquidGlass.kt`，原有 Liquid Glass 外观、拖动与实时背景采样保留。
- **真正联动**：决策 → 详情 → 原文；详情反馈调用 D 的 `recordAction` 后刷新待确认清单；材料列表调用 `getMaterials` 且可看整图；材料/会话/决策支持跨模块快速跳转；提交后通过 `getJobStatus` 追踪任务（在正式 D 可用时）。
- **最新接口目标**：按 GitHub `origin/main`（2026-11-12）《项目约定》v0.4 的 **九方法 EngineApi**，统一 `EngineResult`，材料改 `SubmitItem`，确认点带 `status`，摘要带 `hasMore`。当前工作分支 D 文件尚未同步，上述新类型的本机调试镜像放在忽略目录 `app/.local-debug/engine-api/`，不修改 D 的源码或契约。
- **演示边界**：`FixtureEngineApi` 只对仓库的示例 Fixture（二手相机场景，产品不限品类）做内存反馈/演示会话；真实材料上传和读屏必须等 D/C 接入，Demo 明确回 `E_NOT_CONNECTED`，不伪造上传任务或授权。正式工程整合时必须使用 D 的最新 `engine/api/EngineApi.kt`。
- **设计及交互说明**：见 [docs/INS_EDITORIAL_V1.md](docs/INS_EDITORIAL_V1.md)。
- **交付完整度核查**：见 [docs/A_FRONTEND_COMPLETENESS.md](docs/A_FRONTEND_COMPLETENESS.md)；页面原型已能演示，但正式 D/C 对接、读屏、真实提交和任务进度尚未端到端验收。

## 上一版 UI（v0.5 页面流程调整 · 沿用 v0.4 Liquid Glass Dock）

- **决策优先**：首屏先显示 D 返回的第一条确认点与可复制问法（未提供可选 suggestion 时只开放详情，不在 A 补写）；后续清单维持原顺序，超过 10 条默认总计显示前三条。空态、错误态、加载态分开；支持主动刷新摘要。
- **材料输入**：按选图、剪贴板文字、系统分享三条入口重排；显式展示当前会话，只有正式 submitMaterials 返回任务号才提示“已受理”，不误称分析完成。
- **读取页面只有一个开关**：不设「读屏 / 截图」二选一，默认走读屏（`A11Y_TREE`，带页面结构，能回到原文那一句）；监听中读不到结构时，页底给一条兜底链「读不到结构？截一张图导入」，走 OCR（`IMAGE`，只有文字）。**来源不在入口处选，在结果上标**：预览区写「来源：读屏抓取 · 页面结构」/「来源：截图识别 · OCR 文字」，材料清单按 `读屏抓取 · 页面结构 / 文字 · 粘贴或输入 / 截图 · 图片 · OCR 文字` 分组，材料详情走 `sourceLabel(kind)`。
- **截图兜底是一个独立按钮「截图自动读取」**：点了之后连拍的截图先攒着（「已收到 N 张截图」），回到软件点「提交这 N 张截图」才一次性入库并核对，不再收一张就自动提交（`ManualCapture.shots` / `submitShots()`）。
- **自动读取是单独的开关（默认关）**：打开后切到目标应用（Chrome / 京东 / 淘宝 / 闲鱼 / 微信，见 `app/src/main/kotlin/com/emptor/app/entry/AutoReadPrefs.kt`）会自动开始读并核对，关掉随即停止；状态存 `emptor_auto_read`，与「开始监听」互不干扰。切到「材料」页固定先落在「添加」子页。
- **会话与详情**：会话开关按文档只做待接入入口，演示 Fixture 另列；详情先展示建议问法和最多三条原文依据，再呈现本地反馈操作。反馈动作只使用文档枚举。
- **Dock 不变**：保留原有 BottomDock/LiquidGlass 文件、背景采样与动画，不改视觉 Token；只重排 Dock 内部各页面内容。

## 原有 UI 规范（v0.4 · 纸墨与松绿 ＋ Liquid Glass Dock）

- **页面纯白 `#FFFFFF`**（v0.4.3 用户指定），暖墨色主文字，卡片层次由描边与投影承担；深松绿 `#20503F` 为主色，Hero／话术／引用／主入口统一用松绿渐变卡，白卡＋柔和投影分组。severity 与 risk 各有固定展示色（陶土／琥珀／石板蓝／梅紫），**颜色只是枚举的展示映射**，数值、顺序、文案全部来自 D。所有视觉 Token 在 `ui/theme/EmptorTheme.kt`，UI 规范详见 [docs/UI_STYLE_V1.md](docs/UI_STYLE_V1.md)。
- **降噪**：撤下 `POINT / 01`、`CURRENT SESSION`、`MATERIALS / 02`、`SOURCE 0n` 等英文装饰标签与多数分隔线，改为中文小徽章＋彩色圆点；每屏只保留一条必要脚注。
- **底部三栏 Dock 常驻**：`决策 / 材料 / 会话`，从详情和原文高亮页也可直接切换。Dock 与玻璃材质在 `ui/navigation/BottomDock.kt`、`ui/navigation/LiquidGlass.kt`；**真·背景模糊的液态玻璃**——内容树把 Dock 身后那一屏真实像素录进 `GraphicsLayer`，Dock 把该切片对齐后挂 `RenderEffect` 高斯模糊，再叠磨砂罩色、玻璃边缘与**选中项的纯白圆角矩形按钮**（松绿图标文字 + 浅描边 + 独立投影）；页面滚动、切页时透过去的画面会跟着真实变化（API 31+，低版本退化为纯磨砂罩色）。支持**点击弹性切换、左右拖动跟手并就近吸附、触下轻压缩回弹**；外壳 58dp 圆角矩形。它是自研 Compose 近似，不引第三方库、不使用 Apple 素材，也不声称是 Apple 原生折射材质。
- **性能优化**：Mac Pixel 7 模拟器已切换为 Apple M4 Pro 硬件 GPU，并由 4 核/2GB 调到 **6 核/4GB**；GPU/CPU/RAM 配置已持久化，保持原生 1080×2400 清晰度。以后可用 `bash app/scripts/start-fast-avd.sh` 启动。图片采用后台降采样＋16MB 缓存，列表保留滚动状态，D 的材料提交在 IO 线程。测量条件和帧数据记录在 [`docs/UI_STYLE_V1.md`](docs/UI_STYLE_V1.md)。
- **决策**：确认数量、待确认清单、可复制问法、详情与原文定位；**材料**：选图、粘贴与系统分享；**会话**：演示会话、读屏和新建会话入口预留。
- `LOADING/EMPTY/ERROR/READY` 仍是唯一的业务数据显示状态；`MainTab` 仅为纯前端导航，不是新协议枚举。
- Pixel 7 / Android 15 已实测 Dock 常驻、三栏切换、详情/原文、Fixture 空态和错误态。正式 D/C 未连接的控制位禁用，不制造假结果。

**A 只读 D 的判断，不改结论。** 用户动作通过 `recordAction` 回给 D；材料通过 `submitMaterials` 交 D 入库。会话与读屏仅使用 `createSession` / `setScreenRead`，不直接读数据库、不启动推理或编造业务状态。

## 页面

| 页面 | 数据 | 要点 |
|---|---|---|
| 决策首页 | `getSessionSummary(sessionId)` | 仅显示 D 给出的待确认顺序；`hasMore=true` 只显示返回的前三条，不虚构后续 |
| 确认点详情与动作 | `getPointDetail(pointId)`、`recordAction(pointId, action)` | 可复制问法、最多三条出处，用户动作后同步刷新摘要 |
| 原文定位与材料预览 | `getAnchorImage(materialId, box?)` | 有图时百分比高亮；TEXT 以 quote 文字定位；材料预览传 `box=null` |
| 材料墙 | `getMaterials(sessionId)` | 显示当前会话材料、类型与**来源标签**（读屏抓取 / 文字 / 截图·OCR），点开有图材料可看完整截图 |
| 送料与进度 | `submitMaterials(sessionId, items)`、`getJobStatus(jobId)` | 图片 URI、分享或纯文本 SubmitItem；受理后轮询 QUEUED/RUNNING/DONE/FAILED |
| 会话与读屏 | `createSession(title)`、`setScreenRead(sessionId, enabled)` | 会话由 D 生成；读屏默认关，无 C 服务时返回可见错误 |

## 四个状态，不许自创第五个

`LOADING`（读盘中）/ `EMPTY`（没有待确认，给结论不空白）/ `ERROR`（给重试与「材料还在」的说明）/ `READY`。

- 校验后一条不剩也要给结论：「本次未发现需要确认的问题」＋ 可回看材料。
- 不用骨架屏冒充内容；空态与错误态文案分开写。

## 目录

```text
app/src/main/kotlin/com/emptor/app/
  MainActivity.kt        Compose 宿主
  ShareReceiverActivity.kt   系统分享入口
  ui/    DecisionApp.kt  AppScopeViewModel.kt  UiState.kt
         decision/ DecisionViewModel.kt  DecisionRoute.kt  HomeScreen.kt
                   PointDetailScreen.kt  EvidenceScreen.kt  DecisionPreviewItems.kt
         materials/ MaterialsViewModel.kt  MaterialsRoute.kt  MaterialInputSection.kt
                    MaterialPreviewScreen.kt  MaterialsPreviewItems.kt
         session/ SessionViewModel.kt  SessionRoute.kt  SessionControls.kt  SessionPreviewItems.kt
         design/ DesignPreviewScreen.kt  CatalogItems.kt  DesignRoute.kt
         navigation/ AppNavigator.kt  BottomDock.kt  LiquidGlass.kt
         components/ OriginalImageState.kt  BackRow.kt  ClarityComponents.kt
         PullToRevealLogo.kt
  domain/ ActiveSession.kt  FeatureEvents.kt
  entry/ EntryPoint.kt  TemporaryTextMaterial.kt
  fixture/ AwaitingEngineApi.kt  FixtureEngineApi.kt (仅测试)
```

界面用 Jetpack Compose，`minSdk 29`；列表用 `LazyColumn`。D 已把正式四模块 Gradle 根工程建好（`:app` 的 `build.gradle.kts`、Manifest、`MainActivity` / `ShareReceiverActivity`），见 `docs/plan/工程初始化.md`；A 另有 `app/.local-debug/` 的本机私有调试构建（Git 忽略），脚本见 [docs/README.md](docs/README.md)。本机没有 Android SDK，装机验收在 A 的机器上跑（§8 第 1–3 条归 A）。

## 已完成的 A 本地功能骨架

1. 已用官方示例 Fixture（二手相机场景，3 条确认点）实现首页、详情和原图高亮；错误态/空态在 A 的 Fixture 中可切换。
2. 选图、系统分享、粘贴和直接输入文字均转换为 v0.4 `SubmitItem`；D 未接入时报错，不伪造 jobId。
3. 新建演示会话通过 FixtureEngineApi 的 `createSession` 返回 ID；读屏通过正式 `setScreenRead` 请求，未接 C 时明确报错。材料墙来自 `getMaterials`，确认点动作通过 `recordAction` 更新 Fixture 内存状态。
4. 包名 `com.emptor.app`，旧原型接口模型没有迁移为另一套正式接口。

## 验收

- 拿 fixture 的三条确认点，首屏 3 秒内能说清「一共几件事、先问哪件」。
- 点任一条，能看到结论、出处、以及一句能直接复制发出去的话。
- 点出处，高亮框落在原文那一行上（允许 1–2 像素误差，不允许框错段）。
- 断网、空会话、校验全丢三种情况都有像样的界面。

## 不做

- 不读数据库、不调模型、不自己算风险分。
- 不改 `ConfirmPoint` 任何字段；觉得缺字段，提给 D 改接口④。
- 不把「证据包」放到首屏当卖点——它是后台能力。

## 依赖谁

| 依赖 | 谁给 | 什么时候 |
|---|---|---|
| 九个函数与状态枚举 | D（GitHub main `engine/api/EngineApi.kt`） | v0.4 已定义；本地调试用忽略目录编译镜像 |
| 高亮底图 | D（`getAnchorImage`）/ fixture | 已有占位图 |
| 送料后的落盘 | D（自己实现，不调 C 的类） | 第一周内 |
