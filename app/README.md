# app · A 的工作区

把判断变成能看懂的东西：首屏「还有 N 件事没确认」、详情页、点开原文高亮，以及用户选图 / 分享 / 粘贴的入口。

**A 只读不改。** 不直接读数据库，不触发分析，不自己编状态。

## 页面

| 页面 | 数据 | 要点 |
|---|---|---|
| 首屏 | `getSessionSummary(sessionId)` | 未确认条数 + 每条一句话 + 可直接发送的问法；`has_more=true` 时显示「查看全部 N 条」，默认只展开前 3 条 |
| 详情 | `getPointDetail(pointId)` | 结论 + 三条以内出处；每条出处可点回原文 |
| 原文高亮 | `getAnchorImage(materialId, box?)` | 2 秒内看到高亮框；TEXT 材料没有坐标，按 quote 字符串定位，`rect` 为 null |
| 送料入口 | `submitMaterials(sessionId, items)` | 分享 / 选图 / 粘贴三条路径都塞进 `SubmitItem{kind, uri?, text?, trigger}`；落盘是 D 的事 |
| 确认动作 | `recordAction(pointId, action)` | 确认 / 跳过 / 误报 / 补充；调完用返回的 `ConfirmPoint` 刷新，A 不自己改状态 |

## 错误怎么接

所有接口返回 `EngineResult<T>`：`Ok(data)` 直接用，`Err(code, message)` 切到 `ERROR` 态。

- `E_NOT_FOUND` → 「这条记录不在了」＋ 返回首屏；`E_NO_IMAGE` → 「这是纯文本材料」；`E_TOO_LARGE` → 「这张图太大，换一张或压缩后重试」。
- 送料后先看 `jobId`，用 `getJobStatus` 轮询：`RUNNING` 显示进度，`FAILED` 按 `error` 给重试。
- 不把 `code` 直接甩给用户；文案归 A，措辞红线见 `docs/plan/项目约定.docx` §8。

## 四个状态，不许自创第五个

`LOADING`（读盘中）/ `EMPTY`（没有待确认，给结论不空白）/ `ERROR`（给重试与「材料还在」的说明）/ `READY`。

- 校验后一条不剩也要给结论：「本次未发现需要确认的问题」＋ 可回看材料。
- 不用骨架屏冒充内容；空态与错误态文案分开写。

## 目录

```text
app/src/main/kotlin/com/emptor/app/
  ui/    HomeScreen.kt  PointDetailScreen.kt  HighlightBox.kt
  entry/ EntryPoint.kt   分享 / 选图 / 粘贴三条入口
```

界面用 Jetpack Compose，`minSdk 29`；列表用 `LazyColumn`。四模块骨架（含 `:app` 的 `build.gradle.kts`、Manifest、`MainActivity` / `ShareReceiverActivity` 占位）已由 D 建好，见 `docs/plan/工程初始化.md`；本机没有 SDK，构建与装机在你这边跑（§8 第 1–3 条归 A）。

## 首日任务（半天）

1. 读 `contracts/fixtures/used-camera/summaries/ready.json` 与 `empty.json`，把首屏画出来（**不接 D 也能画**）。
2. 画详情页与高亮：用 `confirm_points.json` 的三条 + `images/mt_0001.png`、`images/mt_0002.png` 验框位。
3. 三个入口先写空实现，把「用户选了什么」交给 `submitMaterials` 的形状定下来。
4. 与 D 对齐四态与空态文案。

## 验收

- 拿 fixture 的三条确认点，首屏 3 秒内能说清「一共几件事、先问哪件」。
- 点任一条，能看到结论、出处、以及一句能直接复制发出去的话。
- 点出处，高亮框落在原文那一行上（允许 1–2 像素误差，不允许框错段）。
- 断网、空会话、校验全丢三种情况都有像样的界面。

## 不做

- 不读数据库、不调模型、不自己算风险分。
- 不改 `ConfirmPoint` 任何字段；觉得缺字段，提给 D 改接口④。
- 不把「证据包」放到首屏当卖点——它是后台能力。

## 依赖谁

| 依赖 | 谁给 | 什么时候 |
|---|---|---|
| 九个接口与状态枚举 | D（`engine/api/EngineApi.kt`） | 首日先给内存版 |
| 高亮底图 | D（`getAnchorImage`）/ fixture | 已有占位图 |
| 送料后的落盘 | D（自己实现，不调 C 的类） | 第一周内 |