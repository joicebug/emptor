# Emptor v1.6 · 第三阶段艺术设计与对话核对

> 历史阶段记录，不作为当前流程规范。现行流程以[多商品分组与横向对照](../../docs/plan/多商品分组与横向对照_功能流程_20261130.md)及 [接口契约](../../contracts/README.md) 为准；商品组三接口的最新接线见 [A 端接口对齐记录](A_GROUP_API_ALIGNMENT_20261130.md)。


分支 feat/a-ui-v16-20261130；保留前两阶段改动。已 fetch 最新 origin/main 4116e71，本地仍以 25eca8f 为基线，未合并 C 更新、未提交或推送。

## UI
- EvidenceArt.kt：溯源轨迹、纸张归档、对话交叠、扫描准星四种原生 Canvas 图案，替代常驻重复 Logo；Logo 保留在刷新揭示动效。
- ArtActionCard：按压缩放与弹簧回弹；交易详情添加核对对话入口。
- TradeDialogueScreen.kt：独立展示层，由应用壳组装材料与核对状态；按 D 的 seq 展示真实非删除材料；可见文字项调用 getMaterialText 读取 800 字预览，点击原文；底部提交与附件入口；真实任务状态和确认点，不伪造聊天消息，不猜测说话人。历史交易只读，提交保护含会话、草稿、入库状态与任务状态。

## 接线核验
- 生产注入：EmptorApplication → createProductionEngine → EngineApiImpl；同一进程复用引擎。
- 会话：createSession/listSessions/endSession 已有实现及 A 调用。
- 材料：submitMaterials/getMaterials/getMaterialText/getAnchorImage；对话页复用 MaterialsViewModel，读取有会话范围校验。
- 核对：getAnalysisStatus/getSessionSummary/listPoints/getPointDetail；任务：getJobStatus/listJobs/retryAnalysis；确认动作 recordAction 已接线，但旧版未分组结果目前只读。
- 采集：ManualCapture → setScreenRead/analyzeCapturedMaterials，真实 C 权限和服务入口；本轮未实际启动读屏。
- 模型：ProductionEngine 已装配 Pipeline、HttpModelClient、OutboundMasker；未调用外部模型做真实端到端测试。
- origin/main 与 origin/d-engine 尚无自由问答/聊天消息/流式接口，也无 listGroups/setMaterialGroup/getGroupTable。核对对话是会话级材料与确认点界面，不是自由聊天。归档删除/导出仍缺公开接口。

## 验证
A 58/58；D 197 通过、2 跳过（真模型及完整 fixture 链）；C 18/18。共 273 通过，2 跳过，0 失败。Debug APK、Lint、模块边界检查、501 项契约、git diff --check 通过。曾有 produceState Lint 错误，改用 LaunchedEffect；曾有跨 feature 状态依赖，拆为独立 DTO 后通过。
Pixel 7 模拟器安装并实测真实既有交易 → 核对对话 → 刷新 → 添加材料 → 返回 → 采集入口 → 我的。既有交易无材料，未制造生产测试数据；非空原文和结果未做设备端端到端测试，原文 API 会话隔离通过单测。未修改权限、未提交材料、未调用外部模型。
截图：app/.local-debug/ui-v16-art-dialog/；APK：app/build/outputs/apk/debug/app-arm64-v8a-debug.apk。
