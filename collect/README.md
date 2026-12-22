# collect · C 的工作区

省赛从[采集与识别评测](evaluation/README.md)开始，内含 T1 的真实采集包、T1—T5 合成原文、设备结果和复现步骤。[四人任务书](../docs/plan/四人开发任务书.md)规定 C1、C2 的分工。文中的 P 编号仅用于追溯技术决定。

C 把用户选定或授权采集的商品页面、沟通原文和付款材料交给 D。材料保留来源应用、采集时刻和原文位置，可以来自任意品类。D 负责入库、哈希、去重、生成 View 和核对引用。给 A 的原文引用用 `material_id + box + quote`。

## CaptureBundle 交接

`CaptureBundleWriter` 按 `contracts/schemas/capture_bundle.schema.json` 生成接口①。C 和 D 使用同一个 App 私有根目录。`CaptureBundle.file` 可交给 D 的 `ingest(bundleFile)`。

- 目录为 `materials/<session_id>/`。新包使用 `cap_<UUIDv7>`，将采集毫秒放在文件名前部。D 按文件名扫描同一批新包时可保留先后关系，同毫秒不承诺顺序。历史文件名不改，`seq` 和 `material_id` 仍由 D 分配。
- 元数据文件后缀为 `.bundle.json`，在原始文件写完后发布。`raw_path` 和 `screenshot_path` 相对私有根。
- 新写入的包使用 CaptureBundle 1.2 并携带 `provenance`。采集试用版粘贴文字时可选择“我的说明”（`USER_NOTE`，默认）或“复制的原文”（`SHARED`）。系统分享固定为 `SHARED`，读屏和截图固定为 `OBSERVED`。CaptureBundle 1.0 / 1.1 的读取兼容由 D 负责。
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

无障碍服务在宿主进程仍存活时重建，可以恢复当前读屏。宿主在内存中保留 `CaptureServiceHost.desiredRead`（`DesiredRead(sessionId, target, automatic)`），服务在 `begin()` 成功时回调 `onReadStarted`、真正停止时回调 `onReadCleared`。`CaptureServiceHost.onCaptureStopped(reason, recover)` 的 `recover = true` 表示等待服务重连。宿主在 `start()` 里先登记 `desiredRead`，再等服务的 2.5 秒握手。正式 App 当前等待重连 15 秒。宿主进程退出会清除内存中的读屏意图，用户再次进入会话后需手动开启。

2026-12-01 起，自动采集还要求宿主提供 `CaptureServiceHost.captureSessionId`，返回 D 的当前会话 ID；缺省为 `null`，不允许自动读屏。绑定会话、调整设置后调用 `refreshOptions()`。自动模式可以从空闲状态启动，但不能抢占手动读屏。切换会话应先停采集并关闭当前会话的自动开关；`onAutomaticCapturePaused()` 应关闭该开关，不能只保留空实现。旧宿主仍可使用手动读屏，需由 A 接续绑定此属性和暂停回调才能启用自动采集。

宿主用 `ScreenCaptureService.onSessionChanged` 同步 D 的会话，再调用 `start` 或 `stop` 控制写入。关闭、切换会话或重开读屏后，旧回调的 `ReadWindow` 失效。无操作 10 分钟关闭读屏，会话仍可接收主动提交的材料。可用 C 侧[采集试用版](preview/README.md)验证系统读屏。

正式 App 手动监听比较相邻完整节点树。前几行相同、下方选档改变也能追加页。只有图片变化、节点树完全相同时可能不会追加。写盘按毫秒级 `capturedAt` 去重。掉线恢复验收应分别检查掉线前已写盘的材料和重连后新浏览的页面。

### 正式 App 联调

1. A 根据 `CaptureServiceHost.captureService` 判断服务是否已连接。未连接时引导用户开启无障碍；已连接但 `canNotify()` 返回 `false` 时，引导用户开启采集通知。用 `CaptureService.isReading` 显示实际读屏状态，并在 `onCaptureStopped`、服务断开和页面恢复时刷新；`recover = true` 属于「正在恢复」，不要当失败处理。
2. A 用 D 返回的当前会话 ID 建立 `ReadWindow`。切换会话时停止旧读屏并同步新的会话 ID；用户再次开启后才接受新材料。自动帧在写盘的工作线程上先检查 `stillActive()`，再交给 `onTreeCaptured`，由其核对当前 `ReadWindow`。
3. 宿主的 `CaptureBundleWriter` 和 D 使用同一个私有根，当前为 `filesDir/engine`。验收时分别在两个会话采一帧，刷新各自的 `getMaterials`，确认各有一份 `A11Y_TREE` 且互不串入；关闭后或切换前排队的旧帧应被丢弃。

## 协作边界

