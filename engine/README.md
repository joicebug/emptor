# engine · D 的接口层

把字节变成判断：落盘、算哈希、去重、组装 View、调模型、严格子串校验、比对出确认点，最后按 `EngineApi` 给 A 九个函数（全部包在 `EngineResult` 里）。

**只传数据，不传行为。** D 不调 C 的方法，A 不读 D 的文件。

## 一条材料的六步

| 步 | 输入 | 产出 | 关键约束 |
|---|---|---|---|
| 1 ingest | CaptureBundle | `material` 行（`STAGING`） | sha256 8 KB 流式；同会话去重；20 MB 上限 |
| 2 view | 图片 / 文本 / 节点树 | `View` | 三种形态收敛成同一结构，下游只认 View |
| 3 analyze | View | point JSON | 用 B 的 `prompts/extract.md`，JSON Schema 强约束 |
| 4 verify | points | 通过 / 丢弃 | **纯代码**：quote 严格子串、box 合法、措辞合规 |
| 5 compare | points + 抓取正文 | `findings` | 矛盾 / 缺席 / 偏差 / 对不上；结论停在「对不上」 |
| 6 present | findings + 画像 | `ConfirmPoint[]` | 减法；一条结论至少一个锚点 |

## 目录

```text
engine/src/main/kotlin/com/emptor/engine/
  api/       EngineApi.kt          A 侧接口 + ConfirmPoint + EngineResult
             EngineApiImpl.kt      前五个方法接通落盘（d-engine）
  store/     MaterialStore.kt     落盘、sha256、去重、seq、索引快照
             BundleMeta.kt / BundleJson.kt   接口① 元数据读写
             SessionStore.kt / JobStore.kt   会话表、任务状态机
             EngineFailure.kt              十个错误码 + 内部异常
  analyze/   ModelClient.kt       模型调用 + JSON Schema 校验 + 重试一次（圈③，未实现）
  verify/    CitationValidator.kt 引用校验器（圈④，未实现；不许出现模型调用）
engine/src/test/kotlin/com/emptor/engine/store/MaterialStoreTest.kt   纯 JVM 单测（9 例）
```

## 圈① 进度（2026-11-12，代码在 `d-engine`）

**2026-11-12 23:27 实测**：`:engine:testDebugUnitTest` 9 例全过（JDK 17 ＋ AGP 8.7.3 ＋ Gradle 8.9，跑法见 `docs/plan/工程初始化.md` §7）。首次真编译还揪出两个从未被编译暴露的错：`ModelClient` 的 KDoc 里 `prompts/*.md` 触发 Kotlin 嵌套块注释、`MaterialStore` 漏声明 `indexFile`。整包 `assembleDebug` 仍未在本机跑过。

| 能力 | 实现 | 验收点 |
|---|---|---|
| sha256 | 8 KB 流式 `MessageDigest`，禁 `readAllBytes` | 单测用 `"abc"` 公开向量 |
| 落盘 | `<rootDir>/materials/<session_id>/<material_id>.<ext>`，元数据同目录 `.bundle.json` | 单测断言 raw／bundle／`index.json` |
| 去重 | 同会话 sha256 命中返回已有材料；跨会话不判重 | 两个单测分别覆盖 |
| seq | 按会话各自从 1 递增 | 单测覆盖 1,2,3 |
| 错误码 | 会话缺失 / 超 20 MB / 哈希不符；超限不留半截文件 | 单测覆盖三条 |
| A 送料 | `submitMaterials` → `stageText` / `stageImage` → 同一 `register` | 待装机验（需 Android 运行时） |

未做：Room 索引（P15）、View 组装（圈②）、pHash 近似去重、`E_MASK_INCOMPLETE`。

数据表（Room，单数小写）：`material` / `point` / `finding` / `user_event` / `export_pkg`，外加一张 `dup_counter` 计数表。字段以 `contracts/schemas/` 与《项目约定》4.1 为准。

## A 侧接口（全部包在 `EngineResult<T>` 里）

```kotlin
createSession(title): String                                  // 用户点「新建会话」才调
setScreenRead(sessionId, enabled)                             // 读屏开关，默认关
getMaterials(sessionId): List<MaterialInfo>                   // 按 seq 升序
getSessionSummary(sessionId): SessionSummary                  // 未确认条数 + 前几条
getPointDetail(pointId): ConfirmPoint                         // 结论 + 三条以内出处
getAnchorImage(materialId, box?): AnchorImage                 // 图路径 + 矩形（TEXT 无坐标）
submitMaterials(sessionId, items: List<SubmitItem>): String   // 立刻回 jobId，解析异步
recordAction(pointId, action): ConfirmPoint                   // 确认 / 跳过 / 误报 / 补充
getJobStatus(jobId): JobStatus                                // QUEUED / RUNNING / DONE / FAILED
```

