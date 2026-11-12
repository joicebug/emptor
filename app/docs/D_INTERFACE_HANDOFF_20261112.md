# D → A 接口对接清单（2026-11-12）

> 用途：提交给 D 组确认。A 端**不擅自修改** EngineApi、schema 或 D 的业务含义。
> 校对基准：GitHub `origin/main`《分工》v0.2、《项目约定》v0.4 以及 `engine/src/main/kotlin/com/emptor/engine/api/EngineApi.kt` 的九方法契约。
> A 本机仍保留本地老四方法 `engine`；目前 Debug 依赖 `app/.local-debug/engine-api/EngineApi.kt` 九方法镜像。**镜像编译通过不代表正式联调已通过**。

## 一、需要 D 明确答复的事项

| 优先级 | 对接事项 | A 当前实现 | D 需要明确/交付 | 联调验收 |
|---|---|---|---|---|
| P0 | **九方法正式模块同步** | `createSession`, `setScreenRead`, `getMaterials`, `getSessionSummary`, `getPointDetail`, `getAnchorImage`, `submitMaterials`, `recordAction`, `getJobStatus` 名称与 `origin/main` 签名一致；A 本地 Debug 通过镜像编译 | 在**正式** `engine/src/main/kotlin/com/emptor/engine/api/EngineApi.kt` 更新到 v0.4，并给出可注入 `EngineApi` 的实现与正式 Gradle 依赖方式；确认 `EngineResult` 错误码与数据类一致 | 不使用 `.local-debug/engine-api` 也可编译 A 的真实模块；会话、材料、摘要、详情、原文、反馈、任务均可通过真实返回值跑通 |
| P1 | **TEXT 全文读取与 quote 定位** | A 遇 `Anchor.box=null` 只显示 `quote`，不调用 `getAnchorImage`；纯文字材料无法从当前九方法取得全文 | 定义**正式** TEXT 全文访问方式（由 D 决定是新增函数、扩展 MaterialInfo 还是已有资源读取）；明确定位使用严格子串、脱敏与引用的范围，不要给 A 本地磁盘路径的内部读权限 | TEXT 详情可完整展示原文，并在实际 `quote` 出现处高亮；找不到时给明确错误，不虚构出处 |
| P1 | **`hasMore` 之后的完整清单** | A 显示 `unconfirmedCount`、`hasMore` 和已给的 `items`；不伪造更多结果 | 明确查询其余确认点的正式接口/分页方式；文档约定 `hasMore=true` 可能只给前三项，当前九方法没有分页入参或 `getAllPoints` | `unconfirmedCount>items.size` 时，用户能有依据地继续查看全部条目，排序与 ID 完全来自 D |
| P1 | **补充材料与 `SUPPLEMENTED` 的业务语义** | A 已提供“去添加材料”和“已补充材料·记录反馈”两步交互；只在用户确认后调用 `recordAction(pointId, "SUPPLEMENTED")`，收到 D 的 Ok 才更新点状态 | 明确 `SUPPLEMENTED` 应按用户声明立即记录，还是必须等待 `submitMaterials` 的 job=DONE 且和 pointId 绑定；如果需要绑定，给出正式传参/关联规则并版本化 | 补充路径不会误将跳转或上传受理视作已处理；可核对该 point 的新状态及摘要变化 |
| P1 | **任务/会话恢复与有效性** | A 只在设备私有存储保存 D **实际返回**的上次 sessionId 和最近一个待查询 jobId；重启后由用户主动恢复编号并用 `getJobStatus` 查询；不保留材料正文、不假报成功、不取消后台任务 | 确认 sessionId 在进程重启/跨天后的有效性、jobId 的查询时限、`E_NOT_FOUND` 情况、后台多任务并行与完整恢复策略；若要展示历史会话或全部 job，需要 D 设计明确查询能力 | 任务在 QUEUED/RUNNING 关闭再启动时，可继续查到 D 的真实 DONE/FAILED；历史记录不存在时有恰当失败提示；不把本地保存视为业务恢复成功 |
| P2 | **材料触发来源约定** | 选图使用 `USER_CAPTURE`，系统分享 `USER_SHARE`，粘贴/手输 `USER_PASTE`；均为合法枚举 | 确认文件选择器选图应使用 `USER_CAPTURE` 还是 `USER_SHARE`；是否需要区分“手动截屏”和“从相册选图” | D 保存的 trigger 与用户实际来源一致，且不会自行创造枚举 |
| P2 | **错误码与任务失败处理** | A 已为 v0.4 公开错误码提供完整用户友好说明与处理建议，任务 FAILED 的 error code 单独转换；不将内部错误全文展示 | 明确是否还有重试/终止/权限类新错误码，以及 `JobStatus.error` 是否始终为同一错误码集合 | 每种错误可重试或给替代操作，不展示内部堆栈、绝对路径、团队分工 |
| P2 | **读屏状态恢复** | A 仍默认关闭读屏 UI，真实开关调用 `setScreenRead` | D/C 确认重启进程时是否一律关闭采集，以及是否需要查询实际 flag 的接口；API 29 的手动截图降级由 C 确认 | UI 显示与真实采集状态一致，不能在已经开启时错误显示关闭 |

## 二、现阶段 A 已完成

1. 正式错误状态：`E_SESSION_MISSING`、`E_TOO_LARGE`、`E_HASH_MISMATCH`、`E_TRUNCATED`、`E_MASK_INCOMPLETE`、`E_QUOTE_MISS`、`E_SCHEMA_INVALID`、`E_NOT_FOUND`、`E_NO_IMAGE`、`E_INVALID_ACTION`，以及未接入/权限错误。统一显示可理解的处理办法，不将 D 的原始路径或内部消息暴露给用户。
2. 反馈界面：`CONFIRMED`、`SKIPPED`、`FALSE_POSITIVE`、`SUPPLEMENTED` 四种合法动作可触发；误报与已补充提供确认步骤；反馈操作期间禁止重复提交；**只以 D 返回的 `ConfirmPoint` 更新 UI**。
3. 恢复界面：会话页主动恢复上次本地会话编号；材料页继续查询最近一个**已被 D 接收**的 job。保存的 ID 不是成功依据，后台任务状态始终以 `getJobStatus` 为准；忽略本地记录不取消后台。
4. Debug 设计工作台有任务恢复/查询失败/排队/处理/完成/失败的组件预览，且复用正式 `TaskRecoverySection`，不会调用真实 EngineApi。

## 三、明确边界和当前限制

- A 不使用新接口名称来绕过未决问题，也不自行读取 D 的数据库/存储。
- 仅保存**最近一项**已返回 jobId 的本机恢复线索；尚无 D 的历史 job 列表能力，不保证所有并行任务、跨设备、重装 App 恢复。
- 会话恢复只是载入本机保存的标识，不代表 D 服务确认存在；真正的材料与确认点会由各自模块查询并报告错误。
- 当前正式 D 引擎尚未集成，不能把 Debug 镜像构建或设计工作台里的模拟结果称为端到端验收。
- 以上 P0/P1 待 D 明确后，若变更九方法签名，按 `contracts/README.md` 的变更程序通知 A 并执行 schema/fixture 同步。

**建议 D 回复**：每项填写“确定的接口/字段/错误码 + 对应源码分支/版本 + 一例成功/失败返回 + 可交付时间”，以便 A 进行真实联调，而不是仅口头确认。
