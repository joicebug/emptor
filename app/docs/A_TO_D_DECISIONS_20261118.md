# A → D：2026-11-18 接口裁决与剩余联调事项

依据 `docs/plan/待决问题.md` P27/P28、`docs/plan/A接口对接答复_20261118.md` 和仓库接口④。**这是一份 A 区答复，不直接修改 D 所拥有的 `engine/`、`contracts/` 或 `docs/plan/`。**

## P28：A 明确同意新增两个方法

1. **同意** `fun getMaterialText(materialId: String): EngineResult<String>`。只对 TEXT 有效；A 会按 `quote` 的严格子串规则定位与高亮全文，缺失时不虚构出处。
2. **同意** `fun listPoints(sessionId: String): EngineResult<List<SummaryItem>>`。返回该会话全部 PENDING 项、使用 D 给定的 severity 排序；保留 `getSessionSummary` 的首屏简化语义，不选「摘要一次返回全部」替代方案。
3. 请 D 将正式新方法加入 `EngineApi`、`EngineApiImpl`，在 D 自己的分支补单测、文档与交接示例；这两个方法落地前 A 继续显示「仅能看引文 / 只展示摘要」的真实降级态，绝不从 View 或存储文件绕读。

## 已按 D 的答复执行

- `SUPPLEMENTED` 是用户主动记录动作，收到 `recordAction` 成功返回即更新 UI，**不等待** job DONE。
- sessionId/jobId 不依靠本机猜测过期时间；D 返回 E_NOT_FOUND 时提示回到会话核对。
- `AnchorImage.rect` 改为原始图像**像素坐标**；A 只按原始尺寸归一化后绘制，缩略图降采样不会改变定位。
- 正式启动使用应用进程级 `EngineApiImpl`，不再用 `AwaitingEngineApi` 作为生产数据源；**只接会话/送料/材料/任务，暂不启用外部模型。** `EngineApiImpl` 当前无 Pipeline 时 DONE 的含义仅为材料已入库。
- 分享到 App 时如尚无会话，先在内存中保留分享并引导用户创建会话，然后由用户明确点击提交；不自创 sessionId，不持久化外部分享正文。
- 读屏 UI 的开关只表示会话请求，真实无障碍服务启动状态仍须 C/D 提供可查询能力。

## 尚需 D/C 交付的明确阻塞

- **D / P28**：第 10、11 方法；A 再完成 TEXT 全文高亮与「查看全部」。正式 API 仍为九方法，不提前编造新接口。
- **D / P27**：`JobStatus` 只给 DONE/FAILED，未携带 `PipelineReport.skipped` / `truncated`；A 不能自行读取 D 的内部报告。请 D 提供公开的「未处理材料」摘要/状态字段，以区分「没有问题」和「没有分析到」。当前 A 采用保守提示。
- **C/D**：读屏真实运行状态及权限拒绝时的查询入口；A 不把 `setScreenRead` 的成功误称为无障碍服务已开启。
- **A 剩余设备验收**：已在 Pixel 7 API 35 模拟器完成启动、分享文字、无会话暂存、建/恢复会话、提交、选图、材料清单、原图预览与任务 DONE 反馈；但**真实确认点像素高亮**需 D 提供确认点，**无障碍拒权与服务联动**需 C/D 联调，**处理中被系统杀掉后恢复**仍待构造进行中的真实 job；另外需 API 29 最低系统及真机验收。上述未完成项不标绿。
- **P0 · D/C 出站隐私门禁**：`engine/store/MaterialStore.kt` 目前只检查 `masked=1` 却没有 `masked_path` 的声明不一致；在 `engine/` 中尚未看到对 `masked=0` 的 L2/L3 材料执行遮盖和出站拦截的实现。**A 禁止启用 HttpModelClient / Pipeline 联网分析，直至 D 实现按材料隐私等级的遮盖副本、验证副本已完整脱敏，并通过出站前拦截用例。** 所有原件应留在本机；A 不直接修改 `masked`/`masked_path`，不向用户承诺已脱敏。

## A 当前可复核的验证结果（2026-11-18）

- **Gradle 8.9 + JDK 17 + SDK 35**：`:app:testDebugUnitTest :app:assembleDebug :app:lintDebug` 同一次构建成功；A 单测 **32/32** 通过，Lint **0 error**；`:engine:testDebugUnitTest` 额外 **153/153** 通过。
- **静态门禁**：`python3 app/scripts/check_feature_boundaries.py` PASS；`python3 tools/check_contracts.py` **501 项 OK**；`git diff --check` 通过。
- **Pixel 7 / API 35 模拟器**：`adb install -r` 成功，`MainActivity` 冷启动成功；`ACTION_SEND text/plain` 经 ShareReceiverActivity 到材料页，未创建会话时显示临时待提交分享；创建/恢复会话后提交成功并自动转入任务进度，真实 jobId 和 DONE 状态可见；`ACTION_OPEN_DOCUMENT` 选取 PNG，经 D 送料后在材料清单看到 IMAGE，原图预览呈现，AndroidRuntime 未记录崩溃。
- **SDK 环境说明**：本机 SDK 实际位于 `~/Library/Android/sdk/cmdline-tools/android-commandlinetools`（非标准 SDK 根），需临时设置 `ANDROID_HOME` 和 `ANDROID_SDK_ROOT`；项目需 JDK 17，不能直接使用本机默认 JDK 25。独立 JDK 17 位于 `/tmp/emptor-toolchain-jdk17/`，**未修改系统默认 Java**。
- **交互回归**：Pixel 7 上运行 `app/.local-debug/check_drawer_no_rail.py` 和 `app/.local-debug/check_drawer_swipes.py` 均 **PASS**；覆盖决策/材料全宽、无常驻栏、菜单展开与收起、跟手左右滑、遮罩、系统返回、竖向手势隔离和子功能跳转。
- **隐私**：`android:allowBackup=false` 并增加 Android 12+ cloud-backup/device-transfer 数据排除规则；未启用任何出站模型。现阶段对用户始终写明 DONE 仅代表已保存。

## A 本次代码边界

只修改 `app/`。没有更改 B 的提示词、C 的采集、D 的推理判据、公开 schema/fixture、接口④签名及其枚举。需由 D 合并接口变更后再安排跨组联调。
