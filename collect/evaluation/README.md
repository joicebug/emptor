# C 组省赛采集与识别评测

**2026-12-25 C 组交回**　[采集轮次、设备截图漏斗、混排价格与三入口回放](review-20261225.md)。

**2026-12-23 联调更新**　[查看 v3.0 四组整改清单](v3-retest-20261223.md)，包含 `e6edda7` 的复测结果、各组任务与 10 个归组场景。下文记录 12 月 22 日的开发基线。

**2026-12-23 C 组复测**　[T1 选档样例、三入口首次结果与复现步骤](results/20261223-t1-options/README.md)。

**2026-12-23 C 组复审交回**　[PR #38 证据补录、归组与选档计分、D 候选三入口和授权复验](results/20261223-c-review/README.md)。

2026-12-22 · C1 采集与 C2 评测。设备实测基于 `v3.0@35e87b9` 加 C 组改动，随后在含 B 组更新的 `cc5c690` 上重新构建和跑单测。所有页面均为合成材料。测试设备为 x86_64 模拟器，未连接真实商城或模型。

## 交接入口

| 接手人 | 文件与用法 |
| --- | --- |
| A | [24 份原文](pages/)可复制粘贴，也可从下方的调试页分享、长按某一行复制、截图或授权读屏。T1 可直接使用 [6 张随包 PNG](t1/materials/ses_20261222_ysvat4/) |
| B | [开发集索引](development.tsv)列场景、目标、商家和已选规格。空规格表示未选或不可见。空目标表示没有明确购买对象。索引只供核对，不进入模型或应用 |
| D | [T1 原始采集包](t1/)为 API 35 调试应用实际生成的 6 份 CaptureBundle 1.2，每份含节点树、同页 PNG 和元数据。[序号对照](results/20261222-capture/pages.tsv)的 `35 / local / 001—006` 可查到包名和本次入库序号 |
| C | [采集明细](results/20261222-capture/pages.tsv)、[独立会话首次结果](results/20261222-rule-only/first.tsv)、[人工纠正](results/20261222-rule-only/corrections.tsv)、[运行参数](results/20261222-rule-only/run.json) |

包内会话号仅用于合成回放。离线校验从 `t1/` 解析相对路径，不要把样例写进已有用户会话。正式复验先由 D 建空白会话，再由 C 现场采集。A 分享和手填走 `submitMaterials`。C 不向包内写组名、档位答案、结论或 D 的材料编号。

## T1—T5 怎么用

| 脚本 | 原文编号 | 操作和预期 |
| --- | --- | --- |
| T1 网课 | 001、002 | 周末学习，预算 300 元。基础班 199 元支持回放但没有期限，进阶班 259 元、回放 90 天。两档并列展示需要不同的 `groupKey` |
| T1 结算与开通 | 003、004 | 应付 259 元。用户明确确认已购后再核对实际开通的 30 天。承诺和实际要能回到不同页面 |
| T1 下一次 | 005、006 | 新会话中第二门课只写支持回放。检查保存经验和撤销。006 单独开空白会话，推荐位不能算浏览目标 |
| T2 实物 | 007—009 | 500 克 × 2 实付 39 元、同配方 800 克应付 34 元、不同配方拒算。前两份单位价为 39 和 42.50 元/千克 |
| T3 充值 | 010、011、020 | 付费 600，首充另赠 60。实到 600，首充资格未知。020 换区服，不串用赠送条件 |
| T4 次卡 | 012、013 | 剩 8 次、4 周，另填每周计划 1 次。缺起算与期限时拒算。当前 D 交接说明仍列周频次计算为待实现 |
| T5 异常 | 014、015、021、022 | 拒绝读屏后手动录入，测试断网、重复保存、取消、删除及重启。退款申请不能当成已退款。空购物车与加载中均无明确目标 |
| 干扰项 | 016—019、023—024 | 二手推荐位、同名跨店、未选档、教材混合单、同屏切档。023 与 024 的首行相同，只有已选项变化 |

D 的 `t1-course.json` 中“基础班 199 元，未写回放期限”是接口示意。001 商品页原文只写“基础班 199 元”和“支持回放”。交接引用时使用真实子串，不能让材料替测试人员回答“缺了什么”。C 采集包不改变 D 的接口样例。

### T1 选档补充样例

`TierSampleActivity` 提供清溪学堂纵向单选卡片和松林夜校横向并列卡片，标题相同，商家、布局和报价各自可见。[030—035 编号与标准答案](t1-options.tsv)

```powershell
adb -s $device shell am start -W --activity-clear-top -n com.emptor.collect.preview/.TierSampleActivity --es page 030
```

打开 030 后，在同一窗口点进阶班、再点「清除选择」，依次得到 030、031、032 对应状态。横向布局从 034 开始，同样操作得到 034、033、035 对应状态。开启读屏后等当页写盘再切档。清溪学堂的分享文案包含已选项，松林夜校的分享文案只包含公开的课程和各档报价。截图均以页面上的单选标记为准。按编号独立打开可复现任一状态。

## B 组回归材料

对照 [B 组用例 §5.1](../../prompts/tests/cases.md) 和 [提示词交接](../../prompts/tests/省赛B提示词交接_20261222.md)。表中数字是本目录的文件编号，入库时查 D 分配的 `material_id`。025—029 为[补充原文](supplement/)，逐页粘贴即可。它们不进入调试应用、24 页计分或正式盲测。以下是核对要求，尚未运行模型。

| 用例 | 原文 | 核对内容 |
| --- | --- | --- |
| C21 | 001、002、003、017、018、023、024 | 同店同档的商品与结算可合并。换店、换档要拆。018 看得出是哪门课，但未选档，报价应暂不归组 |
| C22、C23、C24 | 001、002、025 | 同批依次有“支持回放”“回放 90 天”“仅直播，不支持回放”。只在 002 取 90 天，025 的明确否定需有原文依据 |
| C25 | 026—029，另对照 010、012、014、019 | 首充资格、首月与续费、开卡起算、教材包邮分别核对。019 的教材另收运费，与 029 分开测试 |

## 设备复现

从仓库根目录执行，使用 JDK 17、Android SDK 35、Python 3.11+ 和项目已有的 jsonschema。

```powershell
.\gradlew.bat :collect:testDebugUnitTest :collect:lintDebug :collect-preview:lintDebug :collect-preview:assembleDebug :app:assembleDebug
python -X utf8 tools/check_contracts.py
python -X utf8 -m unittest discover -s collect/evaluation -v
adb devices
```

1. 在独立的测试模拟器安装对应架构的 App 和 C 调试版。以下以 x86_64 为例，先将序列号改为本机值。`SamplePageActivity` 使用 `pages/` 下的原文，`TierSampleActivity` 提供可交互的选档页。标准答案表在调试应用之外，两类页面均只随调试版交付。
2. 正式 App 新建空白交易。不开读屏时先验证可手填、选图、分享。授权测试时手动开启正式 App 的无障碍服务和通知，目标包填 `com.emptor.collect.preview`。只有这次新建的测试会话用于回放。
3. 在正式 App 开始监听，或用下方已有 Debug 广播启动。每次只开一个编号，等 `written` 增加后再翻页。同一窗口切档可打开 023 后点“下一页”。采集中避免用 `uiautomator dump` 打断服务。
4. 保存并核对材料。调试广播只操作调试版，`DEBUG_SAVE` 与 `DEBUG_ANALYZE` 分开发出。未配置模型时走本机规则。只用合成数据，当前生产装配仍有测试期原文外发开关。

```powershell
$device = 'emulator-5554'
adb -s $device install -r app/build/outputs/apk/debug/app-x86_64-debug.apk
adb -s $device install -r collect/preview/build/outputs/apk/debug/collect-preview-debug.apk
# 手动完成第 2 步后再执行
$receiver = 'com.emptor.app/.DebugControlReceiver'
adb -s $device shell am broadcast -n $receiver -a com.emptor.app.DEBUG_START --es target com.emptor.collect.preview
adb -s $device shell am start -W --activity-clear-top -n com.emptor.collect.preview/.SamplePageActivity --es page 001
adb -s $device shell am broadcast -n $receiver -a com.emptor.app.DEBUG_STATUS
adb -s $device logcat -d -s EmptorDbg:W EmptorReadPage:I
# 等待写盘后再依次打开下一页，结束本轮时执行
adb -s $device shell am broadcast -n $receiver -a com.emptor.app.DEBUG_SAVE
adb -s $device shell am broadcast -n $receiver -a com.emptor.app.DEBUG_ANALYZE
```

## 采集实测

调试应用 0.1.0，采集来源为 C 调试版合成页面，尺寸 1080 × 2280。连续采集用于验证漏页、截断、图文关联和入库顺序。每轮按 001 至 024 打开，核对逐行原文、包引用、来源、采集时刻、D 入库时的原文哈希和序号。`observed_ms` 从发出打开指令至首次轮询到写盘计数增加，含启动、ADB 和轮询开销。

| Android | 批次 | 原文完整 | 随包截图 | 截断 / 多写 | 观察耗时中位数 |
| --- | --- | ---: | ---: | ---: | ---: |
| 10 · API 29 | confirm | 24/24 | 0/24，系统不支持 | 0 / 0 | 866.5 ms |
| 11 · API 30 | confirm | 24/24 | 24/24，去系统栏 | 0 / 0 | 882 ms |
| 15 · API 35 | local | 24/24 | 24/24 | 0 / 0 | 1907.5 ms |
| 15 · API 35 | confirm | 24/24 | 23/24 | 0 / 0 | 1919.5 ms |

- 96 份新包都按采集先后入库。API 30 在 014 之后 ADB 连接短暂中断，核实写盘数仍为 14 后从 015 继续。API 35 第二轮 024 报 `WINDOW_UNAVAILABLE`，原文完整。另开会话从 023 点下一页时，两份已选文字各自保留，023 只有树，024 带图。单独复测不补入表内。
- 修复前 API 35 首轮 24 份树仅 12 份带图。转场时系统返回的窗口原点会平移。现使用独立窗口像素与窗口内坐标，切页期间仍可能因焦点或窗口变化降为文字。旧随机文件名也会打乱同批入库顺序。新版保留原有包名长度和 1.2 契约。
- API 29 与 35 未授权时均提示连接无障碍服务。API 29 手填成功入库，单次抓图提示使用系统截图导入。API 35 系统分享 002 原文、选图和通知确认单次截图均已入库，选图前后字节哈希相同。
- 实测使用全新模拟器和合成页面，未验证真实商城、厂商后台策略、受保护页面、多窗口及真实订单的外发保护。构建通过、样例可采集和用户交易闭环是不同的验收项。

## 首次结果与待接续问题

另在 API 29 独立开 24 个空白会话，每次只采一页，记录 D 在 `RULE_ONLY` 下首次生成的组名。各次均读取一份材料，模型分析数为零。没有填入品类和档位，统计工具在该模式下返回 null。下列数字只衡量开发集组名与预标商品名的严格匹配，不外推到正式盲测。

- 21 个有目标任务中，001、002、016 的初始组名严格匹配。003 误取“数量 1 门”，004 误取“实际开通回放 30 天”。无目标的 006 和 015 也被命名，022 组名留空。
- 024 首次组名为空。通过商品页“改名”粘贴原文首行后，存为 `MANUAL`。单独保留这次更正，首次结果不覆盖。改名不代表档位识别成功。
- **给 B、D**　同来源同模板连续采集时，离线归组可能把两档及其他品类放进同一组。可复现 001、002、003 后查看商品目录。对照的两档需要各自的有效组。请核查归组和无目标策略，C 不在包里伪造分组。
- **给 A、D**　原始 `35e87b9` 与本次均在 `EngineApiContractTest.frozenEngineMethods` 失败。冻结名单 27 项，实际 41 项，多出契约 §13 的 14 个方法。执行 `.\gradlew.bat :app:testDebugUnitTest --tests "*EngineApiContractTest.frozenEngineMethods"` 可复现。C 未更改该名单。
- **集成后再验**　A 的新选档、确认已购、履约与撤销界面，B 的模型输出，以及完整 T1—T5、断网重试和删除重启。测试材料和 D 的接口测试不能代替这部分验收。

## 正式盲测

建议按 PRD 选普通实物、二手、网课、充值、订阅、到店服务各 20 份，另留 30 份无目标。按商家或模板隔离。候选原文、两人独立标注和裁决底稿保留在仓库外。固定版本、设备、网络、超时并确认 B、C 分歧处理完毕后启用。每个任务单独开空白会话，只给应用中性编号的原文。

```powershell
# 核查已记录的离线开发集
python -X utf8 collect/evaluation/score.py score collect/evaluation/results/20261222-rule-only collect/evaluation/development.tsv
# 新建一次记录，示例参数请换成实际版本和设备。离线只看组名时另加 --titles-only
python -X utf8 collect/evaluation/score.py prepare collect/evaluation/pages out/c-test --version debug --device API35 --network offline --timeout-ms 30000
```

- `prepare` 只读数字编号的 txt，生成页面哈希、`first.tsv` 和 `corrections.tsv`，已有目录不会被覆盖。标准答案另存 TSV，列名为 `id category target spec`，用制表符分隔。保留编号的前导零。
- 每个编号的首次结果只填一次。`ok` 表示系统自动给出目标，正确性由计分程序核对。`no_target` 为明确无目标。`missed / timeout / ungrouped / untitled / manual / error` 分别表示漏采、超时、未归类、组名空白、需手选、错误。耗时填非负整数毫秒。纠正操作另填完整的纠正结果和依据。
- 用 `score.py score <记录目录> <标准答案.tsv>` 统计。品类与商品以全部有目标任务为分母。预标规格非空的任务才计档位，必须商品与档位同时正确。无目标误报独立计算。超时、漏采、未归类与手选不计自动命中。缺行、重号或未录完时拒绝出分。只统一全半角与空白，不做语义猜测。

[12 月 24 日 C1—C4 离线验收、回放命令与盲测建表](sprint24/README.md)

## 2026-12-26 · v4 会话材料

[六镜头匿名素材、待发队列实测、OCR 与本地 RAG 回归](v4/README.md)
