package com.emptor.app.entry

import com.emptor.app.EmptorApplication
import com.emptor.engine.api.BuyerTarget
import com.emptor.engine.api.EngineResult
import com.emptor.engine.api.GlobalChatAnswer
import com.emptor.engine.api.GlobalChatSource
import com.emptor.engine.api.GlobalChatTurn

internal typealias ChatSource = GlobalChatSource
internal typealias GlobalAnswer = GlobalChatAnswer

internal suspend fun askGlobal(
    app: EmptorApplication,
    question: String,
    previous: String,
    online: Boolean,
    buyerTarget: String = BuyerTarget.SELF,
): GlobalAnswer = when (val res = app.engine.askGlobalChat(question, previous, online, buyerTarget)) {
    is EngineResult.Ok -> res.data
    is EngineResult.Err -> GlobalAnswer(
        text = res.message.ifBlank { "读取失败，请稍后重试。" },
        sources = emptyList(),
        usedModel = false,
    )
}

internal fun loadGlobalHistory(app: EmptorApplication): List<GlobalChatTurn> =
    (app.engine.listGlobalChatHistory() as? EngineResult.Ok)?.data.orEmpty()

internal fun clearGlobalHistory(app: EmptorApplication) {
    app.engine.clearGlobalChatHistory()
}
