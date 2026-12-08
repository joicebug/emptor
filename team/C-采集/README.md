# C · 采集工作区

> 你负责：把屏幕变成字节。读屏、截图、剪贴板，落成一份格式正确的 CaptureBundle。

## 工作区

- 可写：`collect/`
- 只读：`contracts/`（接口①）、`docs/plan/项目约定.docx` §2 / §3
- 入口文档：`collect/README.md`

## 你交什么

1. **CaptureBundle 文件**：`.json` 节点树 + `.png`，或 `.txt`；元数据 8 个必填字段齐全。A 的选图 / 粘贴由 **D 自己写盘**，不走你这个 writer（`:engine` 不依赖 `:collect`）；两边共用同一套目录、命名与 8 个字段，格式由 `contracts/schemas/capture_bundle.schema.json` 约束。
2. **读屏开关**：用户手动开、手动关；无操作 10 分钟只关读屏，不结束会话。
3. **三个来源**：分享（`ACTION_SEND`）、截图（MediaStore 监听）、粘贴（`ClipboardManager`）。
4. **预览脱敏**使用正则遮盖预览中的常见敏感字段。原件落盘写 `masked: 0`，D 生成并核验独立遮盖副本，图片尺寸与坐标保持一致（P12）。

## P23 交接确认（2026-11-18）

- `page_kind` 采用 D 统一判定的方案。C 交付原始内容、`source_app` 与 `source_kind`，省略可选 `page_kind`。无法可靠判定时由 D 按缺省规则处理，下游输出 `OTHER`。
- `masked` 沿用 P12。C 保存原件并标 0，D 负责独立遮盖副本、`masked_path` 与出站核验。
- C 侧两项确认完成，D 侧实现与联调进度见[待决问题 P23](../../docs/plan/待决问题.md)。

## 首日（半天）

1. 照 `contracts/schemas/capture_bundle.schema.json` 写 `CaptureBundleWriter`：给 URI 或文本，产出文件 + 元数据。
2. 用 10 个节点的假树跑通写盘，字段与 fixture 对齐。
3. 接分享入口（最稳、零权限），先只处理单张图。
4. 读屏开关先做状态位，事件采集放第二周。

## 第一周

- 截图监听：`OWNER_PACKAGE_NAME == com.android.systemui` 且路径含 `Screenshots`。
- 节点树序列化：白名单 7 字段，5000 节点 / 60 层上限，超限写 `truncated`。
- 剪贴板文本落 `.txt`；20 MB 上限与报错。
- 与 D 联调：文件交过去能被 `ingest` 读进来（不算哈希，哈希是 D 的）。

## 验收

- 从闲鱼分享一张聊天截图，`materials/<session_id>/` 下出现 `.json` + `.png`，元数据 8 个必填字段齐全。
- 关掉读屏后不再产生 `AUTO_OBSERVE` 材料；重新打开能继续；新会话不继承开关。
- 20 MB 文件被拒且提示清楚；`content://` 在进程重启后仍可读（因为字节已复制）。
- 同一会话重复分享同一张图：文件照写，去重由 D 的 sha256 判断，C 不做。

## 坑

- **拿不到 `session_id` 就报 `E_SESSION_MISSING`**，不许自己新建会话（会话归 D）。
- `content://` 的授权在进程重启后失效，必须复制字节，不能存 URI。
- HEIC / WEBP 原字节保存，不解码不转码——转码会改变指纹。
- 「部分照片访问」（Android 14）会让自动同步静默失效，检测到就降级为手动分享并提示。
- 自动截屏要 API 30+，本项目 minSdk 29：29 上必须降级手动截图，别写成默认能力。

## 不做

- 不解析字段、不判页面类型、不去重、不算哈希（D 做）。
- 不做后台常驻、不做无提示采集、不做开机自启；进程被杀不自动恢复。
- 不依赖 D 的运行时：只按 schema 写文件。

## 2026-11-21 · 每人都在自己机器上装一个模拟器

