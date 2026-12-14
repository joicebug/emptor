# B · 提示词工作区

> 你负责：决定判断依据什么。模型看到什么、按什么拆、什么不许说，都是你定的。

## 工作区

- 可写：`prompts/`
- 只读：`contracts/`（View 是输入、point JSON 是输出）、`docs/plan/项目约定.docx` §4.3 / §6
- 入口文档：`prompts/README.md`

## 你交什么

1. **三份提示词**（带版本号）：抽取 `extract.md`、查证 `verify.md`、确认点生成 `confirm_points.md`。
2. **六类判定条件**：`rules/six-class.md`，六个维度各 3–5 条，带正反例。
3. **违禁词表**：`rules/banned_words.txt`，初版 8 词，按法律口径补全。
4. **可发送话术**：`phrasing/sendable.md`，个人卖家 / 商家两套。
5. **测试样本的期望输出**：就是 `contracts/fixtures/used-camera/points/*.points.json`。

## 进度（2026-11-16）

五件交付物全部出到 v1.0，另补了附录 #8 的交易信号表与 B 自己的边界用例：

| 交付物 | 文件 | 版本 | 状态 |
|---|---|---|---|
| 抽取提示词 | `prompts/extract.md` | v1.0 | 六维定义、state 边界、拆点 8 条、子矩形算法、8 组 few-shot |
| 查证提示词 | `prompts/verify.md` | v1.0 | 12 组事实/观点边界、四类判据、出处四级；**输入输出契约未定（P13）** |
| 确认点生成 | `prompts/confirm_points.md` | v1.0 | 减法阈值、severity 校准、两套场景卡、画像三信号 |
| 六类判定 | `prompts/rules/six-class.md` | v1.0 | 26 条，带触发/severity/risk/正反例/覆盖规则/误报清单 |
| 违禁词 | `prompts/rules/banned_words.txt` | v1.0 | 38 词 + 灰名单 + 放行词对照 |
| 话术 | `prompts/phrasing/sendable.md` | v1.0 | 六维 × 两场景 30 组 + 降级兜底 + 禁用句式 |
| 交易信号 | `prompts/rules/trade-signals.md` | v1.0 | 强/弱词表、平台包名、7 条图像阈值（初值待校准） |
| 测试用例 | `prompts/tests/cases.md` | v1.0 | 14 组边界用例与断言 |

**还卡在别人手上**：`verify_input` 契约（D，P13）、真实截图校准（B+C）。白名单已由 D 落 `tools/allowlist.txt`。详见 `prompts/README.md` 末节。

**评审已落实**（`docs/plan/评审_B提示词分支_20261116.md`，2026-11-16）：P0-1 枚举占位符、P0-2「不许包一层」写反、P1-2 `grade` 说明，三处已改到 v1.1；P1-3 的 `profile` 字段名等 P13。D 已按 B 的意见把 fixture 两处改好（「无发票」→`NONE`、`cp_0003` severity→2），B 不用再提。

## 进度（2026-11-18）

| 交付物 | 版本 | 这一轮改了什么 |
|---|---|---|
| `extract.md` | v1.3 | 催办 ①：新增 §1.1「三种材料各能提供什么」——`IMAGE` 的 `vid`/`depth` 恒空、不许据此推层级；`align` 只说版面位置 |
| `verify.md` | v1.2 | 对齐 D 的 ④：`grade` 只写 `IN_MATERIAL`/`STRONG`（D 重算、`WEAK` 作废）、四类出处条数硬门禁、box 子区间 / TEXT 不许带 box、否定残片守卫 |
| `confirm_points.md` | v1.2 | 对齐 D 的 ⑤：合并改为「同维度且锚点重叠」、新增 §3.4 硬门禁六条、`scene` 默认 `UNKNOWN`、`profile` 当前恒空 |

催办 ② 的答复：`extract.md` / `six-class.md` 的 v1.2 已按 P24 改完并合入 main（`06e050b`），fixture 由 D 在 `3a519d9` 同步改好。

