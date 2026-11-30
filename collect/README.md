# collect · C 的工作区

C 把用户选定或授权采集的商品页面、沟通原文和付款材料交给 D。材料保留来源应用、采集时刻和原文位置，可以来自任意品类。D 负责入库、哈希、去重、生成 View 和核对引用。给 A 的原文引用用 `material_id + box + quote`。

## CaptureBundle 交接

`CaptureBundleWriter` 按 `contracts/schemas/capture_bundle.schema.json` 生成接口①。C 和 D 使用同一个 App 私有根目录。`CaptureBundle.file` 可交给 D 的 `ingest(bundleFile)`。

- 目录为 `materials/<session_id>/`。C 用独立的 `cap_…` 文件名暂存，D 入库时分配 `material_id`。
- 元数据文件后缀为 `.bundle.json`，在原始文件写完后发布。`raw_path` 和 `screenshot_path` 相对私有根。
- `writeImage` 在有 URI 读取授权时复制图片原字节，`writeText` 写 UTF-8 原文。`writeTree` 写节点树，可附上与节点坐标对应的 PNG。
- 节点保留 `cls`、`vid`、`text`、`desc`、`box`、`click`、`children`。`box` 是相对原始画面的百分比坐标。最多保留 5000 个节点（含根），深度 0 至 60。Android 读取时，根计一次预算，无论是否可读，子节点查询也各计一次。超限时树和元数据都写 `truncated: true`，调用端可提示 `E_TRUNCATED`。
- 逐文件限制 20 MiB。超限报 `E_TOO_LARGE`。缺少有效的 D 会话 ID 时，写盘前报 `E_SESSION_MISSING`。
- 宿主在启动时、开始写盘前调用 `cleanInterruptedWrites()`。该方法清理 `.pending-*` 和未发布 `.bundle.json` 的 C 侧载荷，已发布的材料照常保留。
- `writeText` 接收用户粘贴和分享。自动读屏原文通过 `writeTree` 交接，节点结构与坐标随原文保留。

| 触发 | 接入点 |
|---|---|
| `USER_SHARE` | `writeImage` 或 `writeText` 可接收已授权的单份材料。正式 App 的系统分享继续走 A 的 `ACTION_SEND` → D 的 `submitMaterials`。 |
| `USER_PASTE` | `writeText` 接收用户主动提供的原文。正式 App 的粘贴入口由 A 送 D。 |
| `USER_CAPTURE` | 手动保存的读屏树和截图；试用版也可在用户开启 MediaStore 监听后接收下一张系统截图。 |
| `AUTO_OBSERVE` | 自动读屏的节点树，由自动采集宿主显式传入。 |
| `AUTO_CAPTURE` | 契约保留值，MVP 不产生此类材料（P8）。 |

## 读屏开关

正式 App 加入 `implementation(project(":collect"))` 后，由库清单提供 `CaptureService`、`StopReceiver` 和所需权限。宿主的 `Application` 实现 `CaptureServiceHost`，通过它接收连接、停止、手动预览和自动帧。自动帧来自所选平台，写盘前应检查回调的 `stillActive()`。

宿主用 `ScreenCaptureService.onSessionChanged` 同步 D 的会话，再调用 `start` 或 `stop` 控制写入。关闭、切换会话或重开读屏后，旧回调的 `ReadWindow` 失效。无操作 10 分钟关闭读屏，会话仍可接收主动提交的材料。可用 C 侧[采集试用版](preview/README.md)验证系统读屏。

### 正式 App 联调

1. A 根据 `CaptureServiceHost.captureService` 判断服务是否已连接。未连接时引导用户开启无障碍；已连接但 `canNotify()` 返回 `false` 时，引导用户开启采集通知。用 `CaptureService.isReading` 显示实际读屏状态，并在 `onCaptureStopped`、服务断开和页面恢复时刷新。
2. A 用 D 返回的当前会话 ID 建立 `ReadWindow`。切换会话时停止旧读屏并同步新的会话 ID；用户再次开启后才接受新材料。自动帧在写盘的工作线程上先检查 `stillActive()`，再交给 `onTreeCaptured`，由其核对当前 `ReadWindow`。
3. 宿主的 `CaptureBundleWriter` 和 D 使用同一个私有根，当前为 `filesDir/engine`。验收时分别在两个会话采一帧，刷新各自的 `getMaterials`，确认各有一份 `A11Y_TREE` 且互不串入；关闭后或切换前排队的旧帧应被丢弃。

