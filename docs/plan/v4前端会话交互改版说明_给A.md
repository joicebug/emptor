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
