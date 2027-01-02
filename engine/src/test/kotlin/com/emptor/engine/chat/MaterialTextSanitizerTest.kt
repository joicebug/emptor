package com.emptor.engine.chat

import com.emptor.engine.api.BuyerTarget
import com.emptor.engine.api.RagChunkType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class MaterialTextSanitizerTest {

    @Test
    fun `strips search bar noise tracking urls and hash filenames while keeping product facts`() {
        val raw = """
            百度一下 用户头像 搜索精选
            svg+xml;base64,PHN2ZyB4bWxucz0iaHR0cDovL3d3dy53My5vcmcvMjAwMC9zdmciIHdpZHRoPSIxNiI+PC9zdmc+
            Redmi Note 17 Pro 苏宁 - 百度 tc?ref=www_iphone&lid=10435475808484128909
            01530c80a020fe6e.png
            【官方旗舰店直降限时秒杀】12+256GB 展示价 ¥1599 支持 7 天无理由退换
        """.trimIndent()
        val clean = MaterialTextSanitizer.sanitizeContent(raw)
        assertFalse(clean.contains("百度一下"))
        assertFalse(clean.contains("svg+xml;base64"))
        assertFalse(clean.contains("PHN2Zy"))
        assertFalse(clean.contains("用户头像"))
        assertFalse(clean.contains("tc?ref="))
        assertFalse(clean.contains("01530c80a020fe6e.png"))
        assertTrue(clean.contains("Redmi Note 17 Pro"))
        assertTrue(clean.contains("¥1599"))
    }

    @Test
    fun `blocks pure noise chunks at rag gate and cleans legacy titles`() {
        val tmp = Files.createTempDirectory("rag-sanitizer-test").toFile()
        try {
            val store = RagKnowledgeStore(tmp)
            store.upsertAll(
                listOf(
                    StoredRagChunk(
                        chunkId = "noise_1",
                        planId = "s1",
                        materialId = "m1",
                        buyerTarget = BuyerTarget.SELF,
                        chunkType = RagChunkType.MATERIAL_RAW,
                        title = "P83test",
                        content = "百度一下 用户头像 搜索精选 百度一下,你就知道 No internet connection",
                        createdAt = 1_700_000_000_000L,
                    ),
                    StoredRagChunk(
                        chunkId = "valid_1",
                        planId = "s2",
                        materialId = "m2",
                        buyerTarget = BuyerTarget.SELF,
                        chunkType = RagChunkType.MATERIAL_RAW,
                        title = "未命名商品会话",
                        content = "Python 周末基础班 ¥299 支持课程回放 30 天，周末直播授课",
                        createdAt = 1_700_000_000_000L,
                    ),
                ),
            )
            val records = store.list()
            assertEquals(1, records.size)
            assertEquals("valid_1", records.first().chunkId)
            assertFalse(records.first().title.contains("未命名"))
            val hits = store.search("Python 回放")
            assertEquals(1, hits.size)
            val telemetry = store.telemetry()
            assertEquals(1, telemetry.blockedNoiseCount)
            assertTrue(telemetry.lastSearchMs >= 0.0)
        } finally {
            tmp.deleteRecursively()
        }
    }
}
