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

## 2026-12-04 · 四类映射表落地 + 两处前置澄清

上一轮记的 2 处已在 `8f538fe` / `5522f4d` 收掉。这一轮把「B 还欠什么」清了一遍，只动 `prompts/`：

| 文件 | 版本 | 改了什么 |
|---|---|---|
| `confirm_points.md` | v1.6 → **v1.7** | 新增 §3.5「④ 的四类怎么落到确认点」；§9 自检加第 8 条 |
| `advice.md` | v2.2 → **v2.3** | §1 的 `scope` 依赖改成两形态都接得住的写法 |
| `rules/trade-signals.md` | v1.0 → **v1.1** | 删单字「券」；补 §6.1 静态自检结果与 §7 实现现状 |
| `prompts/README.md` | — | 版本表同步；交接方式改成与 `AGENTS.md` §6 一致 |

**1. 四类映射表（v1.7 §3.5）**　这条在 §10 挂了很久，一直写「等 S9 契约」。核查后前置其实早就齐了：四类在 `finding.schema.json` 定死，`Verifier.check()` 也按同一套门禁卡过（`CONTRADICTION` 要 2 处不同来源、`ABSENCE` 要材料内对照物、`DEVIATION`/`MISMATCH` 要 2 条 refs）。表里给四类各自的处理方式、起点 `severity`、`anchors` 摆法；`dim` 按现场字段取而不是按 `type` 取；另加四条「不出」与 1:1 的三个例外（拆／并／`MISMATCH` 并入 `CONTRADICTION`）。

**2. `advice.md` 的 `scope` 依赖（v2.3）**　核查发现 `Finding` 数据类**没有** `scope` 字段（`VerifyModels.kt`），跨组是在 `VerifyService` 里用 `GroupScope.keepIntraGroup()` 落盘前就滤掉的；而 `finding.schema.json` 和 `findings.json` fixture 里都有 `scope`。原来写「只看 `scope=INTRA`」，在现行实现下读到的是空值。已改成：带 `scope` 只读 `INTRA`，不带就当全是 `INTRA`，并明说不要因为字段缺失就拒读。

> **请 D 看一眼这条契约/实现漂移**：schema 有 `scope`（default `INTRA`）、fixture 也写了，但 `Finding.toJson()` 不输出它。要么补字段，要么把 schema 的 `scope` 标成「实现未落」。

**3. `trade-signals` 的实现现状**　静态自检抓到一个真错：弱信号表里有单字「券」，违反本文自己定的「最短两个汉字」，子串匹配会误伤「证券」「债券」，已拆成「优惠券 / 领券 / 券后」。

更要紧的是：**② 在 `collect/` 里没有实现**。`AutoCaptureOptions` 只按用户选定的目标应用／微信小程序过滤（`apps` / `wechatMiniPrograms`），没有任何按词判断的分支；全仓库除测试数据外查不到词表的消费方。所以 §4 的「200 张真实截图校准」**前置不成立**——没有装样子做校准。

**2026-12-04 晚 · 结论已出**：`f2e081c`（ZhenkeWang）选了「沿用目标应用名单」，`trade-signals.md` 升 **v1.2**——头注改为「自动采集增强方案的参考文档，当前版本没有运行时消费者」，§7 按现行实现重写（C 按 `AutoCaptureOptions.apps` 匹配包名；入库是 `MaterialStore` 先写 `STAGING`、分析后再提升 `PROMOTED`，不是「用户主动送的一律 `PROMOTED`」），我原先列的「两条路」已删。上面这段留作历史，**当前口径以 `trade-signals.md` v1.2 为准**；Issue #14 已按此关闭。

**仍然卡在别人手上（未变）**：抓取正文裁剪策略（D）、真实截图校准（C）、`advice.md` 接入（D 定是否加载第 4 份提示词）。

**两处上游问题已提 Issue**：#13 `Finding.scope` 契约与实现漂移（给 D）；#14 S6 ② 交易信号筛选在采集侧未实现（需 C 与 D 确认）。
## 2026-12-04 · 审查整改里只有两条，都在「谁说的」

来源 `模拟器使用问题与改进清单.html`，分工表见 [`docs/plan/审查整改分工_20261204.md`](../../docs/plan/审查整改分工_20261204.md)。B 本轮不主攻，但两条都在语义边上：

- **B04 · 我的说明 vs 卖家原话**：不能只在前端换标签。用户说明会进模型，**数据层必须先留来源身份**，否则模型分不清「谁作出了承诺」。
- **B01 · 商品整体归纳**：只给经校验的线索，不出结论。已知报价 / 保修 / 发货必须能点回材料，且「未分析 / 未提及 / 解析失败」三者分开写。
- A05 的 OCR 识别修订：作为用户补充保留，**不覆盖原始出处**。

**2026-12-04 晚 · B 侧三条已落**（B 能独立做完的部分到此为止）：

