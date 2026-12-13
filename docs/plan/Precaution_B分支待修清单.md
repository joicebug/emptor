# Precaution 提示层：B 分支（feat/engine-precaution）接入 2.0 的待修清单

> 记录时间：2026-12-13。B 分支：`feat/engine-precaution` @ `8d7e2b6`（从 `bdf9f39` 切出，5 文件 +837）。
> 2.0 主线：`2.0版本`，D 的实现已接线、已跑通（`EngineApi.listPrecautions/setUseCase`、`Pipeline` 生成、`ProductionEngine` 装配）。
> 这份清单只记「B 分支要改成什么样才能合进 2.0」，不改变 2.0 现有实现。

## 一、必须修（P0，不合会污染契约或数据）

1. **未知 `group_key` 必须拒绝**
   - 现状：`PrecautionValidator.validate` 不校验 `groups[].group_key` 是否属于本会话已有组；`Precaution.parse` 直接吃模型回包的组，`save` 按模型给的 `group_key` 落盘——模型编一个不存在的组也会进盘。
   - 要求：`generate` 前用会话已有组（`groupsOf(sessionId)`）过滤/比对；未知组丢弃并计入 `lastErrors`，两次都出现未知组按 `E_SCHEMA_INVALID` 处理。
   - 依据：`prompts/insight.md` §1「组由 D 指定，不在清单里的组丢弃」。

2. **`missing_dims` 语义反了**
   - 现状：`PrecautionService.prepare` 里 `seenDims += p.dim` 写在 `if (p.state == "MISSING") continue` **之前**，MISSING 点（quote 为空）也被算成「提到了」，材料完全没提的维度进不了 `missing_dims`。
   - 要求：只统计 `state != "MISSING"` 且 `quote` 非空的点（与 D 的 `PrecautionService.kt` `buildPayload` 同口径）。
   - 依据：`insight.md` §1 `missing_dims` = 材料完全没提到的维度；MISSING 恰恰是没提。

3. **`use_case` 要回显调用方传入的用途**
   - 现状：`generate(sessionId, useCase)` 把用途只拼进 payload（`prepare`），落盘的 `Precaution` 从模型回包的 `use_case` 字段读（模型不会回传），用户设置的用途丢失。
   - 要求：落盘的 `UseCase` 直接用 `generate` 的入参（raw + tags），不读模型回包。

4. **与 2.0 的冲突面必须处理**
   - 删除 `engine/.../precaution/PrecautionService.kt`、`engine/.../precaution/PrecautionServiceTest.kt`——与 2.0 同名文件 `add/add` 冲突。
   - `engine/.../precaution/PrecautionModels.kt` 与 2.0 的 `engine/.../api/PrecautionModels.kt` 重复：二选一。建议保留 B 的 `precaution` 包模型并改名（如 `PrecautionContract.kt`），或改成直接复用 `api` 包模型，避免两个 `Precaution` 类并存。
   - `PromptRepository.insight()` 用 2.0 的 `fun insight(): String?`（允许缺失）；B 的 `fun insight(): String = load(INSIGHT)`（必须存在）删除，否则合并后两个同名函数编译失败。

## 二、建议修（P1，影响质量但不阻断合并）

5. **性能**：`quotesOf`/`kindOf` 每条 check 都重新 `materialsOf + pointsOf`，组/维度一多就是 O(组×check×材料) 次读盘。建议 `generate` 内先建 `Map<materialId, PointsDoc?>` 缓存，Validator 走缓存。
6. **长度上限按 `insight.md` §2**：`name ≤ 10 字`、`ask ≤ 40 字`（B 的 Validator 用的是 30/80，与文档不一致）。
7. **测试补齐**：未知组、ABSENT 带出处、`source` 缺字段、`box` 越界、`use_case` 回显、`dim_name` 映射失败。
8. **`dim_name` 映射不上**：记录错误并重试可以，但不要静默丢 check；重试后仍映射不上时，按「该维度补 UNVERIFIABLE」处理。

## 三、合并方式（建议）

1. 从 `2.0版本` 切分支（不要从 `main`）：`git switch -c feat/precaution-validator origin/2.0版本`。
2. 只保留 `PrecautionValidator.kt` + 改造后的 `PrecautionModels.kt` + 对应测试；删除 B 的 `PrecautionService.kt` / `PrecautionServiceTest.kt`（2.0 已有自己的 Service）。
3. PR 的 base 选 `2.0版本`；描述写清「改了哪些文件、为什么、Validator 如何被 2.0 的 Service 调用」。
4. 合并前验收：
   - `python tools/check_contracts.py` 输出 `OK`（964 项）
   - `gradle :engine:testDebugUnitTest :app:testDebugUnitTest` 全绿
   - `git merge-tree --write-tree 2.0版本 <分支>` 无 `CONFLICT`

## 四、合并后由 D 做的接线（B 不用做）

- `PrecautionService.assemble` 产出一份 `Precaution` 后，调用 B 的结构校验器做最后一道校验；校验失败只记 `failures`（不阻塞 ⑤ 主链路），不重新调模型。
- 如果校验器要求「checks 必须与 dimensions 一一对应」，D 侧已经按维度补齐 UNVERIFIABLE，校验应通过；它的价值是防「模型编造 group_key / quote 落不回原文」这类结构错误。