- 返回壳只有两种：`EngineResult.Ok(data)` 与 `EngineResult.Err(code, message)`；A 不接异常。
- 状态只有四个：`LOADING / EMPTY / ERROR / READY`；`LOADING` 与 `ERROR` 是 A 的界面状态，不放进返回体。
- `SubmitItem{kind, uri?, text?, trigger}`：粘贴给 `text`，选图/分享给 `uri`；**D 负责落盘与哈希**，落盘由 D 自己实现（不调 C 的类），产出的 CaptureBundle 与 C 同格式。
- 放在 `api/EngineApi.kt` 的类型就是 A 能看到的全部；改这里等于改接口④，要通知 A。

## 落盘与哈希（照《技术框架》S1 / S3）

- 路径：`filesDir/materials/<session_id>/<material_id>.<ext>`；按会话分目录，删除与导出以会话为单位。
- 哈希：`InputStream` 8 KB 缓冲 + `MessageDigest("SHA-256")` 同步喂，一遍读完成两件事；不许 `readAllBytes()`。
- 去重：同会话 `sha256` 命中即丢；pHash 汉明距离 ≤ 8 标 `near_dup_of`；**跨会话不判重**，索引不加 UNIQUE。
- 单文件 20 MB 以上拒绝（`E_TOO_LARGE`）；`content://` 必须复制字节，绝不存 URI。
- 时间：`captured_at` 存采集时刻；`file_created_at` 有就存；排序一律用 `seq`，不依赖设备时钟。

## 校验器（verify/，不允许出现模型）

| 检查 | 判据 | 失败 |
|---|---|---|
| 材料存在 | `material_id` 在库且 `state=PROMOTED` | 丢弃 |
| 原文真实 | `quote` 在 View 文本归一化后**严格子串** | 整条丢弃，`rejected_ref++` |
| 坐标合法 | `box` 在 0–100，面积 > 0 | 丢弃 |
| 外部出处 | 快照存在且 quote 能命中 | 标「未核验」，不进证据链 |
| 措辞合规 | 不含 `prompts/rules/banned_words.txt` 里的词 | 整条丢弃并记录 |

归一化只允许两种：去空白、全半角统一。**不做编辑距离**——「包邮」和「不包邮」只差一个字。

## 错误码

`E_SESSION_MISSING` / `E_TOO_LARGE` / `E_HASH_MISMATCH` / `E_TRUNCATED` / `E_MASK_INCOMPLETE` / `E_QUOTE_MISS` / `E_SCHEMA_INVALID` / `E_NOT_FOUND` / `E_NO_IMAGE` / `E_INVALID_ACTION`，抛在哪一步见 `contracts/README.md`。

## 首日任务（半天）

1. **先建骨架**（`docs/plan/工程初始化.md`）：四模块 ＋ wrapper ＋ 三个 Manifest ＋ 占位 Activity，跑通 §8 前两条（构建在装了 Studio 的机器上跑，本机只写）。— ✅ 已建
2. 读 `contracts/README.md` 与三份 fixture，跑 `python tools\check_contracts.py`。— ✅ 201 项通过
3. 实现 `MaterialStore.ingest`：读 `contracts/fixtures/used-camera/materials/*.bundle.json`，落 3 行内存对象，`sha256` 用文件真实字节算一遍。— ✅ 已实现并有单测（fixture 回放待装机验）
4. 实现 `EngineApi` 的读函数先返回 fixture 内存对象（不接数据库也能让 A 开工）；`submitMaterials` 先只做落盘与 job 状态机。— ✅ `EngineApiImpl` 前五个方法 + `JobStore`
5. 与 A 对齐四态：空会话返回 `EMPTY`，异常返回 `ERROR`，正常返回 `READY`。— ⏳ 圈⑥ 未实现，`getSessionSummary` 目前恒 `EMPTY`，待和 A 确认空态文案

> 房间（Room）/ KSP 首日不接：第二步随 `MaterialStore` 一起接，见 `docs/plan/待决问题.md` P15。

## 不做

- 不写提示词（B 的），只负责加载与校验输出结构。
- 不写界面（A 的），不决定文案措辞。
- 不读 C 的内部状态，只读它交的 `.json` / `.png` / `.txt`。
- 不在校验器里调模型——用模型校验模型等于没有校验。