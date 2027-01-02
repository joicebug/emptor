# 交易有据 v4.0 · 前端会话交互改版说明（给 A · 定稿）

> 日期：2026-12-26 · 适用分支：`v4.0`  
> 状态：**D 侧前置接口与字段已全部冻结并落地**，A 拉取最新 `v4.0` 后即可零阻塞按本文施工。

---

## 1. 改版核心流程（已与产品拍板定稿）

### 解决什么问题

此前在主聊天页说“我想买一个人体工学椅”后，系统在主聊天页直接问条件并弹「新建会话」按钮；用户继续在主聊天页回答条件时，系统又弹一次「新建会话」，导致重复建会话。

### 定稿交互（4 步闭环）

> **用户在主聊天页提出「我想买某某东西」 → 后端直接自动建立一个该商品的「专属聊天会话」（同步出现在聊天侧栏目录与交易目录） → 主聊天页只回一句简短提示 + 一张功能卡片「已为你建立『人体工学椅』聊天会话 · 点击进入」 → 用户点卡片进入该专属聊天会话，在里面进行「AI 问、用户答」的多轮需求明确，条件明确后再去自动采集刷商品页与出对比卡。**

```mermaid
flowchart LR
    A["1. 全局主聊天页 (GlobalPage)<br/>用户: 我想买一个人体工学椅"] --> B["2. D 侧一步自动完成<br/>创建聊天会话 + 写入初始需求<br/>+ 预生成 AI 第一轮追问"]
    B --> C["3. 主聊天页展示功能卡片<br/>「已为你建立『人体工学椅』聊天会话」<br/>[进入聊天会话 ›]"]
    C --> |"点击卡片进入"| D["4. 『人体工学椅』专属聊天会话<br/>AI 提问 <-> 用户回答（sendSessionChat）<br/>实时更新顶栏需求摘要 -> 自动采集 / 出 6 类卡片"]
    SIDE["侧栏「聊天目录」/ 底部「交易目录」"] --> |"点击『人体工学椅』随时回到同一会话"| D
```

| 场景 | 主聊天页 (`GlobalPage`) | 专属聊天会话页 (`TradeDialogueScreen`) |
| --- | --- | --- |
| **定位** | 跨会话 RAG 查历史 + 发起新购物的总入口 | 单个购物计划的唯一多轮聊天空间（AI 问、用户答 + 收料出卡） |
| **说“我想买人体工学椅”** | 后端自动建好会话，主聊天页**不追问条件**，只弹**「已为你建立『人体工学椅』聊天会话」**跳转卡 | 一点进去就已经摆好了用户首句 + AI 第一轮追问，直接继续答 |
| **补充预算/腰托等条件** | 不应在主聊天页补充（用户已进专属会话） | 在专属聊天会话里持续一问一答，顶部需求摘要自动刷新，**永不再弹新建会话** |
| **退回主聊天页再点卡片** | 卡片天生绑定 `sessionId`，永远跳回同一个已建会话，**绝不建重** | 历史对话、需求摘要、已采材料重启不丢 |

---

## 2. 统一冻结的前后端接口与字段（D 已落地，一字不差）

所有类型均位于 `com.emptor.engine.api`（[ChatModels.kt](../../engine/src/main/kotlin/com/emptor/engine/api/ChatModels.kt)、[EngineApi.kt](../../engine/src/main/kotlin/com/emptor/engine/api/EngineApi.kt)），A 侧**只依赖 `com.emptor.engine.api.*`**，禁止直调模型或读写引擎文件。

### 2.1 主聊天页返回：新增 `CreatedSessionCard`

```kotlin
/** 主聊天页自动建立专属聊天会话后返回的功能卡片（持久化在 global_chat.json，重启不丢） */
data class CreatedSessionCard(
    val sessionId: String,
    val title: String,
    val preview: String = "", // AI 在新会话里已准备好的第一轮追问预览
)

data class GlobalChatAnswer(
    val text: String,
    val sources: List<GlobalChatSource>,
    val usedModel: Boolean = false,
    val suggestedPlan: SuggestedPlan? = null, // 兼容保留字段，新流程优先渲染 createdSession
    val createdSession: CreatedSessionCard? = null,
)
```

