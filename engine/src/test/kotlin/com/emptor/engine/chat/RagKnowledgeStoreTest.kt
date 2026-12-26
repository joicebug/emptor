package com.emptor.engine.chat

import com.emptor.engine.api.BuyerTarget
import com.emptor.engine.api.GlobalChatAnswer
import com.emptor.engine.api.GlobalChatSource
import com.emptor.engine.api.GlobalChatTurn
import com.emptor.engine.api.RagChunkType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RagKnowledgeStoreTest {
    @Test fun unreadableHistoryCannotBeOverwrittenByAppending() {
        val root = tmp.newFolder("broken")
        val store = RagKnowledgeStore(root)
        val message = com.emptor.engine.api.SessionChatMessage("m1", "a", "USER", "预算500")
        store.appendSessionMessages("a", listOf(message))
        val file = root.resolve("rag/session_chats/a.json")
        val valid = file.readText()
        file.writeText("{")
        assertTrue(runCatching { store.loadSessionChat("a") }.isFailure)
        assertTrue(runCatching { store.appendSessionMessages("a", listOf(message)) }.isFailure)
        assertEquals("{", file.readText())
        file.writeText(valid)
        assertEquals("m1", store.loadSessionChat("a").single().msgId)
    }


    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun hybridSearchRespectsBuyerTargetAndRevocation() {
        val store = RagKnowledgeStore(tmp.newFolder("rag"))
        store.upsertAll(
            listOf(
                StoredRagChunk(
                    chunkId = "c_self",
                    planId = "s1",
                    materialId = "m1",
                    buyerTarget = BuyerTarget.SELF,
                    chunkType = RagChunkType.USER_MEMORY,
                    title = "Python 网课经验",
                    content = "上次直播课承诺回放30天实际只有7天，买网课先问回放期限和起算日",
                    embedding = listOf(1f, 0f, 0f),
                    authorized = true,
                    createdAt = 100L,
                ),
                StoredRagChunk(
                    chunkId = "c_other",
                    planId = "s2",
                    materialId = "m2",
                    buyerTarget = BuyerTarget.OTHER,
                    chunkType = RagChunkType.MATERIAL_RAW,
                    title = "给朋友选网课",
                    content = "朋友想买直播课回放期限180天",
                    embedding = listOf(0.9f, 0.1f, 0f),
                    authorized = true,
                    createdAt = 200L,
                ),
            ),
        )

        // 本人模式命中本人记忆，不混入替他人记录
        val selfHits = store.search(
            query = "直播课 回放期限",
            buyerTarget = BuyerTarget.SELF,
            queryEmbedding = listOf(1f, 0f, 0f),
        )
        assertEquals(listOf("c_self"), selfHits.map { it.chunk.chunkId })

        // 切「替他人买」立即隔离本人记忆
        val otherHits = store.search(
            query = "直播课 回放期限",
            buyerTarget = BuyerTarget.OTHER,
        )
        assertEquals(listOf("c_other"), otherHits.map { it.chunk.chunkId })

        // 撤销授权后立即归零，且后续重复同步 upsert 不会擅自恢复授权
        val revoked = store.setAuthorized("c_self", false)
        assertFalse(revoked.authorized)
        assertTrue(store.search(query = "直播课 回放期限", buyerTarget = BuyerTarget.SELF).isEmpty())

        store.upsert(
            StoredRagChunk(
                chunkId = "c_self",
                planId = "s1",
                materialId = "m1",
                buyerTarget = BuyerTarget.SELF,
                chunkType = RagChunkType.USER_MEMORY,
                title = "Python 网课经验",
                content = "更新正文不应恢复撤销状态",
                authorized = true,
                createdAt = 300L,
            ),
        )
        assertTrue(store.search(query = "恢复撤销", buyerTarget = BuyerTarget.SELF).isEmpty())
    }

    @Test
    fun globalChatHistoryPersistsAcrossReopen() {
        val dir = tmp.newFolder("rag-history")
        val first = RagKnowledgeStore(dir)
        first.appendGlobalTurn(
            GlobalChatTurn(
                turnId = "t1",
                question = "上次网课多少钱？",
                answer = GlobalChatAnswer(
                    text = "上次基础班实付 299 元。",
                    sources = listOf(GlobalChatSource("s1", "Python 网课", "实付 299 元", "c1", RagChunkType.PURCHASE_FACT)),
                    usedModel = true,
                ),
                buyerTarget = BuyerTarget.SELF,
                createdAt = 1000L,
            ),
        )

        val reopened = RagKnowledgeStore(dir)
        val loaded = reopened.loadGlobalHistory()
        assertEquals(1, loaded.size)
        assertEquals("上次网课多少钱？", loaded.single().question)
        assertEquals("上次基础班实付 299 元。", loaded.single().answer.text)
        assertTrue(loaded.single().answer.usedModel)

        reopened.clearGlobalHistory()
        assertTrue(reopened.loadGlobalHistory().isEmpty())
    }
}