**P13 表态**：`verify.md` v1.2 即 B 的定稿口径，`verify_input` / `candidates` 可以升契约，剩下的在 D。

## 自验记录（2026-11-21，按 `docs/plan/本机模拟器环境_20261121.md` §5 的 B 行）

环境：本机装的（不依赖 D 那台）——`D:\android-sdk`（cmdline-tools + platform-tools + emulator + `system-images;android-35;google_apis;x86_64`）、`D:\toolchain\jdk17`（Temurin 17.0.21）、AVD `emptor35`（Pixel 6 / API 35）。

| 检查 | 结果 |
|---|---|
| `.\gradlew :engine:testDebugUnitTest` | **BUILD SUCCESSFUL**，24 个测试类 / **180 例 / 0 失败**（含 `PromptRepositoryTest` 4 例、`SchemaValidatorTest` 10 例、`VerifierTest` 22 例、`ConfirmRulesTest` 11 例） |
| `.\gradlew :app:assembleDebug` + `adb install` | 71.3 MB，装机启动到「决策总览」首页（截图留档） |
| 提示词是否打进 APK | 是：`assets/extract.md`、`assets/verify.md`、`assets/confirm_points.md`、`assets/rules/*`、`assets/phrasing/sendable.md`、`assets/tests/cases.md`，文件名与仓库一致 |
| 模拟器 | `emulator-5554 device`，开机约 30 s，`-gpu host` 可用 |

**没做完的一条**：真模型跑 ③ 还要 `local.properties` 里的 `emptor.model.baseUrl/apiKey/name`，本机没有 key，所以「quote 命中率 + 能否过 `SchemaValidator`」这一半没验。等拿到 key 再补，验完把数字填进这张表。

> 踩坑记录（别人装时会遇到，可并进主文档）：`services.gradle.org` 和 Adoptium 在这台机器上都很慢（Gradle 发行包 20 s 只走了 0 字节、JDK 10 分钟 17 MB）；换 `mirrors.cloud.tencent.com/gradle/` 与 `mirrors.tuna.tsinghua.edu.cn/Adoptium/17/jdk/x64/windows/` 后分别是 8 s / 13 s。



## 首日（半天）


1. 读 `contracts/fixtures/used-camera/views/` 三份 View，理解模型实际能看到什么。
2. 读 `points/` 三份期望输出，确认字段一个不多一个不少。
3. 把 `extract.md` 的六维定义与拆点规则补成可执行的样子（数码类先写）。
4. 用三份 View 手工跑一遍，看 quote 能不能逐字对上。

## 第一周

- 抽取提示词 v0.2：六维 few-shot + 拆句合并规则。
- 查证提示词的「事实型 vs 观点型」边界 10 组例子（等 D 给白名单域名）。
- 确认点生成提示词 v0.2：减法规则 + 两套场景话术。
- 违禁词补全，并给出放行词对照（别把「未提及」也拦掉）。

## 验收

- 三份 View 的抽取结果与 fixture 期望输出对齐：字段、维度、形态、quote 位置。
- 每条 `quote` 都能在 `items[].text` 里逐字找到（`python tools\check_contracts.py` 会替你核 fixture）。
- 生成的确认点里没有违禁词，话术能直接粘进聊天窗口。

## 坑

- **文件名与相对路径不能改**：`:engine` 把仓库根 `prompts/` 挂进 APK 的 assets（`rootProject.file("prompts")`），运行时按 `BuildConfig.PROMPT_DIR` 打开 `extract.md` / `verify.md` / `confirm_points.md`；改名或换目录要当天通知 D。
- **不许改输出结构**：字段由 `points.schema.json` 定死；想加字段找 D 改 schema，不要私下加。
- **不许做换算**：写「七天」不写 `7`，写「4500」不写 `¥4500.00`。
- **不建品类规则库**：可以给品类术语表（措辞层面），不许写「数码类必须有哪些参数」。
- `NONE`（明确没有）与 `MISSING`（压根没提）是两个信息，合并了就失去意义。
- 主观评价（「做工一般」）进 `UNVERIFIABLE`，不要硬编一个值。