- 前端收到 `answer.createdSession != null` 时：
  1. 立刻调用 `sessions.refreshHistory()`，保证侧栏「聊天目录」和底部「交易目录」同步出现这条新会话；
  2. 渲染玻璃卡片：**「已为你建立「${card.title}」聊天会话」** + 预览文案 + **「进入聊天会话 ›」**按钮；
  3. 点击按钮直接进入该 `card.sessionId` 对应的专属聊天会话页。

### 2.2 专属聊天会话页：新增 2 个核心接口与 2 个数据类

```kotlin
object SessionChatRole {
    const val USER = "USER"
    const val ASSISTANT = "ASSISTANT"
}

/** 单会话内的一条多轮对话记录（持久化在本地，删会话时级联清理） */
data class SessionChatMessage(
    val msgId: String,
    val sessionId: String,
    val role: String, // SessionChatRole.USER / SessionChatRole.ASSISTANT
    val text: String,
    val createdAt: Long = 0L,
)

/** 单会话内用户回答后，引擎返回的 AI 下一轮追问 + 已自动落盘的最新 Intent */
data class SessionChatReply(
    val message: SessionChatMessage,
    val updatedIntent: Intent? = null,
    val readyForCapture: Boolean = false, // true 表示预算/关键条件已较明确，可高亮引导“去开启自动采集”
)

// EngineApi 新增方法：
fun listSessionChatHistory(sessionId: String): EngineResult<List<SessionChatMessage>>

suspend fun sendSessionChat(
    sessionId: String,
    userMessage: String,
    buyerTarget: String = BuyerTarget.SELF,
): EngineResult<SessionChatReply>
```

---

## 3. A 侧前端施工清单（按文件）

1. **主聊天页与侧栏目录**（`GlobalPage.kt`、`DecisionApp.kt`、`AppNavigator.kt`）
   - `GlobalPage` 收到 `answer.createdSession` 时，渲染「已为你建立『XXX』聊天会话」功能卡片并刷新 `sessions.refreshHistory()`；
   - 点击卡片、或点击侧栏抽屉「我的会话」里的任意会话，**直接进入该 `sessionId` 的专属聊天会话页**（建议在 `AppNavigator` 补一个 `openSessionChat(id)` 或保证从聊天入口点返回时顺滑回到 `MainTab.CHAT`，同时同步 `DecisionNavigationTest`）；
   - 点击侧栏右下角「＋ 新聊天」回到全局主聊天页。
2. **把单会话页升级为真正的「专属聊天会话页」**（`TradeDialogueScreen.kt`、`GlassChat.kt`）
   - 进入页面时自动调 `engine.listSessionChatHistory(sessionId)` 拉取历史气泡（一进来就能看到用户首句“我想买一个人体工学椅”和 AI 已经发出的第一轮提问）；
   - **纯文字 / 语音发送**：改为调用 `engine.sendSessionChat(sessionId, text, buyerTarget)`，把用户气泡与 AI 追问气泡追加到对话流，并用返回的 `updatedIntent` 实时刷新顶栏需求摘要条（`requirement_bar`）；
   - 当 `reply.readyForCapture == true` 时，在气泡下方给出轻量快捷按钮**「去开启自动采集刷商品 ›」**（跳转 `onCapture`）；
   - 若用户确实要手动粘贴一段商家文字原文当材料，收进 `＋` 附件面板里的「粘贴原文材料」入口，不与正常对话发送混淆；
   - 保留已接好的多图/自动采集材料展示与 `OutputCards`（一键多模态生成 6 类卡片 + 异步公开参数补查 + RAG 记忆撤销）。
3. **保持共用组件不回退**（`GlassChat.kt`）
   - 保留 `Composer` 单一固定 `BasicTextField`（防键盘闪退）与端内通用录音转写（🎙 `VoiceRecorder` + `engine.transcribeAudio`），全局聊天页与专属聊天会话页共用。

---

## 4. 联调验收标准（平板 4 步走通）

