# collect · C 的工作区

C 把用户选定或授权采集的商品页面、沟通原文和付款材料交给 D。材料保留来源应用、采集时刻和原文位置，可以来自任意品类。D 负责入库、哈希、去重、生成 View 和核对引用。给 A 的原文引用用 `material_id + box + quote`。

## CaptureBundle 交接

`CaptureBundleWriter` 按 `contracts/schemas/capture_bundle.schema.json` 生成接口①。C 和 D 使用同一个 App 私有根目录。`CaptureBundle.file` 可交给 D 的 `ingest(bundleFile)`。

- 目录为 `materials/<session_id>/`。C 用独立的 `cap_…` 文件名暂存，D 入库时分配 `material_id`。
- 元数据文件后缀为 `.bundle.json`，在原始文件写完后发布。`raw_path` 和 `screenshot_path` 相对私有根。
- `writeImage` 在有 URI 读取授权时复制图片原字节，`writeText` 写 UTF-8 原文。`writeTree` 写节点树，可附上与节点坐标对应的 PNG。
- 节点保留 `cls`、`vid`、`text`、`desc`、`box`、`click`、`children`。`box` 是相对原始画面的百分比坐标。根节点深度为 0，最多保留 5000 个节点、深至 60。超限时保留截断结果，树和元数据都写 `truncated: true`，调用端可提示 `E_TRUNCATED`。
- 逐文件限制 20 MiB。超限报 `E_TOO_LARGE`。缺少有效的 D 会话 ID 时，写盘前报 `E_SESSION_MISSING`。
- 原始材料在 App 私有目录保存，按当前 schema 写 `masked: 0`。需要上传的 L3 材料由后续流程确认遮盖副本后再发送。

| 触发 | 接入点 |
|---|---|
| `USER_SHARE` | `writeImage` 或 `writeText` 可接收已授权的单份材料。正式 App 的系统分享继续走 A 的 `ACTION_SEND` → D 的 `submitMaterials`。 |
| `USER_PASTE` | `writeText` 接收用户主动提供的原文。正式 App 的粘贴入口由 A 送 D。 |
| `USER_CAPTURE` | `writeImage` 接收手动截图 URI。 |
| `AUTO_OBSERVE` | `ScreenCaptureService.onTreeCaptured` 接收节点树。 |
| `AUTO_CAPTURE` | `writeImage` 接收用户单独授权的截屏结果。 |

## 读屏开关

宿主用 `onSessionChanged` 同步 D 的会话，再响应用户操作调用 `start` 或 `stop`。读屏默认关闭。关闭、切换会话或重开读屏后，旧回调的 `ReadWindow` 失效。D 判定 10 分钟无操作时关闭读屏，会话仍可接收主动提交的材料。

Android 节点读取可通过 C 侧[采集试用版](preview/README.md)验证。试用版支持经用户开启的自动采集，按已选 App 和匹配名称的微信小程序保存本地原文，也支持手动预览、保存和导入材料。自动截屏、MediaStore 监听和上传前遮盖有待接入正式流程。

## 本地验证

```powershell
.\gradlew.bat :collect:testDebugUnitTest :collect:lintDebug :collect:assembleDebug
python tools/check_contracts.py
```

单元测试使用十节点假树、虚构聊天文本和测试图片，验证字节保留、截断、元数据和读屏开关。旧版 Demo 在华为 Mate 70 Pro+ 上读到了部分淘宝商品详情文本，手动停止通过一次。接入系统事件后，在同一会话分别使用分享图片、主动粘贴和授权读屏，核对 D 读入的来源、时间和原文。关闭读屏后继续补材料，再新建会话核对读屏初始状态。