## 协作边界

- A 的选图、分享和粘贴走 `submitMaterials`，由 D 自行落盘。C 和 D 使用同一目录、命名和八个必填字段，依赖方向见[待决问题 P11](../docs/plan/待决问题.md)。
- C 交付原始材料。字段解析、页面类型判定、入库去重和材料指纹由 D 负责。试用版的相邻帧指纹只用于减少本机重复写盘，独立于接口①的 `sha256`。
- 读屏由系统权限和用户的采集开关控制，采集时显示通知，离开目标或锁屏时自动采集停止。C 禁止开机自启、后台保活和无提示采集。试用版已接 MediaStore 监听，程序自动截屏仍按 P8 排期。

### P23 交接确认（2026-11-18）

- `page_kind` 采用 P23 的选项 b，由 D 在入库与 View 组装流程中统一判定。C 交付来源应用、材料类型和原始内容，bundle 省略这个可选字段。D 无法可靠判定时沿用缺省处理，模型输出 `OTHER`。
- `masked` 沿用 P12 的方案 2。C 保存原件并写 `masked: 0`，预览遮盖只作用于显示文本。D 生成并核验独立遮盖副本后回填 `masked: 1` 和 `masked_path`。L3 材料出站前的遮盖检查由 D 执行。
- 两项 C 侧口径已确认。D 的页型判定、遮盖副本生成与出站核验仍需接续实现和联调，进度记在[待决问题 P23](../docs/plan/待决问题.md)。

### 多商品分组（2026-11-30，P66）

本轮 C **不动代码**。分组用现有字段：`seq`（同会话采集顺序）、`source_app`、`captured_at` 已足够表达「同 app 连续采集 + 时间相邻」这个强信号。

原计划在 bundle 里加 `page_title`，**已取消**：`AccessibilityTreeReader.read()` 只接收 `AccessibilityNodeInfo`，不取窗口标题，拿不到可靠值；树内标题由 D 生成组名时从 View 取。若阶段 C 再要，先改取值口径与 schema 再通知下游。

## 脱敏与上传

C 的读屏摘要预览会遮盖常见敏感字段，原始材料仍在 App 私有目录按现行 schema 写 `masked: 0`。方案 2 的上传边界见[待决问题 P12](../docs/plan/待决问题.md)。

| 分级 | 例子 | 出站处理 |
|---|---|---|
| L1 | 商品公开信息 | 按公开材料分级规则处理 |
| L2 | 对话 | 按最小所需范围处理 |
| L3 | 付款凭证或分级不明的材料 | D 先生成并核验遮盖副本，未完成时报 `E_MASK_INCOMPLETE` |

D 在调模型前核验文本与图片各自的副本。图片遮盖保留尺寸与坐标。摘要预览的规则只用于界面显示，上传依赖 D 的核验。

## 本地验证

```powershell
.\gradlew.bat :collect:testDebugUnitTest :collect:lintDebug :collect:assembleDebug :collect-preview:assembleDebug
python tools/check_contracts.py
```

单元测试使用假节点树、虚构聊天文本和测试图片验证写盘与采集边界。上一版原型（非本分支）曾在华为 Mate 70 Pro+ 上读到部分淘宝商品详情文本，并验证一次手动停止。当前版本的真机联调需另行验证。

P45：Chrome 只有一个有内容的 WebView 时，仅保留该子树；已识别的京东价格页过滤 `m_common_tip` 和 `m_common_header`，并去除文本与坐标完全相同的同级叶节点。无 WebView、多个 WebView 或其他应用沿用原树；其他平台的推广内容仍需样本验证。P46：手动和自动读屏分别记录 `USER_CAPTURE` 和 `AUTO_OBSERVE`。P48：试用版应用和无障碍服务标注「调试」，正式版名称不变；演示设备仍需卸载试用版。