## 不做

- 不写代码、不参与运行时、不碰数据。
- 不决定风险等级与排序（那是 D 的减法 + 画像）。
- 不对卖家定性，不在提示词里引导模型「判断真假」。
- **不写购买推荐**：不写「更合适」「推荐」「哪家划算」「这个贵了」，也不给砍价目标。只写「还差哪几件事没确认、怎么问」（《项目约定》§7.2 与 v1.3 新增那条；裁决见《待决问题》P67）。`advice.md` v1.0 已按这条打回，只留 `CHECK_FIRST` 与 `WATCH` 两类。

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

## 2026-11-30 · 多商品分组（P66 实施中，B 只改口径）

| 文件 | 版本 | 改什么 |
|---|---|---|
| `extract.md` | v1.7 | §7.1.1 只取本商品主区域：推荐 / 猜你喜欢 / 看了又看 / 相关商品区块、主图横滑卡片不抽；判不准记 `MISSING`。§9 自检加第 9 条 |
| `verify.md` | v1.7 | §1 第 4 条「只在一个商品组内比对」；输入 `groups` 只含同一 `product_key` 的材料 |

两条不变：**不新增提示词、不新增模型调用**（跨组由 D 的 `CrossGroupTable` 按维度拼表）；**输出结构不动**（`scope` 只出现在 D 的 `Finding` 里）。

为什么：实测 `mt_0006`（联想商品页）抽出「iPhone 17 Pro、￥7991」，是推荐位被当成了本商品；跨商品两两比还会凭空造出「1000 vs 7991」式噪音。

B 的验收：`mt_0006` 回归用例里不出现任何推荐位商品；跨组表里的数字全部能指回单份材料的 `quote`。变更细节见 `prompts/README.md`「多商品分组」一节。

## 2026-11-30 · advice.md v2.0 审查待改（5 条，待 B 评估）

审查对象：主分支 `4a5e411`（`advice.md` v2.0）与 `0abf4f5`。结论：方向对——P67 打回的四类（比价 / 推荐 / 砍价 / 排序购买）已删净，只留 `CHECK_FIRST` + `WATCH`，`quote` 指不回原文不出。下列 5 处请先评估，确认后再改；本轮 D 不改 `prompts/` 下的文件。

1. **README 没同步**：`4a5e411` 只改了 `advice.md`，提交信息里说的「README 目录表与横幅同步」未发生。`prompts/README.md:17` 仍写「打回改写中 · v1.0 作废」，`:134` 标题仍「advice.md v1.0」，横幅仍「下一步统一按 v2.0 改写」，`:148` 仍写「退化成 CHECK_FIRST + RISK」。
2. **条数仍不对**：`confirm_points.md:87` 与 `prompts/README.md` 目录表写「30 条」，`rules/six-class.md` 实际 **33 条**（WHO 4 + WHAT 6 + COND 7 + UNTIL 5 + MONEY 5 + BASIS 6）；`0abf4f5` 的 26→30 少算 3 条。
3. **`CHECK_FIRST` 标题写死「这三句」**：规则允许 1–3 条、无 `severity=3` 时不出；只出 1 条时标题不实。改「这几句」或按实际条数写。
4. **例 2 证据对不上**：`evidence` 只有一条 `mt_0007` 的 `¥4500`，`body` 却问「运费 / 保修 / 发票」三件事，违反「每条落到 quote」。补三条证据，或拆成三条。
5. **缺 `scope=INTRA` 过滤**：D 的 `findings` 带 `Finding.scope`（INTRA / CROSS），WATCH 若读 CROSS 会回到「猜同款」。输入说明补一句「只读 `scope=INTRA`」。

改完直接推主分支；`advice.md` 本体先不动，等 D 接运行时。

## 2026-11-30 · v2.1 复核（对上面 5 条的回应）

B 已推 `c54d57b`（`advice.md` v2.1 + README/`confirm_points.md`/`six-class.md` 条数口径）与 `0e8479f`、`165e822`（README 建议层标题同步 v2.1、恢复反引号）。上面 5 条都已落地：