1. **主聊天页一句自动建会话**：打字或点 🎙 说“我想买一个人体工学椅”并发送 → 主聊天页显示「已为你建立『人体工学椅』聊天会话」卡片，侧栏聊天目录与交易目录同步出现「人体工学椅」；
2. **点卡片直达专属聊天会话**：点击卡片进入 → 立刻看到首句“我想买一个人体工学椅”与 AI 的第一轮追问（问预算、身高/腰托等关键条件），不是空白页；
3. **专属会话内一问一答不建重**：在专属页继续回答“预算 1500，身高 175，要独立腰托” → AI 持续回应并自动把顶栏需求摘要更新为 `预算 ≤ CNY 1500 · 独立腰托`，高亮「去开启自动采集 ›」，全程不再弹出新建会话；
4. **回访与重启一致**：退回主聊天页再次点原卡片、或杀后台重启后点侧栏「人体工学椅」，都回到同一个专属聊天会话，对话记录、需求摘要与材料全部完整保留。

---

## 5. 2026-12-29 v2 增补定稿（雾松青悬浮玻璃 + 两阶段起手参考 + 三大 Tab 定位）

1. **视觉与动效体系（「雾松青 · 悬浮玻璃 v2」）**
   - 保留现有 `emptor_logo` 不换；全站图标瘦身至 `17–18dp / 1.55dp` 纤细线性矢量；
   - 主色为低饱和雾松青（`#245548` / 淡雾底 `#EAF2EE`），缺点与警示采用哑光陶土（`#A44D34` / 淡底 `#FBF2EE`），画布为微雾纸白（`#FAFBFA`）；
   - 底部改为**居中孤岛式悬浮白玻璃 3 图标 Dock（纯图标去文字）**，带弹性滑动雾松青指示胶囊与实心/线性双态区分。
2. **三大底栏 Tab 新分工**
   - **Tab 1（聊天）**：全局对话首页（顶栏悬浮 `☰` + 右侧双图标胶囊 `本人/隔离 | 地球` + 弹性状态微提示）与专属商品聊天页；
   - **Tab 2（材料分类）**：**按各个会话分别分类展示采集回来的材料库**（每张悬浮白玻璃卡列出该会话的真实材料件数、待问微标与最近 3 份材料缩略摘要，支持搜索与快捷新建）；
   - **Tab 3（我的 / 个性化与设置）**：以用户专属个性化为主（顶部「个人记忆 RAG」悬浮核心卡、授权条数与偏好标签、已购履约核验），下方收束模型配置（在线状态点 + 模型名）、自动读屏一键开关、隐私与关于。
3. **专属会话两阶段解耦（`① 起手参考` / `② 有据终审`）**
   - 扩展 `SessionChatMessage` 与 `SessionChatReply`（保持 `EngineApi` 冻结方法集不变）：新增 `searchKeywords: List<String>` 与 `referenceModels: List<ReferenceModelHint>`；
   - **`① 起手参考`**：默认展示精准搜索词条（一键复制搜词 + 开启自动采集）；可折叠展开 2–3 款参考起点卡，**强制同时包含「待核验」微签、哑光陶土「缺点」警示框、实采核验点、原文出处说明，以及「复制 / 带词去采集」双图标钮**（引擎端硬过滤缺少 `drawbacks` 的条目）；
   - **`② 有据终审`**：紧凑材料进度胶囊 + 分批待发多模态对比卡 + 精简待问清单卡（右下角保留纯图标圆钮「查看依据」「复制问法」）。

### 2026-12-30 联动与质感精修增补（合入 `origin/4.0` + 雾松青日夜样板对齐）

1. **会话页两阶段滑块、单行需求胶囊与 6 大专属组件（`TradeDialogueScreen.kt` + `CeramicCards.kt` + `ParameterPanel.kt`）**：
   - 顶部需求条升级为单行瓷釉胶囊条（`本人 · 预算 ...  编辑`），两阶段切换为「**① 聊天与参数 ↔ ② 有据终审**」弹性滑动炭黑胶囊；
   - `OutputCards` 全面升级为 6 套专属瓷釉卡片（需求摘要、商品对比双列大号价格+查看原图胶囊、待确认双白胶囊、结算核对左白右黑双胶囊、交付核验左右大号对照+淡珊瑚差异徽章、记忆提醒三联白胶囊），并在顶部集成「自动采集开关 + 待发送 N 张 + 右上角 `×` 可删截图缩略卡片横排（经冻结的 `getAnchorImage` 安全解码）」；
   - 会话内关注参数联动与引擎 `【参数核对】` 报价隔离通道完整保留。
