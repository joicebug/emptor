package com.emptor.app.entry

import com.emptor.engine.api.BuyerTarget
import com.emptor.engine.api.ChatCard
import com.emptor.engine.api.ChatCardKind
import com.emptor.engine.api.ChatCitation
import com.emptor.engine.api.ChatReply
import com.emptor.engine.api.EngineApi
import com.emptor.engine.api.EngineResult
import com.emptor.engine.api.SpecPatchEvent
import com.emptor.engine.api.WebSpecLookupRequest

/** 兼容既有引用名；类型定义全部归属 D 侧 `com.emptor.engine.api`。 */
internal typealias CardKind = ChatCardKind
internal typealias Citation = ChatCitation

internal suspend fun generateCards(
    engine: EngineApi,
    session: String,
    ids: List<String>,
    buyerTarget: String = BuyerTarget.SELF,
): EngineResult<ChatReply> = engine.generateChatCards(session, ids, buyerTarget)

internal suspend fun lookupMissingSpecs(
    engine: EngineApi,
    session: String,
    requests: List<WebSpecLookupRequest>,
): List<SpecPatchEvent> =
    (engine.lookupMissingSpecs(session, requests) as? EngineResult.Ok)?.data.orEmpty()
