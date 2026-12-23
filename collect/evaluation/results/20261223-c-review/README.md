# C 组复审交回 · PR #38 与 P1-03

在 D 候选 `2d7afdb` 上，清溪学堂和松林夜校的同窗读屏均为 `AB-`，001–004 为 `ABBB`。三个 D 组反例仍失败。分享与导入截图出现了选中档位为空但仍被归组的材料。三入口结果见下表。集成基线为 `v3.0@bb0a4f1`，候选代码来自 `d-engine`。

[C 组验收单](../../../../docs/plan/review-20261223/C.md) · [原始三入口报告 `735f449`](../20261223-t1-options/README.md) · [`eb80c0f` 五个读屏场景](../20261223-t1-options/target-eb80c0f-read.tsv)

## `735f449` 历史证据补录

取自 PR #38 首次基线的留档。原报告、首次统计及 `eb80c0f` 的记录保留原版本。

| 对象 | 可复核证据 |
| --- | --- |
| 034→033→035 横向读屏 | [材料索引](baseline-735f449/read-08/index.tsv) 将页号、材料号、原始 CaptureBundle、树、同页截图和 View 对齐。三个材料分别为 `mt_0005`、`mt_0006`、`mt_0007` |
| 034、033、035 的 OCR | [原图与逐行 OCR 索引](baseline-735f449/image/08/index.tsv)。三张原图都写「周末写作课」，OCR 均为「周末写作误」。原图单选标记可见，OCR 行无选中态 |
| 007 的 OCR | [原图与逐行 OCR 索引](baseline-735f449/image/10/index.tsv)。原名「原味蛋白粉」识别正确，商家「清溪营养」被识别为「请溪营养」 |
| 未开启授权的手动入口 | [读屏界面](baseline-735f449/manual/read-permission.png) · [原文](baseline-735f449/manual/material.txt) · [保存记录](baseline-735f449/manual/run.json)，`ses_20261223_zzsyz9 / mt_0023`，`TEXT / USER_NOTE` |
| 首次截图提交异常 | [场景 07](baseline-735f449/picker-attempts/07-initial-attempt.json) 的 032 产生两条同哈希记录，实际 4 份。[场景 08](baseline-735f449/picker-attempts/08-initial-attempt.json) 第三份与 033 同哈希，缺 035。两组都另开空白交易重跑，原报告计入哈希核对通过的重跑结果 |

