# app · A 的工作区

> **本机正式开发目录**：`/Users/hans/Desktop/软件创新大赛/emptor/app/`。已从 GitHub 克隆；旧原型的前端功能已经迁入本模块，所有本机开发工具和源码现统一在 `emptor/` 下。迁移与编译说明见 [LOCAL_DEVELOPMENT.md](LOCAL_DEVELOPMENT.md)、[docs/README.md](docs/README.md)。


把判断变成能看懂的东西：首屏「还有 N 件事没确认」、详情页、点开原文高亮，以及用户选图 / 分享 / 粘贴的入口。

## 当前 UI（v0.4 · 纸墨与松绿 ＋ Liquid Glass Dock）

- **页面纯白 `#FFFFFF`**（v0.4.3 用户指定），暖墨色主文字，卡片层次由描边与投影承担；深松绿 `#20503F` 为主色，Hero／话术／引用／主入口统一用松绿渐变卡，白卡＋柔和投影分组。severity 与 risk 各有固定展示色（陶土／琥珀／石板蓝／梅紫），**颜色只是枚举的展示映射**，数值、顺序、文案全部来自 D。所有视觉 Token 在 `ui/theme/EmptorTheme.kt`，UI 规范详见 [docs/UI_STYLE_V1.md](docs/UI_STYLE_V1.md)。
- **降噪**：撤下 `POINT / 01`、`CURRENT SESSION`、`MATERIALS / 02`、`SOURCE 0n` 等英文装饰标签与多数分隔线，改为中文小徽章＋彩色圆点；每屏只保留一条必要脚注。
- **底部三栏 Dock 常驻**：`决策 / 材料 / 会话`，从详情和原文高亮页也可直接切换。Dock 与玻璃材质在 `ui/navigation/BottomDock.kt`、`ui/navigation/LiquidGlass.kt`；**真·背景模糊的液态玻璃**——内容树把 Dock 身后那一屏真实像素录进 `GraphicsLayer`，Dock 把该切片对齐后挂 `RenderEffect` 高斯模糊，再叠磨砂罩色、玻璃边缘与**选中项的纯白圆角矩形按钮**（松绿图标文字 + 浅描边 + 独立投影）；页面滚动、切页时透过去的画面会跟着真实变化（API 31+，低版本退化为纯磨砂罩色）。支持**点击弹性切换、左右拖动跟手并就近吸附、触下轻压缩回弹**；外壳 58dp 圆角矩形。它是自研 Compose 近似，不引第三方库、不使用 Apple 素材，也不声称是 Apple 原生折射材质。
- **性能优化**：Mac Pixel 7 模拟器已切换为 Apple M4 Pro 硬件 GPU，并由 4 核/2GB 调到 **6 核/4GB**；GPU/CPU/RAM 配置已持久化，保持原生 1080×2400 清晰度。以后可用 `bash app/scripts/start-fast-avd.sh` 启动。图片采用后台降采样＋16MB 缓存，列表保留滚动状态，D 的材料提交在 IO 线程。测量条件和帧数据记录在 [`docs/UI_STYLE_V1.md`](docs/UI_STYLE_V1.md)。
- **决策**：确认数量、待确认清单、可复制问法、详情与原文定位；**材料**：选图、粘贴与系统分享；**会话**：演示会话、读屏和新建会话入口预留。
- `LOADING/EMPTY/ERROR/READY` 仍是唯一的业务数据显示状态；`MainTab` 仅为纯前端导航，不是新协议枚举。
- Pixel 7 / Android 15 已实测 Dock 常驻、三栏切换、详情/原文、Fixture 空态和错误态。正式 D/C 未连接的控制位禁用，不制造假结果。

**A 只读 D 的确认点，不改业务结论。** 唯一材料写入入口是 `submitMaterials`；不直接读数据库，不自己触发推理，不创造业务状态。

## 页面

| 页面 | 数据 | 要点 |
|---|---|---|
| 首屏 | `getSessionSummary(sessionId)` | 未确认条数 + 每条一句话 + 可直接发送的问法；> 10 条分组折叠，默认展开前 3 条 |
| 详情 | `getPointDetail(pointId)` | 结论 + 三条以内出处；每条出处可点回原文 |
| 原文高亮 | `getAnchorImage(materialId, box)` | 2 秒内看到高亮框；TEXT 材料没有坐标，按 quote 字符串定位 |
| 送料入口 | `submitMaterials(sessionId, uris)` | 分享 / 选图 / 粘贴三条路径，交给 C 落成 CaptureBundle |

## 四个状态，不许自创第五个

`LOADING`（读盘中）/ `EMPTY`（没有待确认，给结论不空白）/ `ERROR`（给重试与「材料还在」的说明）/ `READY`。

- 校验后一条不剩也要给结论：「本次未发现需要确认的问题」＋ 可回看材料。
- 不用骨架屏冒充内容；空态与错误态文案分开写。

## 目录

```text
app/src/main/kotlin/com/emptor/app/
  MainActivity.kt        Compose 宿主
  ShareReceiverActivity.kt   系统分享入口
  ui/    HomeScreen.kt  PointDetailScreen.kt  HighlightBox.kt
         DecisionApp.kt  DecisionViewModel.kt  SessionControls.kt
         navigation/BottomDock.kt
         theme/EmptorTheme.kt
         components/MonoComponents.kt
  entry/ EntryPoint.kt   MaterialInputSection.kt  TemporaryTextMaterial.kt
  fixture/ FixtureEngineApi.kt    D API 的固定测试实现
```

界面用 Jetpack Compose，`minSdk 29`；列表用 `LazyColumn`。D 负责统一初始化正式四模块 Gradle 根工程；当前 A 已可用 `app/.local-debug/` 的本机私有调试构建（Git 忽略）编译运行，脚本见 [docs/README.md](docs/README.md)。

## 已完成的 A 本地功能骨架

1. 已用官方二手相机 Fixture（3 条确认点）实现首页、详情和原图高亮；错误态/空态在 A 的 Fixture 中可切换。
2. 已实现选图、系统分享、粘贴的 Android 输入入口；提交严格走 `EngineApi.submitMaterials`，D 尚未接入时明确报错，不伪造 jobId。
3. 已预留会话与读屏控制 UI；接口尚无正式命名，按钮禁用，不在 A 自建会话或调用 C 采集。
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
| 四个函数与状态枚举 | D（`engine/api/EngineApi.kt`） | 首日先给内存版 |
| 高亮底图 | D（`getAnchorImage`）/ fixture | 已有占位图 |
| 送料后的落盘 | C + D | 第一周内 |