- A 的选图、分享和粘贴走 `submitMaterials`，由 D 自行落盘。C 和 D 使用同一目录、命名和 CaptureBundle 契约，依赖方向见[待决问题 P11](../docs/plan/待决问题.md)。
- C 交付原始材料。字段解析、页面类型判定、入库去重和材料指纹由 D 负责。试用版的相邻帧指纹只用于减少本机重复写盘，独立于接口①的 `sha256`。
- 读屏由系统权限和用户的采集开关控制，采集时显示通知，离开目标或锁屏时自动采集停止。C 禁止开机自启、后台保活和无提示采集。试用版已接 MediaStore 监听，程序自动截屏仍按 P8 排期。

### P23 交接确认（2026-11-18）

- `page_kind` 采用 P23 的选项 b，由 D 在入库与 View 组装流程中统一判定。C 交付来源应用、材料类型和原始内容，bundle 省略这个可选字段。D 无法可靠判定时沿用缺省处理，模型输出 `OTHER`。
- `masked` 沿用 P12 的方案 2。C 保存原件并写 `masked: 0`，预览遮盖只作用于显示文本。D 生成并核验独立遮盖副本后回填 `masked: 1` 和 `masked_path`。L3 材料出站前的遮盖检查由 D 执行。
- 两项 C 侧口径已确认。D 的页型判定、遮盖副本生成与出站核验仍需接续实现和联调，进度记在[待决问题 P23](../docs/plan/待决问题.md)。

### 多商品分组（2026-11-30，P66）

P66 不要求 C 新增分组字段。分组用现有字段：D 入库分配的 `seq`（同会话采集顺序）、`source_app`、`captured_at` 已足够表达「同 app 连续采集 + 时间相邻」这个强信号。2026-12-01 的采集修复和单次抓屏是用户另外授权的 C 侧更新。

原计划在 bundle 里加 `page_title`，**已取消**：`AccessibilityTreeReader.read()` 只接收 `AccessibilityNodeInfo`，不取窗口标题，拿不到可靠值；树内标题由 D 生成组名时从 View 取。若阶段 C 再要，先改取值口径与 schema 再通知下游。

### 单次抓屏交接给 A（2026-12-01）

`CaptureService.captureOnce(sourceApp, stillActive)` 在 Android 11 / API 30 及以上调用系统抓屏，一次返回 `CapturedScreen(sourceApp, capturedAt, pngBytes)`。API 34 起截取目标窗口，较早系统截取默认屏幕。单次请求独立于持续监听。目标外部应用必须在前台。商品页先取定交易与商品组，用户切到目标应用后从通知确认抓取。

抓屏期间显示独立通知，可取消；成功或失败后通知撤销。锁屏、通知权限不足、目标窗口变化、请求过期、服务断开或 15 秒超时均不交付图片。Android 10 / API 29 和系统拒绝抓屏的页面提示使用系统截图后导入，不生成 `AUTO_CAPTURE`。

C 的写盘门禁独立管理单次请求，调用顺序如下（`gate` 与 D 共用 `filesDir/engine`）：

```kotlin
gate.onSessionChanged(sessionId) // D 提供的当前会话；切换时也必须同步
val request = gate.beginSingleCapture(sessionId)
try {
    val screenshot = service.captureOnce(targetPackage) { gate.isSingleCaptureActive(request) }
    val bundle = withContext(Dispatchers.IO) { gate.saveSingleCapture(request, screenshot) }
    // 非空 bundle 已发布，后续沿用 D 的待入库扫描；C 不调用 D。
} finally {
    gate.cancelSingleCapture(request)
}
```

停止、切换会话、取消或被新请求替代后，旧请求不能写盘。同一请求最多发布一份，持续读屏的 `ReadWindow` 继续有效。

- 手动单次抓屏为 `IMAGE / USER_CAPTURE / OBSERVED`，PNG 字节直接写盘，`masked: 0`。
- 手动保存的读屏树为 `A11Y_TREE / USER_CAPTURE / OBSERVED`，自动读屏为 `A11Y_TREE / AUTO_OBSERVE / OBSERVED`。自动读屏的调用方显式传入 `AUTO_OBSERVE`。

商品定向入库使用引擎私有根下的 `product-capture` 暂存目录。A 把同一个会话、商品组和 C 交付的包名传给 D 的 `saveProductCapture`。D 一次写入材料和手动归属。同组重复返回已有材料，已在其他组或未归类的重复材料保留原归属。

业务入口仍由 A 接入：持续监听只放会话详情，商品级只调用单次抓屏；商品归属由 A/D 现有接口处理，C 不猜商品、不写组名。C 调试壳不会因切换平台自行新建会话，也不会在重启后恢复上次自动开关。

### P84 · 读屏原图随包交接

手动和自动读屏使用同一采样流程。稳定页面的节点树与 PNG 使用同一窗口坐标系，作为一份 `A11Y_TREE` 材料发布。包内通过 `screenshot_path` 指向 PNG。C 保存原始像素尺寸，长边 1024 的出站缩放由 D 负责。

