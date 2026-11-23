# Emptor · INS Editorial V1（A 端）

## 目标
保留当前 Liquid Glass Dock（决策 / 材料 / 会话）的全部源码、背景录制与操作手势。只重塑上方页面的信息设计与业务交互，不把应用改成购物社区或模仿 Instagram 商标。

## 顶部品牌栏（历史方案，已被 v0.9 取代）

> 当前实现已改成：只有滚到顶端继续向下拉才出现透明 Logo，且不显示品牌名称；请以 `app/README.md` 的 v0.9 小节及 `ui/PullToRevealLogo.kt` 为准。以下记录仅保留旧版设计过程。

- 采用用户上传的透明购物袋 + 放大镜勾选图标；按顶部小尺寸优化为 `app/src/main/res/drawable-nodpi/emptor_logo.webp`（160×141、透明背景）。
- 图标固定在屏幕顶端水平正中，应用名「交易有据」位于其正下方；`Scaffold.topBar` 承载，所有页面共用，内容滚动不影响；Dock 无修改。
- 这里是应用内顶部 Logo，不等于 Android Launcher 图标，Launcher 图标需单独生成 adaptive icon。

## 视觉结构
- 白底与高留白：杂志封面标题采用系统 Serif；正文用 Sans；英文小注释为眉题，不代替中文动作。
- 颜色卡片不是单一复用容器：紫色是统计、暖桃色是首要问法、黄色是可复制话术、薄荷色是材料记录、蓝色是辅助跳转；避免“整屏统一深绿卡”。
- 单屏先给最有用的动作；控制卡与素材卡互相穿插，字号与图形尺寸有强弱；风险级别只使用 D 返回的枚举文案，颜色不代表额外推断。
- 编辑式小标签、双色拼贴、序号、引用符号等为 UI 修饰，不能被误认为业务事实。

## 导航与数据流（GitHub origin/main 项目约定 v0.4）
决策首页 getSessionSummary -> 详情 getPointDetail -> 原文 getAnchorImage -> 确认/跳过/误报 recordAction -> 刷新 getSessionSummary。
详情“补材料”跳转材料；材料墙 getMaterials 可点图片查看原图；新材料 SubmitItem 走 submitMaterials -> jobId -> getJobStatus（队列/运行/完成/失败）-> 刷新材料和确认清单。
会话页 createSession(title) 的 ID 完全由 D 返回；读屏 setScreenRead(sessionId, enabled) 默认关。A 不自发采集。

## 正式枚举
- UI：LOADING / EMPTY / ERROR / READY。
- 结论：PENDING / CONFIRMED / SKIPPED / FALSE_POSITIVE / SUPPLEMENTED；只有 PENDING 参与摘要数量。
- Job：QUEUED / RUNNING / DONE / FAILED；不能把 jobID 立即当完成。
- EngineResult：Ok(data) / Err(code, message)；A 显示错误，不自行吞掉业务失败。
- 超过 10 条：hasMore=true 仅渲染 D 返回的前三条；目前没有“拉全部”的接口，不伪造本地展开结果。

## 当前 v0.7 协作占位（替代旧 Fixture 默认展示）
本地 D 仍是旧版四方法 EngineApi；A 本地调试用 app/.local-debug/engine-api/EngineApi.kt 镜像九方法签名，正式构建仍须使用 D 的源模块。
MainActivity 现默认注入 AwaitingEngineApi，并且不设置演示 sessionId。进入 App 不再展示示例 fixture 的三条确认点（相机场景）、三份材料或虚假会话；仅显示“由 A/B/C/D 组负责添加”的协作占位和设计页面导航。
旧 FixtureEngineApi 仅保留在代码中，供隔离测试使用，不再是默认数据源；设计预览使用独立 DesignPage 导航，绝不伪造 ConfirmPoint、MaterialInfo、jobId。参见 [A_FRONTEND_COMPLETENESS.md](A_FRONTEND_COMPLETENESS.md)。
真实材料提交与读屏还需 C/D 接通；界面仍明确提示未接入。

## 本机回归
从仓库根目录：
- source app/scripts/android-env.sh
- ./.tooling/gradle-8.13/bin/gradle -p app/.local-debug :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
- bash app/scripts/install-run-avd.sh

当前视觉验证：决策页 → 确认点详情预览 → 图片/文字出处预览 → 返回；材料页 → 图片/文字材料预览 → 提交进度预览；会话页 → 读屏授权预览 → 空态/错误态预览。三栏 Dock 和原顶部 Logo 保持不变。

## 尚需和 D 协商
- hasMore=true 后的剩余确认点查询方式。
- TEXT 材料完整正文的读取方式（getAnchorImage 对 TEXT 应返回 E_NO_IMAGE）。
- 会话标题的持久化、读屏实际开关及回传状态。
- 真实任务完成后从 jobId 到确认清单增量更新的时机。
