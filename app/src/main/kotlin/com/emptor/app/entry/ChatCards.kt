package com.emptor.app.entry

import android.content.Context
import com.emptor.engine.analyze.HttpModelClient
import com.emptor.engine.analyze.ModelConfig
import com.emptor.engine.config.ModelConfigStore
import com.emptor.engine.api.*
import com.emptor.engine.privacy.Redactor
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject

internal enum class CardKind(val label: String) {
    requirement_bar("需求摘要"), comparison_table("商品对比"), confirmation_card("待确认"),
    checkout_verify("结算核对"), delivery_verify("交付核验"), memory_hint_banner("记忆提醒")
}
internal data class Citation(val label: String, val quote: String, val id: String)
internal data class ChatCard(val kind: CardKind, val facts: List<Citation>, val question: String)
internal data class ChatReply(val lead: String, val cards: List<ChatCard>)

private fun JSONObject.field(key: String, limit: Int): String =
    (get(key) as String).trim().also { require(it.length in 1..limit) }

internal fun decodeCards(raw: String, sources: Map<String,String>): ChatReply {
    require(raw.length <= 32000)
    val root = JSONObject(raw)
    require(root.getString("schema_version") == "v4-cards-1")
    val array = root.getJSONArray("cards")
    require(array.length() in 1..6)
    val cards = List(array.length()) { i ->
        val obj = array.getJSONObject(i)
        val kind = CardKind.valueOf(obj.getString("card_type"))
        val items = obj.getJSONArray("items")
        require(items.length() in 1..6)
        val facts = List(items.length()) { j ->
            val item = items.getJSONObject(j)
            val id = item.field("material_id",128)
            val quote = item.field("quote",160)
            require(sources.getValue(id).contains(quote))
            Citation(item.field("label",32), quote, id)
        }
        ChatCard(kind, facts, if(kind == CardKind.confirmation_card) obj.field("ask_text",180) else "")
    }
    require(cards.distinctBy { it.kind }.size == cards.size)
    return ChatReply(root.field("reply_lead",180), cards)
}

internal suspend fun generateCards(context: Context, engine: EngineApi, session: String, ids: List<String>) =
    withContext(Dispatchers.IO) {
        val config = ModelConfigStore(context).load()?.takeIf { it.runtimeValid() }
            ?: ModelConfig.fromBuildConfig()?.takeIf { it.runtimeValid() }
            ?: error("model")
        fun available() = (engine.getMaterials(session) as? EngineResult.Ok)?.data.orEmpty()
            .filter { it.state != "DELETED" }.associateBy { it.materialId }
        val owned = available()
        val sources = ids.associateWith { id ->
            val material = owned.getValue(id)
            val text = if (material.kind == "TEXT") (engine.getMaterialText(id) as? EngineResult.Ok)?.data
                else (engine.getMaterialLines(id) as? EngineResult.Ok)?.data?.lines?.joinToString("\n") { it.text }
            Redactor.redact(text.orEmpty().take(4000)).also { require(it.isNotBlank()) }
        }
        val input = JSONArray()
        sources.forEach { (id, text) -> input.put(JSONObject().put("material_id",id).put("text",text)) }
        val prompt = context.assets.open("chat_cards.md").bufferedReader().use { it.readText() }
        val raw = HttpModelClient(config).insight(input.toString(),prompt)
        require(available().keys.containsAll(ids))
        decodeCards(raw,sources)
    }