Android 14 及以上取当前目标窗口的原图，优先使用窗口内节点坐标。窗口与屏幕同尺寸、仅沿一轴平移且过半可见时，允许使用该活动窗口的独立截图。请求前后仍需验证窗口、焦点、几何范围、页面和会话。Android 11 至 13 只在目标窗口完全位于屏内、处于前台且未被交互窗口覆盖时裁取整屏图，节点和原图使用相同的裁剪范围。无法保证图文一致时保留文字。

连续读屏按事件安排下一次采样，同时只保留一个待执行时间。普通内容刷新沿用手动 1.5 秒、自动 2.5 秒的最小间隔。切窗后等 410 毫秒让界面稳定，同一批窗口事件最多等 520 毫秒。点击后等 300 毫秒，滚动停止后等 230 毫秒。持续滚动时按手动或自动间隔定期采样。相邻采样至少间隔 550 毫秒。以上时间是调度目标，系统事件投递、正在进行的读树和图片编码会增加实际等待时间。应用内部切换商品若只触发内容变化，仍走普通刷新路径。

Android 11 及以上若截图窗口尚未就绪，先等 150 毫秒，再视需要等 200 毫秒。仍取不到窗口时交付可读树。有窗口但截图失败时只对可重试错误补采一次。Android 10 和受保护窗口保留可读树。停止读屏时清除待采样任务，旧结果仍须通过会话和窗口检查。控件没有内容描述时可保留系统提供的状态原文，不根据选中标志补写商品条件。

联调时可用 `adb logcat -s EmptorCap EmptorSample EmptorReadPage`。服务生命周期日志记录系统是否启用该组件、实际读屏状态和宿主的读屏意图。采样日志记录页面版本、是否仍为当前页、是否读到树、截图窗口和结果。写入日志按材料时间记录截图状态。采样数、去重后页数、最终材料数和模型请求量需要分别统计。

C 验收可用 `adb logcat -d -s EmptorReadPage:I` 按写盘材料统计 `available`、`missing`、`failed`，通过 `captured_at` 与本轮包清单核对。缺图和失败带原因。该诊断留在本机，CaptureBundle 1.2 继续使用 `screenshot_path` 表示有图，D 可据此统计缺图。

### 购前须知联调（2026-12-13，分工 v0.7）

C 继续通过 CaptureBundle 1.2 交付用户采集的商品材料。商品页上可读的标题、型号和参数随节点树保存。读屏材料标为 `OBSERVED`，可抓屏时随包带上与节点位置对应的同页 PNG。单次抓屏也标为 `OBSERVED`，交付原图。

联调时可选一个同时展示型号和参数的商品页，核对包中的可读文字、来源应用、采集时间以及截图对应关系。对只能在图片里看到的参数，核对原图是否完整保留。参数的提取、材料原话的回查和公开网页来源核验由 D 执行。A 通过 `setUseCase` 向 D 提交用户填写的用途。

当前任务见[C 组说明](../team/C-采集/README.md)，新增省赛数据由 A 经 D 的 [EngineApi](../docs/plan/省赛D接口交接_20261222.md) 写入。C 不向采集包添加归组、偏好、已购或履约判断。

## 脱敏与上传

C 的读屏摘要预览会遮盖常见敏感字段，原始材料在 App 私有目录按现行 schema 写 `masked: 0`。当前调试基线的 `ProductionEngine` 仍开启 `TEST_PERIOD_UNMASKED`，联调只用合成材料。下表为真实试用前应核验的保护要求。

| 分级 | 例子 | 出站处理 |
|---|---|---|
| L1 | 商品公开信息 | 按公开材料分级规则处理 |
| L2 | 对话 | 按最小所需范围处理 |
| L3 | 付款凭证或分级不明的材料 | D 先生成并核验遮盖副本，未完成时报 `E_MASK_INCOMPLETE` |

真实试用前 A、D 需核验文本与图片副本、日志及异常路径。图片遮盖需保留尺寸与坐标。摘要预览只作用于界面。

## 本地验证

```powershell
.\gradlew.bat :collect:testDebugUnitTest :collect:lintDebug :collect:assembleDebug :collect-preview:assembleDebug
python -X utf8 tools/check_contracts.py
python -X utf8 -m unittest discover -s collect/evaluation -v
```

单元测试覆盖单次请求不重复发布、取消或切换会话后拒收、时间排序、截窗范围和来源标记。模拟器操作、实测数据及待验证范围见[本轮记录](evaluation/README.md)。真实商城、不同厂商系统和受保护页面仍需在获准设备上复测。

P45：Chrome 只有一个有内容的 WebView 时，仅保留该子树；已识别的京东价格页过滤 `m_common_tip` 和 `m_common_header`，并去除文本与坐标完全相同的同级叶节点。无 WebView、多个 WebView 或其他应用沿用原树；其他平台的推广内容仍需样本验证。P46：手动和自动读屏分别记录 `USER_CAPTURE` 和 `AUTO_OBSERVE`。P48：试用版应用和无障碍服务标注「调试」，正式版名称不变；演示设备仍需卸载试用版。
