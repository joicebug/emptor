package com.emptor.app.domain

import android.content.Context

/** Local-only editable text. Pending submitted batches remain owned by PendingMaterialStore. */
interface TransactionDraftStore {
    fun read(sessionId: String?): String
    fun write(sessionId: String?, text: String)
    fun clearIfEqual(sessionId: String?, text: String) {
        if (read(sessionId) == text) write(sessionId, "")
    }
}

class PrivateTransactionDraftStore(context: Context) : TransactionDraftStore {
    private val prefs = context.applicationContext.getSharedPreferences("emptor_text_drafts_v1", Context.MODE_PRIVATE)
    private fun key(id: String?) = if (id == null) "unassigned" else "session:" + id
    override fun read(sessionId: String?): String = prefs.getString(key(sessionId), "").orEmpty()
    override fun write(sessionId: String?, text: String) {
        val edit = prefs.edit()
        if (text.isEmpty()) edit.remove(key(sessionId)) else edit.putString(key(sessionId), text)
        edit.apply()
    }
}

class MemoryTransactionDraftStore : TransactionDraftStore {
    private val drafts = mutableMapOf<String?, String>()
    override fun read(sessionId: String?): String = drafts[sessionId].orEmpty()
    override fun write(sessionId: String?, text: String) {
        if (text.isEmpty()) drafts.remove(sessionId) else drafts[sessionId] = text
    }
}
