# prompts · B 的工作区

B 只交文件，不写代码，不参与运行时。D 在调模型前加载这里的提示词与规则；改提示词不动 D 的代码，换模型不改这里的文案。

## 目录

| 路径 | 内容 | 版本 |
|---|---|---|
| `extract.md` | 抽取提示词：View → point JSON（接口③） | v0.1-draft |
| `verify.md` | 查证提示词：points → findings 候选（接口③之后的比对输入） | v0.1-draft |
| `confirm_points.md` | 确认点生成提示词：findings + 画像 → ConfirmPoint（接口④） | v0.1-draft |
| `rules/six-class.md` | 六类（六维）确认点判定条件 | 待补 |
| `rules/banned_words.txt` | 违禁词表（拦） | 初版 8 词 |
| `phrasing/sendable.md` | 可直接发送的话术规则、场景卡、措辞对照 | 待补 |

## 三条硬规矩

1. **能在代码里判定的，不写进提示词**；写进提示词的，后面必须有一道代码校验兜着（D 的校验器）。
2. **模型只输出原话，不做换算**：写「七天」，不写 `7`；写「4500」，不写 `¥4500.00`。换算交给代码。
3. **提示词不许改变输出结构**：字段由 `contracts/schemas/points.schema.json` 定死，多一个字段 D 会丢，少一个字段 D 也会丢。

## 版本与交接

- 文件名不变，版本写在文件头第一行：`> 版本 v0.2 · 2026-11-20 · 改了什么`。
- **D 怎么加载**：`:engine` 把仓库根的 `prompts/` 挂进 APK 的 assets（`rootProject.file("prompts")`，见 `docs/plan/工程初始化.md` §5），运行时用 `BuildConfig.PROMPT_DIR`（值为 `prompts`）打开 `extract.md` / `verify.md` / `confirm_points.md`。所以**文件名与相对路径不能改**，改了要当天通知 D。
- 改提示词要同步更新 `contracts/fixtures/used-camera/points/*.points.json` 里的**期望输出**（那是 B 的测试样本），并跑 `python tools/check_contracts.py`。
- 交接给 D 的方式：提交到 `main`，在群里说一句「extract.md 到 v0.2，输出结构未变」。

## 怎么验

拿三份 fixture View 当输入，人工或让模型跑一遍，输出与 `points/mt_000x.points.json` 对齐：

- 字段一个不多一个不少；
- 每条 `quote` 都能在 `items[].text` 里逐字找到；
- `MISSING` 的点没有 `quote` / `box`；
- 没有把「明确没有」写成「没提」。

## 现在缺什么（B 首日接手）

1. 六个维度各写 2–3 个 few-shot（数码类先写，课程类后补）；
2. 抽取提示词里的拆句规则：一句话里多个条件怎么拆、同义重复怎么并；
3. 查证提示词的白名单域名（等 D 给 `allowlist.txt`）与「只查事实型宣称」的边界例子；
4. 确认点生成提示词的减法规则与话术库（个人卖家 / 商家两套）；
5. 违禁词完整版：按法律口径补，宁严勿松，但要给出放行词对照，避免把「未提及」也拦掉。