# Precaution · A → D 联调交接（2026-12-13）

## A 已实现
- 会话详情独立购前提示、自由用途与标签（500 字、最多 5 个且每个 20 字）；只在用户明确提交时调用适配入口，历史交易只读。
- 商品详情独立逐项检查（不计入待确认、不改变确认点排序），未归类仅显示会话级清单。原文跳转复用现有 Anchor 路由，并限制在当前商品材料内。
- 来源标签、链接、抓取时间；第三方来源不冒充官方，未知门槛不显示实际差距。
- 读取、保存、错误、空态与跨会话响应隔离。真实接口未开放时禁用提交并明确显示不可用；不读取引擎私有报告、不发网络请求、不使用 fixture 冒充真实结果。
- Debug Compose Preview 使用从 `contracts/fixtures/used-camera/precaution.json` 复制的样例（单测检查两者一致）。Release 不包含该样例。

## D 待开放的正式接口
截至主线 `bdf9f39`、D 提示层分支 `8d7e2b6`：内部模型与服务已出现，但 EngineApi 尚未提供下列入口。
- `listPrecautions(sessionId, groupKey?)`：只读；无报告与读取失败须可区别；商品查询返回会话级维度及该商品组的逐项检查。
- `setUseCase(sessionId, raw, tags?)`：提交用户用途，返回 EngineResult<Precaution>；允许清空用途；失败不得冒充成功。
- 请确认 JSON schema §12 中 product 身份、extra_checks 的 material_id/quote/box/actual_value/requirement 与 Kotlin 类型一致。D 当前内部模型的 GroupPrecaution / ExtraCheck 尚未包含全部上述展示字段。
- D 合入正式接口后，在 A 的 `PrecautionGateway` 实现中将 D 结果投影为展示数据（包括空报告与原文 Anchor），并由 MainActivity 注入 PrecautionViewModel；替换默认不可用实现。不新增私有接口，不在 A 端计算判决或联网抓取。

## 验证
`bash gradlew :app:testDebugUnitTest :app:assembleDebug :app:lintDebug`；`python3 app/scripts/check_feature_boundaries.py`；`python3 tools/check_contracts.py`。
新增测试验证来源与链接、用途长度、真实 fixture 两级内容、原文归属、无接口/错误态与跨交易请求隔离。真实联网和用途重算的端到端验收仍依赖正式接口合入。
