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