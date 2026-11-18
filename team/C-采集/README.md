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