截图 07、08 与候选的分享 09 都在同一会话写出了哈希、采集时刻相同，材料号和 `seq` 各异的两条记录。分享 09 无文件选择器，跨入口的重复记录共同指向 `MaterialStore` 的入库竞态。文字和图片的 `stageBytesTracked` 直接进入 `registerTracked`，查重与更新索引之间没有同一把锁保护。现有留档记录了重复落盘，具体并发调用顺序待 D 复现。[分享 09 入库记录](candidate-2d7afdb/share/09/run.json) · [候选 MaterialStore](https://github.com/joicebug/emptor/blob/2d7afdb7fe468bffe2740e1ea5f5e57245276a45/engine/src/main/kotlin/com/emptor/engine/store/MaterialStore.kt#L339)

### 归组与选档怎么计

归组按场景统计实际关系。`A`、`B` 代表不同组，`-` 代表未归类。原三入口首次归组统计为读屏 **0/9**、分享 **2/8**、截图 **0/9**。分享场景 08 三次内容相同，三次送入实际入库一份，该场景原先从分组分母剔除。分享入口基线共送入 24 份，实际入库 22 份。

选档先检查材料本身能否确定选择，再检查系统是否保留明确档位。源码提供的样例号只用于核对答案。点击清除单列，只有输入能够区分清除与缺失时才计入清除验收。旧离线报告没有记录独立的 `PageFacts.selected`，下表的旧版输出仅核对首次 View 是否保留正确标记。

| 基线入口与场景 | 实际入库 | 可判输入及首次选档证据 |
| --- | ---: | --- |
| 读屏 07、08 | 6 | 四份已选及两份清除状态可从原树区分。首次 View 对四份已选保留明确标记 **0/4**，两套布局各自为 `AAA` |
| 分享 07 · 030、031、032 | 3 | 030、031 明写基础、进阶，首次 View 保留正确原文 **2/2**。032 只列候选报价，清除状态无法从材料判断。首次归组 `AAA` |
| 分享 08 · 034、033、035 | 1 | 三次分享经核对内容相同，均只有公开报价。可判选档 **0/3**。两次重复未另入库。[分享原文与入库文本](baseline-735f449/share/08/) |
| 分享 09 · 031、033 | 2 | 031 明写进阶，View 保留该原文 **1/1**。033 文本与场景 08 相同，档位不可判。`AB` 仅记跨店归组通过。[分享原文与入库文本](baseline-735f449/share/09/) |
| 截图 07、08 | 6 | 原图能辨认四份已选及两份清除状态。首次 OCR 可辨已选 **0/4**，也无法识别两份清除。两套布局均为 `---` |

## `2d7afdb` 模拟器复验

2026-12-23 使用两台隔离的 Android 15、API 35、x86_64 模拟器，1080 × 2280，构建号 `AE3A.240806.043`。主应用 Debug 版 `0.1.0`（versionCode 1），采集样例 Debug 版 `0.5`（versionCode 5），二者从 `2d7afdb7fe468bffe2740e1ea5f5e57245276a45` 构建。关闭网络且未配置模型，各场景新建空白交易，无人工纠正。读屏通过 Debug 采集入口保存与分析，分享使用系统分享面板，截图使用系统文件选择器导入与基线同哈希的 PNG。真机及在线模型未测。

| APK | SHA-256 |
| --- | --- |
| `app-x86_64-debug.apk` | `454745a1a9069d018226ae54cd3a84ac252a062a6c62da258735de3102c21fc5` |
| `collect-preview-debug.apk` | `924a35d73dc4d3849f0920a46ca3455a7b8c773a8280226ead5669cb081f8cf6` |

| 入口与样例 | 预期归组 | 首次归组 | 入库 | 首次选档与未通过项 |
| --- | --- | --- | ---: | --- |
| 读屏 030→031→032 | `AB-` | `AB-` | 3 | 基础、进阶均正确，清除后无档位且未归类 |
| 读屏 034→033→035 | `AB-` | `AB-` | 3 | 基础、进阶均正确，清除后无档位且未归类。两个组名均用了商家名「松林夜校」 |
| 读屏 001→002→003→004 | `ABBB` | `ABBB` | 4 | 基础独立，进阶、结算、开通同组。四页档位事实均与原文一致 |
| 分享 030、031、032 | `AB-` | `ABB` | 3 | 两个明写档位均正确。032 分享文本只列候选，档位为空，仍归入进阶组 |
| 分享 034、033、035 | 三次分享内容相同 | `A` | 1 | 三次均无法判定档位，实际档位为空，入库一份 |
| 分享 031、033 | 跨店 `AB`，应入库两份 | `ABB` | 3 | 031 正确返回进阶。第二店档位为空，两条记录同哈希且同组。按不同原文看两店分开，入库份数仍超出预期 |
| 截图 030、031、032 | 以原图为准 `AB-` | `ABB` | 3 | 原图三种状态可区分。OCR 不含选中标记，档位均为空 |
| 截图 034、033、035 | 以原图为准 `AB-` | `AAA` | 3 | 原图三种状态可区分。OCR 不含选中标记，档位均为空，仍误并一组 |
| 截图 007 | 定位 OCR | `A` | 1 | 仍读出「原味蛋白粉」「请溪营养」。该样例单列，未计入网课选档 |

候选的两套控件读屏中，明确已选 **4/4** 正确，清除后无选档且未归类 **2/2**。分享的 8 次输入中，3 次有明确选档，3 次均正确。其余 5 次输入缺少选中信息。分享共实际入库 7 份，含场景 09 的 1 份重复。截图中，4 张已选原图在 OCR 路径得到正确档位 **0/4**，另有 2 张清除态在 OCR 路径也无法区分。候选数据为定向复验，未与原 10 场景合并计分。

- **截图 07 的 `ABB`。** 030 的 OCR 首行是状态栏时间 `615`。标题提取按 OCR 原始行号计首行加分，`615` 被过滤后，「周末写作课」仍排在第二行，拿不到加分。带数字的错读行「周六直播擇·共8节」成为第一组标题，031 和 032 则一起归到「周末写作课」。对同一 View 去掉 `615` 后回放标题提取，030 也取「周末写作课」。[030 OCR](candidate-2d7afdb/image/07/mt_0037.view.json) · [首次分组](candidate-2d7afdb/image/07/groups.json)
- **截图 08 的 `awaitingSelection` 漏判。** 034 和 033 把「请选择班型」读为「靖选择班型」，035 读为「靖选擇班型」。三页档位均为空，提示行错字使规则未命中，`awaitingSelection` 均为 `false`，材料继续参与归组，实测为 `AAA`。仅将回放输入的提示行还原成「请选择班型」后，三页的 `awaitingSelection` 均为 `true`。[逐行 OCR 与材料索引](candidate-2d7afdb/index.tsv) · [实际规则输出](candidate-2d7afdb/page-facts.tsv)

### 原树、View 和实际组号

| 样例 | 两个选项的原树 `desc`，按基础／进阶顺序 | 首次 View 选中标记 | 控件及规则档位 | 实际组号 |
| --- | --- | --- | --- | --- |
| 030 | 基础班报价与「支持回放，已选」／`not selected` | 基础班尾部「已选」 | 基础班 | `g_0001` |
| 031 | `not selected`／进阶班报价与「回放 90 天，已选」 | 进阶班尾部「已选」 | 进阶班 | `g_0002` |
| 032 | `not selected`／`not selected` | 两个选项均无选中标记 | 空，等待选择 | 未归类 |
| 034 | `selected`／`not selected` | 基础班尾部 `selected` | 基础班 | `g_0001` |
| 033 | `not selected`／`selected` | 进阶班尾部 `selected` | 进阶班 | `g_0002` |
| 035 | `not selected`／`not selected` | 两个选项均无选中标记 | 空，等待选择 | 未归类 |

[候选材料索引](candidate-2d7afdb/index.tsv) 将所有入库材料对应到实际原文或图像、View 和组号。[规则回放结果](candidate-2d7afdb/page-facts.tsv) 由同版本 `MaterialStore.linesOf` 与 `PageFactsExtractor` 生成，组号取设备的首次结果。[运行记录](candidate-2d7afdb/) 按入口保留会话号、耗时和任务状态。读屏 10 份均有同页图，原树与入库按哈希一致，均未截断。读屏自动化在保存回调完成前读取索引，三次都短暂为 0 份。任务完成后分别核到 4、3、3 份，附带 View 和组号。

### 两种无读屏授权的手动入口

| 条件 | 操作及结果 | 证据 |
| --- | --- | --- |
| 系统授权关闭 | 未触发授权弹窗，读取页显示「系统授权：未开启 · 服务：未连接」。返回同一交易手填，`ses_20261223_03waoo / mt_0075` 保存为 `TEXT / USER_NOTE` | [授权状态](candidate-2d7afdb/manual/read-permission.png) · [入库记录](candidate-2d7afdb/manual/run.json) |
| 用户主动拒绝 | 从读取页进入系统无障碍设置，在正式版读屏的快捷方式开关触发系统完整控制授权，实际点击 `Deny`。返回后服务未连接，手填材料 `ses_20261223_03xar6 / mt_0076` 仍以 `TEXT / USER_NOTE` 入库 | [拒绝弹窗](candidate-2d7afdb/manual-denied/consent.png) · [拒绝后状态](candidate-2d7afdb/manual-denied/permission-after-deny.png) · [入库记录](candidate-2d7afdb/manual-denied/run.json) |

### 构建、反例和复审交接

- 主应用和采集样例 Debug 构建成功。采集单测 43 项和评测脚本单测 10 项通过。`python -X utf8 tools/check_contracts.py` 通过 1006 项检查。
- 候选引擎中的 `V3ControlSelectionTest` 两项通过。[D 的 `Review38`](../../../../docs/plan/review-20261223/D.md) 三项首次均失败。勾选协议被取作「同意服务协议」，100 元与 200 元都成为「充值」，明确写「已选：进阶班」被前一条状态抢先，返回「基础班」。这些结果未作人工修正。
- **D 接续 P1-03。** 修复上述三个反例后，以新的引擎提交复跑两套 `AB-` 和 001–004 的 `ABBB`。核对横向组名、已记录的 OCR 错字、状态栏占用标题首行与无选中态时的归组。A、D 结合截图 07、08 和分享 09 的留档复验同会话并发去重。集成后由 C 在统一版本复验，真机与在线模型结果另记。

如需复核规则回放，在候选引擎工程根目录运行下列命令。将 `$repo` 设为含本报告的工作区。临时 TSV 写到系统临时目录。回放只读取已经保存的原树、分享文字和 OCR View。

```powershell
$evidence = Join-Path $repo 'collect/evaluation/results/20261223-c-review/candidate-2d7afdb'
$init = Join-Path $repo 'docs/plan/review-20261223/repro/check.gradle'
$env:EMPTOR_C_REVIEW_EVIDENCE = $evidence
$env:EMPTOR_C_REVIEW_FACTS_OUTPUT = Join-Path ([IO.Path]::GetTempPath()) 'emptor-c-review-page-facts.tsv'
.\gradlew.bat --offline -I $init "-PreviewTestDir=$evidence/replay" :engine:testDebugUnitTest --rerun-tasks --tests '*SelectionFactsReplay'
```