| 交付 | 文件 | 版本 | 说明 |
|---|---|---|---|
| B01 归纳口径 | `prompts/rules/product-summary.md` | v1.0 | 只给线索不出结论；**未提及 / 未分析 / 解析失败**三态分开写（主语分别是材料、系统、处理）；每条必须带 `material_id` |
| B04 来源身份 | `prompts/rules/source-authorship.md` | v1.0 | 含给 D 的 `provenance` 字段规格（`USER_NOTE` / `OBSERVED` / `SHARED`）与提示词分支 |
| A05 修订口径 | 同上 §3 | — | 修订是用户补充、**不覆盖原文 `quote`**；修订后的字不能直接当 `quote`（严格子串必 `QUOTE_MISS`） |

两份都是**规则文档、不加载运行时**，性质同 `rules/six-class.md`，不需要 D 改代码就能看。`prompts/README.md` 目录表已登记。

**B04 的卡点已提 Issue #17**（给 D）：`view.schema.json` 现有 7 个字段里没有一个表达"这句话是谁给的"，`trigger` 又没被 View 继承，所以模型分不清用户说明和卖家原话。字段定下后 `extract.md` 才需要跟着加分支（`USER_NOTE` 只出 `UNVERIFIABLE`、不给 `VALUE`）——在那之前改提示词是空转，故本轮**没有先改 `extract.md`**。

剩下三件仍卡在别人手上：抓取正文裁剪（D）、`advice.md` 接入（D）、B01 的页面（A，且卡 R01 真实读屏）。

## 2026-12-05 · B04 字段到位

`provenance` 已在材料级交付（`View.provenance`，与 `items` 同级），`USER_NOTE` 的 View 会原样带过来。`prompts/rules/source-authorship.md` §1 里「字段需 D 加」可以划掉，`extract.md` 的分支规则可以按它落地了。

## 2026-12-06 · B04 行为层闭环（extract v1.9 / verify v1.8 / cases C20）

字段到位后补提示词侧，把 B04 从「数据层有字段」推到「模型真会用」：

| 文件 | 版本 | 改了什么 |
|---|---|---|
| `extract.md` | v1.8 → **v1.9** | 新增 §1.2「这份材料是谁给的（`provenance`）」；§9 自检加第 10 条 |
| `verify.md` | v1.7 → **v1.8** | §1 加第 5 条「用户说明不能当矛盾的一方」；§2 输入示例补 `provenance`；§8 自检加第 9 条 |
| `tests/cases.md` | v1.3 → **v1.4** | 新增 C20（两组输入 / 5 条断言） |
| `prompts/README.md` | — | 版本表同步 |

三条硬规则：

1. **`USER_NOTE` 不产生 `VALUE`**——用户说明是「用户的理解」，最多 `UNVERIFIABLE`；
2. **转述不是承诺**——「卖家说包邮」不许记成对方的 `COND` 承诺点；
3. **不能当矛盾的一方**——用户转述 vs 材料原文不构成卖家自相矛盾，④ 按 `verify_input.groups[].provenance` 过滤。

为什么非补不可：`provenance` 12-05 就贯通了，但提示词里搜不到它——模型收到字段不知道怎么用，等于空转。对账表把 B04 记「已闭合」指的是**数据层**，行为层在 v1.9 之前一直是开着的。

Issue #17 到此可关：字段与提示词两侧都齐。（C 侧 `CaptureBundleWriter` 还没写这个字段，是 P76 记的未做项，不影响模型侧。）

## 2026-12-06 · 产品级两条：减少漏检 + 品类个性化追问

用户提了两件事：①「端侧材料 → 模型 → 返回」这段要提高有效性和准确性；② 让 AI 按品类给个性化注意点（键盘在意蓝牙），而不是固定的几个商业坑点。

**① 减少漏检（已落地，`extract.md` v1.10）**

新增 §7.0「每类页型的必看区域」：按**页型**列必看区块（商品页六个区、聊天页五类话、付款页三件套），并写明「`MISSING` = 材料确实没提，不是我没找到」。§9 自检加第 11 条。

**刻意没有按品类列参数**——那正是《项目约定》3.7 禁的品类规则库。只回答"这一页有哪些区块"，这是版面知识，不是商品知识。

**② 品类个性化追问（草案，`insight.md` v0.1，未接入）**

新增一层「追问点」：回答"买这件东西还有哪些地方没问清楚、而用户自己可能没想到"。

与确认点的分工是硬边界：

| | 确认点 | 追问点 |
|---|---|---|
| 有没有材料出处 | 必须有 quote | **一定没有** |
| 能不能指控材料 | 能 | **不能** |
| 进 findings 吗 | 进 | 不进 |
| 影响风险排序 | 是 | 否 |

**这条要和 3.7 对齐**：`verify.md` §4.1 禁的是「拿行业惯例当缺席的对照物」（会大面积误报），本文只做"提示用户去问"，不产生 `ABSENCE`、不指控卖家。判断标准一句话：**有没有拿它去指控材料**。这条边界需要队长／D 确认后才能接线，草案 §7 写明了。

接线需要 D 四件事（`insight.md` §8）：`buildPayload` 加 `product` + `covered`（现在只传 findings/profile/scene，**模型根本不知道是什么商品**）、新增一次调用、落盘、`listInsights` 接口。
