# Precaution · 2.0 A 组联调（2026-12-13）

- D 提示层主线：`2.0版本`（当前 `b2b1930`）；`listPrecautions`/`setUseCase` 已接入，`ExtraCheck` 含 `materialId`/`quote`/`box`，A 端无需补字段。
- 已将两级提示界面接入 2.0 分支实际 EngineApi；仅修改 app/。不读引擎私有报告、不自行核查来源、不计算 verdict、不改待确认计数。
- listPrecautions(sessionId, groupKey?) 返回空报告时显示尚未生成；商品级只显示 D 给出的 checks/extra_checks。原文定位限本商品材料。
- setUseCase 返回 PrecautionUseCase 而非新报告。实际实现限制非空 100 字、5 个标签，UI 按该约束校验（schema 仍允许 500 字，待 D 统一）；保存成功与参数生成严格分开。
- 用户明确点击「重新核对并生成购前参数」后复用现有 retryAnalysis 链路，任务完成时刷新提示。旧结果仍展示对应旧用途；已保存未生成的输入在当前进程内保留，不冒充新报告。
- 应用组装层预先初始化无模型的 PrecautionService，令读取及用途保存不依赖首次模型调用；实际生成仍由原有 D Pipeline 负责。
- 限制：现有 listPrecautions 仅返回上一次生成的报告，未提供独立的已保存用途读取接口。App 重启后，尚未生成的用途无法通过此 API 恢复显示；D 需补公开读取接口。真实联网核查的端到端验收需要可用模型与联网配置。
- Debug preview 使用契约 fixture，正式页面只消费真实 API。
- 验证：app/engine 单元测试、APK 构建、Lint、前端边界与契约检查。测试使用临时目录和无模型引擎验证真实接口读写，不触发外部模型。
