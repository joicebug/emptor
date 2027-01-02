package com.emptor.engine.chat

import com.emptor.engine.analyze.ModelClient
import com.emptor.engine.store.MaterialStore
import com.emptor.engine.store.SessionStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class AiStructuredExtractorTest {

    @Test
    fun `filters junk names secondhand noise and hallucinated material ids while merging duplicates`() {
        val tmp = Files.createTempDirectory("ai-structured-parse").toFile()
        try {
            val sessions = SessionStore(tmp)
            val materials = MaterialStore(tmp, sessions::exists)
            val extractor = AiStructuredExtractor(
                rootDir = tmp,
                sessions = sessions,
                materials = materials,
                clientProvider = { null },
            )
            val aiJson = """
                ```json
                {
                  "dimensions": ["价格", "容量", "电池", "屏幕"],
                  "ignored_noise_count": 4,
                  "summary_note": "已提纯 1 款主力候选，自动过滤乱码与二手广告",
                  "products": [
                    {
                      "name": "A1nMGss8SdGe92Kx",
                      "price_yuan": 1999,
                      "price_material_id": "mt_0001",
                      "material_ids": ["mt_0001"],
                      "specs": {}
                    },
                    {
                      "name": "小米18跑分成绩曝光",
                      "price_yuan": 2999,
                      "price_material_id": "mt_0001",
                      "material_ids": ["mt_0001"],
                      "specs": {}
                    },
                    {
                      "name": "Redmi Note 17 Pro",
                      "price_yuan": 1599,
                      "price_material_id": "mt_0001",
                      "price_quote": "到手价 ¥1599",
                      "unit_basis_qty": 256,
                      "unit_basis_unit": "GB",
                      "material_ids": ["mt_0001"],
                      "specs": {
                        "容量": {"value": "8GB+256GB", "status": "CAPTURED", "material_id": "mt_0001", "quote": "8GB+256GB"},
                        "电池": {"value": "9000mAh", "status": "CAPTURED", "material_id": "mt_9999_fake", "quote": "伪造材料"},
                        "二手杂项": {"value": "【二手95成新】Apple", "status": "CAPTURED", "material_id": "mt_0001"}
                      }
                    },
                    {
                      "name": "红米 Note 17 Pro",
                      "price_yuan": null,
                      "material_ids": ["mt_0002"],
                      "specs": {
                        "电池": {"value": "9000mAh", "status": "CAPTURED", "material_id": "mt_0002", "quote": "9000mAh 电池"}
                      }
                    }
                  ],
                  "ask_questions": [
                    {"product_name": "Redmi Note 17 Pro", "question": "请问是否全新未拆封并享1年官方质保？", "material_id": "mt_0001"},
                    {"product_name": "Redmi Note 17 Pro", "question": "请问是否全新未拆封并享1年官方质保", "material_id": "mt_0002"}
                  ]
                }
                ```
            """.trimIndent()

            val snap = extractor.parseAndValidate(
                raw = aiJson,
                sessionId = "s_1",
                fingerprint = "fp_1",
                totalMaterials = 5,
                preFilteredNoise = 1,
                validMaterialIds = setOf("mt_0001", "mt_0002"),
            )

            // 乱码与新闻标题被剔除，同款 Redmi / 红米 合并为 1 款
            assertEquals(1, snap.products.size)
            val prod = snap.products.single()
            assertEquals("Redmi Note 17 Pro", prod.name)
            assertEquals(1599.0, prod.priceYuan)
            assertEquals("mt_0001", prod.priceMaterialId)
            assertEquals("8GB+256GB", prod.specs["容量"]?.value)
            assertEquals("CAPTURED", prod.specs["容量"]?.status)
            // 第一条伪造 mt_9999_fake 被拦截，同款归并吸收了第二条真实 mt_0002 的电池值
            assertEquals("9000mAh", prod.specs["电池"]?.value)
            assertEquals("mt_0002", prod.specs["电池"]?.materialId)
            // 二手噪音被拒绝
            assertNull(prod.specs["二手杂项"]?.value)
            // 问题去重生效
            assertEquals(1, snap.askQuestions.size)
            assertFalse(snap.dimensions.contains("价格"))
            assertTrue(snap.dimensions.contains("容量"))
        } finally {
            tmp.deleteRecursively()
        }
    }

    @Test
    fun `extracts readable text from a11y json and caches snapshot by fingerprint`() = runBlocking {
        val tmp = Files.createTempDirectory("ai-structured-cache").toFile()
        try {
            val sessions = SessionStore(tmp)
            val materials = MaterialStore(tmp, sessions::exists)
            val sid = sessions.create("Note17Pro").sessionId
            val a11yJson = """{"root":{"text":"Redmi Note 17 Pro","children":[{"text":"到手价 ¥1599"},{"text":"8GB+256GB"}]}}"""
            val added = materials.stageText(sid, "com.test", a11yJson, "USER_PASTE")

            var calls = 0
            val fakeClient = object : ModelClient {
                override suspend fun extractPoints(viewJson: String, prompt: String): String {
                    calls++
                    assertTrue(viewJson.contains("Redmi Note 17 Pro"))
                    assertFalse(viewJson.contains("\"children\""))
                    return """
                        {
                          "dimensions": ["容量"],
                          "ignored_noise_count": 0,
                          "products": [
                            {
                              "name": "Redmi Note 17 Pro",
                              "price_yuan": 1599,
                              "price_material_id": "${added.materialId}",
                              "material_ids": ["${added.materialId}"],
                              "specs": {
                                "容量": {"value": "8GB+256GB", "status": "CAPTURED", "material_id": "${added.materialId}", "quote": "8GB+256GB"}
                              }
                            }
                          ],
                          "ask_questions": []
                        }
                    """.trimIndent()
                }

                override suspend fun verify(pointsJson: String, sourcesJson: String, prompt: String): String = "{}"
            }

            val extractor = AiStructuredExtractor(
                rootDir = tmp,
                sessions = sessions,
                materials = materials,
                clientProvider = { fakeClient },
                materialTextOf = { id -> if (id == added.materialId) a11yJson else null },
            )

            val first = extractor.extract(sid)
            assertEquals(1, calls)
            assertEquals(1, first.products.size)

            // 第二次同指纹 0ms 命中缓存，不重复调模型
            val second = extractor.extract(sid)
            assertEquals(1, calls)
            assertEquals(first.materialFingerprint, second.materialFingerprint)
            assertNotNull(extractor.loadCached(sid))
            assertFalse(extractor.loadCached(sid)!!.stale)

            // 新增材料后缓存自动标为 stale
            materials.stageText(sid, "com.test", "另一款对比机器 ¥1899", "USER_PASTE")
            assertTrue(extractor.loadCached(sid)!!.stale)
        } finally {
            tmp.deleteRecursively()
        }
    }
}
