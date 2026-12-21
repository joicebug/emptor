# AGENTS.md · emptor（交易有据）

项目级工作约定，对本仓库内所有人和 AI 协作生效；与用户当面指令冲突时，以当面指令为准。

## 1. 项目与资料优先级

交易有据是全流程购物决策助手。面向实物、数字权益和服务，帮助用户明确需求、比较具体报价、核对交付，并在授权下将个人购买经验用于下一次选择。

1. 产品目标、创新点、PPT 与申报文案先读 `docs/product/产品约定.md`。实现范围和验证状态另查 `docs/product/功能清单.md`，用当前分支代码、版本和实测核实。
2. 工程约束看本文件、`docs/plan/项目约定.docx` 和 `contracts/README.md`。契约样例、特定品类及阶段案例不定义整个产品。
3. 历史资料仅用于明确的追溯、回归或继承的技术条款。默认排除 docs/archive、旧演示与备注、output、PPT、_tmp、.memsearch、tools/ppt、旧对话与个人记忆。用户指定时可按范围使用，冲突要标明日期与依据。不得把账号、密钥、聊天或真实订单放入共享资料。

## 2. 开工顺序

读根 README §2–3 与 `docs/plan/README.md`，再看 `team/<你的代号>/README.md` 和相关接口。同步环境按 `docs/plan/队员同步与清理.md` 执行。未查明的功能写待验证，不把“已归档”当“已购”，不把“已记录”当“已个性化”。

## 3. 四个区与目录权限

| 代号 | 角色 | 可写 | 只读 |
|---|---|---|---|
| A | 前端 | `app/` | `contracts/`、`engine/` 对外接口 |
| B | 提示词 | `prompts/` | `contracts/` 的 View 与 point schema |
| C | 采集 | `collect/` | `contracts/` |
| D | 接口层 | `engine/`、`contracts/`、`tools/`、`docs/plan/` | `app/`、`collect/`、`prompts/` |

- 跨区改动：先在群里说，再动别人的目录。
- 公共文件（`README.md`、`AGENTS.md`、`team/README.md`）谁都能改，只做追加或与本区相关的修订。

## 4. 硬边界（违反即返工）

1. **只通过 `contracts/` 交接**：C→D 用 CaptureBundle，D→B 用 View，B→D 用 point JSON，D→A 用 ConfirmPoint。不许私下拉字段。
2. **只传数据，不传行为**：D 不调 C 的方法，A 不读 D 的文件。落盘也不例外——A 送来的料由 D 自己写（与 C 同一套规则、各自实现），D 不调 C 的 `CaptureBundleWriter`。
3. **B 只出线索，D 出结论**：`CONTRADICTION` 只能由 engine 在程序校验后产出；模型输出只是线索，进 `points` / `findings` 前必须过校验器。
4. **规则层给结论，模型层给线索**：金额、日期、型号、条款这类可复算的，不许交给模型。
5. **每条结论必须能指回原文**：`quote` 必须是某个 `item.text` 的严格子串（仅允许去空白、全半角统一）；找不到出处就丢弃并计数。
6. **不对整笔交易下安全结论**，不做法律定性，不做「鉴伪」。

## 5. 契约变更流程

改 `contracts/` 任何文件：

1. 升 `schema_version`（破坏性变更才升大版本）
2. 同步改 `contracts/fixtures/used-camera/` 下的样例
3. 跑 `python tools/check_contracts.py`，必须输出 `OK: 契约与 fixture 自洽`
4. 当天在 `docs/plan/待决问题.md` 或提交描述里写「改了哪个字段、为什么、谁受影响」

fixture 是四个人的共同底稿：**先改 fixture，再改代码**。

破坏性改动（删字段、改字段名、改枚举、改坐标基准、改必填性）提前一周说，不允许当天改当天通知。

## 6. 代码约定

- **分两条路，别混**（2026-11-12 队长指令）：
  - **D 的代码只推 `d-engine` 分支**（仓库里就是全小写的 `d-engine`，即队长口中的 D-engine）。`engine/`、`contracts-kotlin/`、`tools/` 下的代码改完 → `git switch d-engine` → 提交 → `git push origin d-engine`。**不许把代码推到 `main`**。
  - **只有纯文档改动直接推 `main`**：`docs/`、`*.md`、`docs/plan/*.docx` 这类不碰代码的改动，提交后 `git push origin main`。
  - 代码与文档混在同一个提交里时，**整条提交跟代码走 `d-engine`**；文档改动等代码合入后再单独提一次 `main`（`docs: ...` 提交），别让 `main` 出现实现代码。
  - 其余人仍走上一条的 `feat/<主题>` → PR；`main` 只收文档直推与已合入的 PR。
- 分支：`main` 只收 PR（2026-11-12 全员 PR 决议，`dev` 已废弃）。所有人——包括队长——从 `feat/<主题>` 起，`git push -u origin feat/<主题>` 后开 PR，队长 review 后 Merge；队长急事可在 GitHub ruleset 的 bypass 里直推 `main`，其余人不许绕过
- 开 PR 三步：`git switch -c feat/<主题>` → 改完提交 → `git push -u origin feat/<主题>`，然后 GitHub 网页点「Compare & pull request」，描述写清「改了什么、为什么」
- 动 `contracts/`、`docs/plan/*.docx`、`prompts/` 的 PR：描述里必须写「改了哪个字段/规则、为什么、谁受影响」，并贴 `python tools/check_contracts.py` 的 `OK` 输出
- 提交：`feat|fix|docs|refactor|test: 一句话做了什么`（中文可）
- Kotlin：包名 `com.emptor.{app,collect,engine}`，UI 用 Compose；`minSdk 29`
- Python：3.11+，类型标注，标准库优先；`tools/` 下不引第三方依赖（jsonschema 除外）
- 文件编码：UTF-8 无 BOM；换行 LF
- 不提交：模型权重、真实用户截图、`local.properties`、任何密钥

## 7. 文档与匿名

- 评审匿名：代码、注释、文档、提交信息、包名中不出现学校、指导教师、成员真实姓名；统一用 A/B/C/D。
- 提交 docx 前清掉作者与「最后修改者」（`docs/plan/待决问题.md` 有清单）。
- 措辞红线：「可检测篡改」不写「不可篡改」；「可作为与对方核对同一份材料的依据」不写「具备司法效力」；不对第三方定性。

## 8. 本机环境

- Python：`F:\dsh\data\dsh-runtimes\dsh-primary-runtime\dependencies\python\python.exe`（含 `jsonschema`、`Pillow`）
- Shell：PowerShell；本机**没有** `python3` / `rg` / `go` / `cargo` / `make` / `docker`
- Windows 上 git 把进度写到 stderr，不要用退出码判断成败，用 `git log` / `git status` 核实
- 本机（2026-11-12 起）已装 JDK 17 ＋ Android SDK ＋ Gradle 8.9 到 `F:\dsh\toolchain`（ASCII junction），`:engine` 单测与 `:app:assembleDebug` 均已在本机跑通：环境变量与命令见 `docs/plan/工程初始化.md` §7。**装模拟器/真机的验收（§8 的 2–4 条）仍需有 Studio 的机器**；仓库路径含中文时 Gradle 单测会 `ClassNotFoundException`，需从 `F:\dsh\build\emptor` 这类 ASCII junction 进去跑（§9 有坑表）

## 9. 自检清单（提交前）

- [ ] `python tools/check_contracts.py` 通过
- [ ] 新增字段已进 schema 与 fixture
- [ ] 没有把结论写在采集或前端代码里
- [ ] 文档里没有真实姓名与学校
- [ ] 没有把「证据包」写成对外主卖点