1. README 目录表/横幅/建议层小节已从 v1.0 打回态改成 v2.1；`RISK`、旧四类建议表已删。
2. 条数改为 **33**：`confirm_points.md` 与 `README` 目录表、`six-class.md` 版本行都改了，并在变更记录里注明「v1.2 实际 29 条，v1.3 加四条 = 33」，此前「26 → 30」是少算。
3. `CHECK_FIRST` 标题改「先问这几句」，正文加「按实际条数写」。
4. 例 2 补到一问一条证据（运费→`mt_0007` ¥4500、保修→`mt_0009` 保修剩三个月、发票→`mt_0007` 无发票）。
5. 输入段补「只看 `scope=INTRA` 的发现」，`CROSS` 明说由 D 的 `CrossGroupTable` 拼表、不进本层。

还剩 2 处小的，不影响口径：

- `prompts/README.md` 目录表里 `advice.md` 仍写「v2.0 · 未接入」，正文已是 v2.1；两处版本号统一成 v2.1（或干脆去掉版本列写「未接入」，省得每次改版动两处）。
- 例 2 第二问「保修走官方还是店保？」配的证据是「保修剩三个月」——问的是渠道、证据是时长，还是对不上。要么把问题改成「保修还剩多久」，要么补一条写「官方 / 店保」的原话。

本轮 D 不动 `prompts/` 下的文件；这两处 B 自己改，改完推主分支即可。


## 2026-12-04 · 审查整改里只有两条，都在「谁说的」

来源 `模拟器使用问题与改进清单.html`，分工表见 [`docs/plan/审查整改分工_20261204.md`](../../docs/plan/审查整改分工_20261204.md)。B 本轮不主攻，但两条都在语义边上：

- **B04 · 我的说明 vs 卖家原话**：不能只在前端换标签。用户说明会进模型，**数据层必须先留来源身份**，否则模型分不清「谁作出了承诺」。
- **B01 · 商品整体归纳**：只给经校验的线索，不出结论。已知报价 / 保修 / 发货必须能点回材料，且「未分析 / 未提及 / 解析失败」三者分开写。
- A05 的 OCR 识别修订：作为用户补充保留，**不覆盖原始出处**。

## 2026-12-05 · B04 字段到位

`provenance` 已在材料级交付（`View.provenance`，与 `items` 同级），`USER_NOTE` 的 View 会原样带过来。`prompts/rules/source-authorship.md` §1 里「字段需 D 加」可以划掉，`extract.md` 的分支规则可以按它落地了。

## 2026-12-08 · 分工 v0.6 对你的口径

[分工 v0.6](../../docs/plan/分工.docx) §2 改为「一个会话一次送全部材料」，读屏截图必送；B 的本阶段重点：

- `extract.md` 输入改为 `materials[]`（一次读本会话全部材料），每条点必须带 `material_id`；
- 跨材料引用与归属规则：商品页、聊天、报价单互相矛盾时怎么记，不能只按单页判断；
- verify 的输入跟着改（仍只给 points / sources，不给原文）；
- 图必送后模型能看到读屏截图，但 `quote` 仍只能逐字取自 `items[].text`，截图不参与回锚，也不能当证据；
- 未核实线索的文案边界不变：只能说「模型提到、未逐字核对」，不能说成结论，也不能写成购买建议。

契约与 View 字段不变；改提示词仍只动 `prompts/`。

## 2026-12-08 · extract v1.11 / verify v1.9（P85）

**改了什么**：`extract.md` §1 第 5 条改为「`USER_NOTE` 仍抽事实，`state` 只能是 `UNVERIFIABLE`，禁止因为来源是 `USER_NOTE` 就整份返回空点」；§9 第 10 条改成「这份材料没有任何 `VALUE` 点」，不再写成整份不吐点；§10 记 v1.11。`verify.md` 升 v1.9：输入只含 `state=VALUE` 的点，空 `points` 表示「没有已核实陈述」，不代表对方没写；§9 记一条。`cases.md` C20 加断言：`points` 非空（两条 `UNVERIFIABLE`），空数组判失败；查证断言后移一位。