队长要求：四个人都照 [`docs/plan/本机模拟器环境_20261121.md`](../../docs/plan/本机模拟器环境_20261121.md) 装一次本地模拟器，
在自己那段上跑一遍（装包 → 冷启 → 点自己那段 → 截一张图）。原因：验收要求「能装、能跑、能截屏、能开无障碍」，
只靠 D 一台机器代跑，出了问题说不清是代码坏了还是环境没配。

- 目标机器：Pixel 6 / Android 15（API 35）/ x86_64，AVD 名建议统一叫 `emptor35`。
- 启动参数别加 `-no-window`（那样没有窗口，会误以为黑屏）；`-gpu` 用 `host`，别用 `swiftshader_indirect`（这台机器会卡死）。
- 耗时参考：装 SDK 组件 ≈ 1.5 GB、建 AVD 1 分钟、首次冷启 30–60 秒。

同时有一件待接的活，见 [`docs/plan/待决问题.md`](../../docs/plan/待决问题.md) **P44**：读屏（`A11Y_TREE`）整条链目前没接通——
无障碍服务开起来、`uiautomator dump` 也读得到文本，但采到的包没有进 engine。A（触发）、C（服务入口与落盘目录）、D（入库扫描）各一段，
谁做完就把 P44 里自己那行的状态改掉。

## 2026-11-30 · 采集页标题（P66 修正：本轮不改）

原计划写包时多带一个 `page_title`，**本轮取消**：`AccessibilityTreeReader.read()` 只接收 `AccessibilityNodeInfo`，不取窗口标题；`CaptureService` 手里有 `windowId`，但没有可读的标题文本。树内标题由 engine 生成组名时从 View 里取。

- C 的代码本轮**不动**；分组用现有的 `seq` / `source_app` / `captured_at` 就够（同 app 连续采集 + 时间相邻是强信号）。
- 若阶段 C 要 `page_title`：先改 `AccessibilityTreeReader` 的取值口径与 `CaptureBundle` schema，再按《项目约定》§9 通知下游；不要现在自行加字段。

## 2026-12-04 · 审查整改里没有你的独立任务，但两条卡在你身上

来源 `模拟器使用问题与改进清单.html`，分工表见 [`docs/plan/审查整改分工_20261204.md`](../../docs/plan/审查整改分工_20261204.md)。23 项里 C 没有独立开发任务，如实写，不硬摊。但两条前置在 C：

- **R01 真实读屏是 A02 的前置**：读屏链路跑不通，A02「文字回看对应页面」只能做壳。采集 → 保存 → 来源回看走完一条，才算解开这条卡点。
- **B02 的单次抓屏**：商品页「抓一张当前页面」要落到该商品组、不能串组；这是 A 做商品内补料时唯一需要 C 配合的一点。
- R03 / R04（加密与损坏 PDF、ARM64 真机、API 29）排在 D 的 B03 之后，由 C 牵头。

## 2026-12-05 · 采集侧要补一个字段

`CaptureBundle` 从 1.2 起 `provenance` 必填：读屏/截图写 `OBSERVED`，分享转发的原文写 `SHARED`。不传时 D 按 `OBSERVED` 兜底，但 1.2 的 bundle 会被 D 拒收（`E_SCHEMA_INVALID`），别等联调才发现。

## 2026-12-08 · 分工 v0.6 对你的口径

[分工 v0.6](../../docs/plan/分工.docx) 把 R01 写成 C 的本阶段第一出口：

- 真机连续读屏，滚动、停留、切页各录一段；**未录完不得写成已验证**；
- **每份读屏材料都落截图**（`screenshot_path`，不只图片材料），否则一次送全量时视觉通道对读屏材料仍不可用；截图是 v0.6 的必送项，C 只落原图、不压缩（不改指纹），发请求前由 D 压到长边 1024；缺图由 D 计数，不得静默丢；
- `CaptureBundle` 1.2 的 `provenance` 仍必填，`collect` 的 writer 要带。
