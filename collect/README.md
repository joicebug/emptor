# collect · C 的工作区

把屏幕变成字节：读屏、截图、剪贴板，落成一份 CaptureBundle。**不做字段解析，不判页面类型，不去重**——那些是 D 的事。

## 三个来源

| 来源 | 技术 | 触发 |
|---|---|---|
| 用户分享 | `Intent.ACTION_SEND`（Share Target） | `USER_SHARE` |
| 用户截图 | `ContentObserver` 监听 `MediaStore.Images`，判 `OWNER_PACKAGE_NAME == com.android.systemui` 且路径含 `Screenshots` | `USER_CAPTURE` |
| 用户粘贴 | `ClipboardManager` 监听 | `USER_PASTE` |
| 读屏 | `AccessibilityService` 事件 → 节点树 | `AUTO_OBSERVE` |
| 自动截屏 | `takeScreenshot()`（API 30+） | `AUTO_CAPTURE` |

读屏是**独立开关**：默认关闭，用户点「开启读屏」才启动；关掉后会话仍在；新会话不继承。无操作 10 分钟只关读屏，不结束会话。

## 一份 CaptureBundle

一条材料 = 一个 `.json`（节点树）＋ 一个 `.png`（截图），或一个 `.txt`。元数据随文件走，字段见 `contracts/schemas/capture_bundle.schema.json`。

- 节点树白名单 7 字段：`cls` / `vid` / `text` / `desc` / `box` / `click` / `children`；节点上限 5000、深度上限 60，超限写 `truncated: true`（`E_TRUNCATED`）。
- 图片原字节写盘，不解码、不转码、不重压缩（HEIC / WEBP 也一样）。
- 粘贴文本落成 `.txt`，不留在库里。
- 单文件 > 20 MB 拒绝（`E_TOO_LARGE`）。
- 拿不到 `session_id` 就报 `E_SESSION_MISSING`，**不许自己新建会话**（会话归 D）。
- A 的选图 / 粘贴由 **D** 自己落盘（接口④的 `submitMaterials`），**不走 C 的 `CaptureBundleWriter`**；两边共用同一套目录、命名与 8 个必填字段，格式由 `capture_bundle.schema.json` 约束（2026-11-12 起 `:engine` 不依赖 `:collect`，见 `待决问题.md` P11）。

## 脱敏在采集之后、上传之前

C 提供正则与遮盖能力（手机号、身份证、银行卡、姓名、地址），打码是**遮盖不是裁剪**，原图坐标不变。分级按页面类型：L1 商品页 / L2 聊天 / L3 付款凭证；判不了一律按 L3。

## 目录

```text
collect/src/main/kotlin/com/emptor/collect/
  service/ ScreenCaptureService.kt   无障碍服务与读屏开关
  capture/ CaptureBundleWriter.kt    落盘、命名、元数据
```

## 首日任务（半天）

1. 照 `capture_bundle.schema.json` 写 `CaptureBundleWriter`：给一个 URI / 一段文本，产出 `<material_id>.json` + `.png` / `.txt` 与元数据。
2. 用手工构造的假节点树（10 个节点即可）跑通写盘，用 `python tools\check_contracts.py` 的同一套字段自检。
3. 分享入口先接 `ACTION_SEND`，这条最稳、零权限。
4. 读屏开关先只做状态位（开 / 关），事件采集第二周再补。

## 验收

- 从闲鱼分享一张聊天截图进来，`materials/<session_id>/` 下出现 `.json` + `.png`，元数据 8 个必填字段齐全。
- 关掉读屏后不再产生任何 `AUTO_OBSERVE` 材料；重新打开能继续。
- 20 MB 文件被拒且提示清楚；`content://` 在进程重启后仍能读（因为字节已复制）。

## 不做

- 不解析字段、不判页面类型、不去重、不算哈希（D 算）。
- 不做后台常驻、不做无提示采集、不做开机自启。
- 不依赖 D 的运行时：只按 schema 写文件。