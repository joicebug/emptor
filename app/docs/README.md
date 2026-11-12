# A · Android 前端开发约定（唯一主线）

**正式项目仓库**：`emptor/`。**正式前端源码**：`emptor/app/src/main/kotlin/com/emptor/app/`。

本目录是 A 自己维护的开发说明。全部跨组契约以仓库根目录 `docs/plan/项目约定.docx` v0.3、`contracts/` 的 schema 为准；`contracts/` 与 `engine/` 只读。

## 核心界面

- `ui/HomeScreen.kt`：首屏“还有 N 件事没确认”、问法复制，保留 D 给出的顺序；大于十项默认只展示前三项并允许展开。
- `ui/PointDetailScreen.kt`：D 的 ConfirmPoint 详情，最多三条出处，复制 `suggestion` 原文。
- `ui/HighlightBox.kt`：`getAnchorImage(materialId, box)` 获得原始图片与百分比框后展示高亮；TEXT `box=null` 当前仅按 `quote` 显示文本位置，最终按 D 对 P1 的裁决调整。
- `entry/`：文件选择、ACTION_SEND、ACTION_SEND_MULTIPLE、粘贴到 UTF-8 暂存文件 URI；**真正落盘、SHA-256、去重和分析全部归 D**。
- `ui/SessionControls.kt`：用户主动新建会话和开启/关闭读屏的 UI 预留。D 尚未冻结两条正式指令，目前按钮保持禁用，不生成 session_id，不启动 C 采集。
- `fixture/FixtureEngineApi.kt`：A 开发期临时实现，**直接实现 D 定义的 `EngineApi`，不更名、不增加函数**；数据来自 `contracts/fixtures/used-camera/` 中三条确认点。图片资产是二进制一致的复制件。

## 唯一接口名称（`engine/api/EngineApi.kt`）

```text
getSessionSummary(sessionId)
getPointDetail(pointId)
getAnchorImage(materialId, box)
submitMaterials(sessionId, uris)
```

`EngineApi` 类型**在 D 的 `engine/`**，A 不在自身目录重新定义一套正式接口。不擅自修改参数名、顺序、类型或 ConfirmPoint 字段。UI 数据状态仅 `LOADING/EMPTY/ERROR/READY`。

**必须和 D 协商但目前未冻结的事项**：新建会话和读屏开关指令；`submitMaterials` 里的 URI/元数据传递方式；任务号处理进度；TEXT 的 `box=null` 与三元锚点的冲突（仓库 P1）；首页 `suggestion` 是否可选（P6）；原始图片共享路径。A 不通过自创后端 API 绕过这些问题。

## 其余队员

- B：`prompts/`，负责规则、提示词、话术和违禁词，A 只展示 D 最终给的 `suggestion`。
- C：`collect/`，负责读屏、自动截图、剪贴板采集、权限与脱敏，A 只实现用户可见的控制与降级提示。
- D：`engine/`、`contracts/`，负责材料存储、模型执行、子串校验、ConfirmPoint 和正式 `EngineApi` 实现。
- A：**仅 `app/`**，包括 Android UI、材料输入入口、原文定位、错误/空态文案、演示素材。

## 本机环境与当前构建状态

D 尚未初始化仓库根目录的 `:app/:collect/:engine/:contracts-kotlin` 四模块 Gradle 项目。为了不越权修改 D 的工作区，目前在 **`app/.local-debug/`（Git 忽略）** 有可运行的 A 临时调试构建：它直接编译 A 的生产源码，并只引用 D 当前已存在的 `EngineApi.kt` 定义。**这不是团队正式构建标准**，D 初始化后应废弃此本地配置。

- JDK17：`emptor/.tooling/jdk17/`，Gradle 8.13：`emptor/.tooling/gradle-8.13/`（两者 Git 忽略）
- 模拟器：`TaskA_Pixel_7_API35`，SDK：`/opt/homebrew/share/android-commandlinetools`
- 从 `emptor` 目录执行：

```bash
source app/scripts/android-env.sh
bash app/scripts/check-env.sh
./.tooling/gradle-8.13/bin/gradle -p app/.local-debug :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
bash app/scripts/install-run-avd.sh
python3 tools/check_contracts.py
```

Android Studio 在 D 初始化正式 Gradle 后直接打开 `emptor/`。目前若要编辑并调试本机临时构建，可打开 `emptor/app/.local-debug/`；它引用的 Kotlin 源码仍然是正式的 `emptor/app/src/main/kotlin/`，**不是第二套应用代码**。

## 视觉风格与当前页面

已根据用户要求建立 [UI_STYLE_V1.md](UI_STYLE_V1.md)：纯白背景、以黑色主组件为核心、黑白描边及灰阶辅助文字；底部 `决策 / 材料 / 会话` 三栏 Dock 常驻。确认点详情/原文高亮是决策的子页面，切换 Dock 后导航状态正常复位。

视觉主题是 A 的实现选择，并非两份 DOCX 强制审美要求。所有正式数据仍走 D 的四个 `EngineApi` 方法，不修改 `contracts/`、`engine/`。