**为什么**：模型把 `UNVERIFIABLE` 读成「整份不抽」，`points=[]` 被当成成功；verify 把用户转述当对方承诺。

**影响**：D 已把 `VerifyPayload` 过滤到 `VALUE`；A 无需改结构；C 不涉及。

## 2026-12-14 · insight.md v0.9（外部标称先认身份，对不上就不贴）

外部标称规则收紧（v0.8 → v0.9）：

- 第二次调用（`task: "external_params"`）的输入多了 `materials`（组内材料 `title` + `key_lines` 原文开头），**先判断商品身份**（品牌 / 系列 / 型号）再搜；
- 每条 `external` 必须带 `match`（`EXACT` 同型号 / `SERIES` 同系列）与 `matched_title`（搜到的商品标题逐字抄）；
- 有具体型号 → `EXACT`；只有系列 → `SERIES` 并在 `note` 写「系列级，未确认具体版本」；只有品牌名或看不出身份 → **不输出任何 `external`**；
- 对不上型号/系列的条目（别的品牌也叫 T5、品牌通用描述来自其他型号）一律不给；宁可空着，不贴别款。

商品级 `status` / `quote` / `requirement` 的规则不变；外部标称仍只展示、不判矛盾、不进 `findings`。

**契约**：`contracts/schemas/precaution.schema.json` 的 `$defs.external` 已加 `match` / `matched_title`；`contracts/README.md` §12；fixture 见 `contracts/fixtures/used-camera/precaution.json`；待办见 `docs/plan/待决问题.md` P89。

## 2026-12-13 · insight.md v0.8 正式接入（两级提示层 + 商品级外部标称）

`prompts/insight.md` 从 v0.4 草案升到 v0.8，结构改为**两级 + 外部标称**：

- **会话级** `dimensions[]`：3–5 条「这类商品该看哪些参数」，`name` / `why` / 可选 `ask` / `source`；
- **商品级** `groups[].checks[]`：每个参数在本商品上一条，`dim_name` 与会话级逐字对应，`status`（`PRESENT` / `ABSENT` / `UNVERIFIABLE`），`PRESENT` 必带 `material_id`＋`quote`＋`box`，可带 `actual_value` / `issue` / `requirement`；
- **外部标称** `groups[].checks[].external`：第二次调用（`task: "external_params"`）按商品名搜本品参数，每条 `dim_name` + `value` + `source`（只 `SEARCHED`/`UNVERIFIED`，禁 `COMMON`）+ 可选 `note`；
- `groups[].extra_checks[]`：0–2 条本品特有参数（会话级清单没覆盖的），带 `name` / `why` / `source`。

**你要守的**：

- 每组 `checks` 必须覆盖全部 `dimensions`，漏一条 D 就丢弃该组；`dim_id` / `item_id` 由 D 发号，不写。
- 会话级只列参数、不对具体商品下结论；商品级才写「写了什么 / 没写什么 / 有什么问题」（`issue`）。
- 来源：没有链接就写 `COMMON`；有 URL 必须给得出原文片段，不许编 URL；官方页 `OFFICIAL`，评测/论坛 `THIRD_PARTY`。
- 门槛：`requirement.actual_*` 只从材料抄，材料没写就 `UNKNOWN`；措辞只说「低于参考要求、可能不足以满足该用途」，不说「别买」「建议买哪款」。
- 外部标称：只写搜到的标称值（≤50 字），不搜到就不写；同款不同版本写进 `note` 并要求 `UNVERIFIED`；不许用搜索结果替换或否定材料。

**与确认点的边界**：不进 `findings`、不计入待确认、不指控卖家；`ABSENT` 说的是「材料没写这个参数」，不是「材料有矛盾」。

**契约**：`contracts/schemas/precaution.schema.json`、`contracts/README.md` §12；fixture 见 `contracts/fixtures/used-camera/precaution.json`；待办见 `docs/plan/待决问题.md` P89。