2. **材料分类页精修（`SessionDirectoryScreen.kt`）**：
   - 保留待确认优先置顶、商品直达查看参数与已结束会话折叠；
   - 顶部重要待确认与剩余数量整合为单行淡珊瑚告警条（左侧 `Mark.Warn` + 右侧 `+N` 瓷白角标）；商品子行采用纯白 `0.8dp` 银边瓷釉子卡（`ceramicSubcard(15)` + 清晰小图标）；底部「全部 N 件商品」与「进入会话与对比 ›」合并为顶部分割线下的单行左右对齐底栏。
3. **商品参数详情页收口（`ProductDirectoryScreens.kt`）**：
   - 修复加载态与空态重叠提示；操作按钮整理为轻盈水平滚动瓷釉胶囊条；下半屏「依据材料逐项核对」归纳项统一装入 L1 瓷釉主卡 + L2 嵌入式槽位。
4. **「我的」页、底栏与新手指南极简瓷白炭黑化（`MyScreen.kt` / `BottomDock.kt` / `UserGuideDialog.kt`）**：
   - 底部瓷釉浮岛 3 Tab 补充极简双字标签（`聊天 / 材料 / 我的`）；「我的」页配置 `Mark.Moon` / `Mark.Sun` / `Mark.Book` / `Mark.Box` 专属矢量图标，将深色黑曜模式统一为行内 Switch，新手使用指南全面适配瓷白炭黑日夜双色并沿用原手提袋放大镜 Logo。
5. **精简入口、折叠读屏页与 `design-studio` 几何/Token 收口（`GlobalPage.kt` / `ManualCaptureScreen.kt` / `GlassChat.kt` / `BottomDock.kt`）**：
   - 全局页「进入会话 ›」入口收束为单行同心圆角卡（`24dp = 12dp + 12dp`），附按压回弹；
   - 读屏页（`ManualCaptureScreen`）保留可折叠「购物应用」手风琴与空统计隐藏，顶部状态卡新增「图标 + 语义文字」徽章（待授权 / 已就绪 / 读取中），全页收束为一屏单炭黑主按钮与语义 `Mono` Token（零裸色）；
   - `Modifier.glass()` 去除多段绿灰斜光，底栏去除径向白光斑，保留 `snap/spring` 拖拽跟手与释放回弹，切夜间模式时底栏激活项瞬间同步月白无闪黑。
6. **2027-01-02 省赛全套交互升级与防脏文本收口**：
   - 材料页（Tab 2）点进会话直达新版 `TradeDialogueScreen`（已有材料自动落在「② 有据终审」），不再跳转旧 v3 表单页；
   - 会话内新增 **0ms 预算滑块本地复算**、对比卡 **「实付总价 / 折合单价」切换与红绿灯微符**、**3 步真实推理微进度**、**一键合并多问发客服**、**「替爸妈把关」大字护眼 + TTS 语音播报**；
   - 原图预览（`FullImageViewer`）自动平滑缩放居中定位 `bbox` 高亮并显示本机来源标；交付核验与履约详情支持一键导出端侧 Canvas 脱敏「个人消费核对单」长图；
   - 读屏常驻通知附带「随身待核摘要 + 复制待问」快捷操作；「我的 → 数据与隐私」升级为「数据与隐私透明仪 & 性能看板」（实时 KPI + 出站脱敏对照窗 + 四层防脏文本拦截状态）。
7. **2027-01-02 晚实测整改（零 JSON 参数、两阶段真分屏与极简瓷白交易条件页）**：
   - 修复参数值裸露 `A11Y_TREE` JSON 与 `Web View` 脏分组；缺项 A 类公开规格自动联网查证并展示为带可复制引用出处的真实规格；
   - 修复①/②两 Tab 顶部重复渲染旧参数列表的问题，切 Tab 自动回顶：**① 需求对话**纯净少字，**② 有据终审** 1:1 呈现 2 列并排瓷釉商品对比卡 + 0ms 预算滑块 + 合并问法卡；
   - `JourneyIntentScreen` 重绘为极净瓷白快选预算与标签化硬条件页，`GlobalPage` 空态与来源卡对齐样板极简构图。
