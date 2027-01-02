package com.emptor.engine.chat

import com.emptor.engine.analyze.ModelClient
import com.emptor.engine.store.MaterialStore
import com.emptor.engine.store.SessionStore
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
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

    @Test
    fun `incremental merge preserves existing 3 products and appends 4th product using only new materials`() = runBlocking {
        val tmp = Files.createTempDirectory("ai-incremental-merge").toFile()
        try {
            val sessions = SessionStore(tmp)
            val materials = MaterialStore(tmp, sessions::exists)
            val sid = sessions.create("换新手机").sessionId
            val m1 = materials.stageText(sid, "com.test", "Redmi Note 17 Pro ¥1784 8GB+512GB", "USER_PASTE")
            val m2 = materials.stageText(sid, "com.test", "荣耀 X70 ¥2498 12GB+512GB", "USER_PASTE")
            val m3 = materials.stageText(sid, "com.test", "iQOO Z10 Turbo ¥1999 12GB+256GB", "USER_PASTE")
            val textMap = mutableMapOf(
                m1.materialId to "Redmi Note 17 Pro ¥1784 8GB+512GB",
                m2.materialId to "荣耀 X70 ¥2498 12GB+512GB",
                m3.materialId to "iQOO Z10 Turbo ¥1999 12GB+256GB",
            )

            var capturedIncrementalPayload = ""
            var capturedIncrementalPrompt = ""
            var callCount = 0
            val fakeClient = object : ModelClient {
                override suspend fun extractPoints(viewJson: String, prompt: String): String {
                    callCount++
                    return if (callCount == 1) {
                        """
                        {
                          "dimensions": ["容量"],
                          "ignored_noise_count": 0,
                          "products": [
                            {"name": "Redmi Note 17 Pro", "price_yuan": 1784, "price_material_id": "${m1.materialId}", "material_ids": ["${m1.materialId}"], "specs": {"容量": {"value": "8GB+512GB", "status": "CAPTURED", "material_id": "${m1.materialId}", "quote": "8GB+512GB"}}},
                            {"name": "荣耀 X70", "price_yuan": 2498, "price_material_id": "${m2.materialId}", "material_ids": ["${m2.materialId}"], "specs": {"容量": {"value": "12GB+512GB", "status": "CAPTURED", "material_id": "${m2.materialId}", "quote": "12GB+512GB"}}},
                            {"name": "iQOO Z10 Turbo", "price_yuan": 1999, "price_material_id": "${m3.materialId}", "material_ids": ["${m3.materialId}"], "specs": {"容量": {"value": "12GB+256GB", "status": "CAPTURED", "material_id": "${m3.materialId}", "quote": "12GB+256GB"}}}
                          ],
                          "ask_questions": []
                        }
                        """.trimIndent()
                    } else {
                        capturedIncrementalPayload = viewJson
                        capturedIncrementalPrompt = prompt
                        val obj = org.json.JSONObject(viewJson)
                        val newMatId = obj.getJSONArray("new_materials").let { arr ->
                            (0 until arr.length()).map { arr.getJSONObject(it) }
                                .first { it.getString("content").contains("一加 Ace") }
                                .getString("material_id")
                        }
                        """
                        {
                          "dimensions": ["容量"],
                          "ignored_noise_count": 1,
                          "products": [
                            {"name": "Redmi Note 17 Pro", "price_yuan": 1784, "price_material_id": "${m1.materialId}", "material_ids": ["${m1.materialId}"], "specs": {"容量": {"value": "8GB+512GB", "status": "CAPTURED", "material_id": "${m1.materialId}", "quote": "8GB+512GB"}}},
                            {"name": "荣耀 X70", "price_yuan": 2498, "price_material_id": "${m2.materialId}", "material_ids": ["${m2.materialId}"], "specs": {"容量": {"value": "12GB+512GB", "status": "CAPTURED", "material_id": "${m2.materialId}", "quote": "12GB+512GB"}}},
                            {"name": "iQOO Z10 Turbo", "price_yuan": 1999, "price_material_id": "${m3.materialId}", "material_ids": ["${m3.materialId}"], "specs": {"容量": {"value": "12GB+256GB", "status": "CAPTURED", "material_id": "${m3.materialId}", "quote": "12GB+256GB"}}},
                            {"name": "一加 Ace 5", "price_yuan": 2299, "price_material_id": "$newMatId", "material_ids": ["$newMatId"], "specs": {"容量": {"value": "16GB+512GB", "status": "CAPTURED", "material_id": "$newMatId", "quote": "16GB+512GB"}}}
                          ],
                          "ask_questions": []
                        }
                        """.trimIndent()
                    }
                }

                override suspend fun verify(pointsJson: String, sourcesJson: String, prompt: String): String = "{}"
            }

            val extractor = AiStructuredExtractor(
                rootDir = tmp,
                sessions = sessions,
                materials = materials,
                clientProvider = { fakeClient },
                materialTextOf = { id -> textMap[id] },
            )

            val first = extractor.extract(sid)
            assertEquals(3, first.products.size)
            assertEquals(3, first.processedMaterialIds.size)

            val m4 = materials.stageText(sid, "com.test", "一加 Ace 5 到手价 ¥2299 16GB+512GB", "USER_PASTE")
            val mNoise = materials.stageText(sid, "com.test", "百度一下 搜索精选", "USER_PASTE")
            textMap[m4.materialId] = "一加 Ace 5 到手价 ¥2299 16GB+512GB"
            textMap[mNoise.materialId] = "百度一下 搜索精选"

            val merged = extractor.extract(sid)
            assertEquals(2, callCount)
            assertTrue(capturedIncrementalPrompt.contains("增量合并"))

            val reqObj = org.json.JSONObject(capturedIncrementalPayload)
            assertEquals(3, reqObj.getJSONArray("existing_products").length())
            val newMatArr = reqObj.getJSONArray("new_materials")
            val newMatIds = (0 until newMatArr.length()).map { newMatArr.getJSONObject(it).getString("material_id") }
            // 仅传新增材料，绝不重复发送前 3 款旧材料全文
            assertTrue(newMatIds.contains(m4.materialId))
            assertFalse(newMatIds.contains(m1.materialId))
            assertFalse(newMatIds.contains(m2.materialId))
            assertFalse(newMatIds.contains(m3.materialId))

            assertEquals(4, merged.products.size)
            assertEquals(setOf("Redmi Note 17 Pro", "荣耀 X70", "iQOO Z10 Turbo", "一加 Ace 5"), merged.products.map { it.name }.toSet())
            assertFalse(merged.stale)
            assertEquals(5, merged.processedMaterialIds.size)
        } finally {
            tmp.deleteRecursively()
        }
    }

    @Test
    fun `incremental merge deterministically preserves surviving existing products even if model omits one`() = runBlocking {
        val tmp = Files.createTempDirectory("ai-incremental-fallback").toFile()
        try {
            val sessions = SessionStore(tmp)
            val materials = MaterialStore(tmp, sessions::exists)
            val sid = sessions.create("手机对比").sessionId
            val m1 = materials.stageText(sid, "com.test", "Redmi Note 17 Pro ¥1784", "USER_PASTE")
            val m2 = materials.stageText(sid, "com.test", "荣耀 X70 ¥2498", "USER_PASTE")
            val textMap = mutableMapOf(
                m1.materialId to "Redmi Note 17 Pro ¥1784",
                m2.materialId to "荣耀 X70 ¥2498",
            )

            var callCount = 0
            val fakeClient = object : ModelClient {
                override suspend fun extractPoints(viewJson: String, prompt: String): String {
                    callCount++
                    return if (callCount == 1) {
                        """
                        {
                          "dimensions": ["容量"],
                          "products": [
                            {"name": "Redmi Note 17 Pro", "price_yuan": 1784, "price_material_id": "${m1.materialId}", "material_ids": ["${m1.materialId}"], "specs": {}},
                            {"name": "荣耀 X70", "price_yuan": 2498, "price_material_id": "${m2.materialId}", "material_ids": ["${m2.materialId}"], "specs": {}}
                          ],
                          "ask_questions": []
                        }
                        """.trimIndent()
                    } else {
                        val newMatId = org.json.JSONObject(viewJson).getJSONArray("new_materials").getJSONObject(0).getString("material_id")
                        // 模拟模型意外漏掉了“荣耀 X70”
                        """
                        {
                          "dimensions": ["容量"],
                          "products": [
                            {"name": "Redmi Note 17 Pro", "price_yuan": 1784, "price_material_id": "${m1.materialId}", "material_ids": ["${m1.materialId}"], "specs": {}},
                            {"name": "vivo Y300 Pro", "price_yuan": 1699, "price_material_id": "$newMatId", "material_ids": ["$newMatId"], "specs": {}}
                          ],
                          "ask_questions": []
                        }
                        """.trimIndent()
                    }
                }

                override suspend fun verify(pointsJson: String, sourcesJson: String, prompt: String): String = "{}"
            }

            val extractor = AiStructuredExtractor(
                rootDir = tmp,
                sessions = sessions,
                materials = materials,
                clientProvider = { fakeClient },
                materialTextOf = { id -> textMap[id] },
            )

            extractor.extract(sid)
            val m3 = materials.stageText(sid, "com.test", "vivo Y300 Pro ¥1699", "USER_PASTE")
            textMap[m3.materialId] = "vivo Y300 Pro ¥1699"

            val merged = extractor.extract(sid)
            assertEquals(3, merged.products.size)
            assertEquals(setOf("Redmi Note 17 Pro", "vivo Y300 Pro", "荣耀 X70"), merged.products.map { it.name }.toSet())
        } finally {
            tmp.deleteRecursively()
        }
    }

    @Test
    fun `dual-route meta rag isolates cross-session preferences while recalling current-session material details`() = runBlocking {
        val tmp = Files.createTempDirectory("ai-dual-meta-rag").toFile()
        try {
            val sessions = SessionStore(tmp)
            val materials = MaterialStore(tmp, sessions::exists)
            val sid = sessions.create("买手机").sessionId
            val oldSid = sessions.create("旧耳机订单").sessionId
            val detailText = "荣耀 X70 京东自营店 赠送原装耳机 且 以旧换新补贴 300 元 价格 ¥2498"
            val m1 = materials.stageText(sid, "com.test", detailText, "USER_PASTE")

            var chatPayload = ""
            lateinit var orchestrator: ChatOrchestrator
            lateinit var extractor: AiStructuredExtractor

            val fakeClient = object : ModelClient {
                override suspend fun extractPoints(viewJson: String, prompt: String): String {
                    return if (prompt.contains("结构化商品参数提纯引擎")) {
                        """
                        {
                          "dimensions": ["容量"],
                          "products": [
                            {"name": "荣耀 X70", "price_yuan": 2498, "price_material_id": "${m1.materialId}", "material_ids": ["${m1.materialId}"], "specs": {"容量": {"value": "12GB+512GB", "status": "CAPTURED", "material_id": "${m1.materialId}", "quote": "12GB+512GB"}}}
                          ],
                          "ask_questions": []
                        }
                        """.trimIndent()
                    } else {
                        chatPayload = viewJson
                        """{"reply":"当前已记录荣耀 X70，支持以旧换新补贴 300 元并赠送原装耳机。","intent_patch":{},"ready_for_capture":false,"search_keywords":[],"reference_models":[]}"""
                    }
                }

                override suspend fun verify(pointsJson: String, sourcesJson: String, prompt: String): String = "{}"
            }

            orchestrator = ChatOrchestrator(
                rootDir = tmp,
                sessions = sessions,
                materials = materials,
                clientProvider = { fakeClient },
                prompts = null,
                structuredCompareOf = { s -> extractor.loadCached(s) },
            )
            extractor = AiStructuredExtractor(
                rootDir = tmp,
                sessions = sessions,
                materials = materials,
                clientProvider = { fakeClient },
                materialTextOf = { id -> if (id == m1.materialId) detailText else null },
                ragStoreProvider = { orchestrator.ragStore },
            )

            // 跨会话历史偏好入库
            orchestrator.ragStore.upsertAll(
                listOf(
                    StoredRagChunk(
                        chunkId = "old_pref_1",
                        planId = oldSid,
                        materialId = null,
                        buyerTarget = com.emptor.engine.api.BuyerTarget.SELF,
                        chunkType = com.emptor.engine.api.RagChunkType.USER_MEMORY,
                        title = "历史避坑",
                        content = "买数码产品一定优先问清以旧换新补贴发放条件",
                        createdAt = 1_700_000_000_000L,
                    ),
                ),
            )

            // 提纯后当前会话有效原材自动同步写入统一 RAG 库
            extractor.extract(sid)

            // Meta 路由 A：excludePlanId 必须排除当前会话原材，只召回跨会话历史偏好
            val routeA = orchestrator.ragStore.search(
                query = "以旧换新补贴 耳机",
                buyerTarget = com.emptor.engine.api.BuyerTarget.SELF,
                excludePlanId = sid,
                topK = 5,
            )
            assertTrue(routeA.all { it.chunk.planId != sid })
            assertTrue(routeA.any { it.chunk.chunkId == "old_pref_1" })

            // Meta 路由 B：onlyPlanId 精准召回当前会话冷门细节
            val routeB = orchestrator.ragStore.search(
                query = "送什么耳机 以旧换新补贴",
                onlyPlanId = sid,
                allowedChunkTypes = setOf(com.emptor.engine.api.RagChunkType.MATERIAL_RAW),
                topK = 4,
            )
            assertEquals(1, routeB.size)
            assertEquals(m1.materialId, routeB.single().chunk.materialId)

            // 会话聊天发给模型的 payload 同时包含 session_products 台账与 session_rag_details 原文细节
            orchestrator.sendSessionChat(sid, "刚才那款手机送耳机和以旧换新补贴怎么说？")
            val chatJson = org.json.JSONObject(chatPayload)
            assertTrue(chatJson.has("session_products"))
            assertEquals("荣耀 X70", chatJson.getJSONArray("session_products").getJSONObject(0).getString("name"))
            assertTrue(chatJson.has("session_rag_details"))
            assertTrue(chatJson.getJSONArray("session_rag_details").getJSONObject(0).getString("content").contains("以旧换新补贴"))
            assertTrue(chatJson.getJSONArray("rag_memories").length() >= 1)
        } finally {
            tmp.deleteRecursively()
        }
    }

    @Test
    fun `resolves pixel bounding boxes from a11y tree and image ocr lines for auto framing`() {
        val a11yJson = """
            {
              "root": {
                "text": "",
                "box": [0, 0, 3200, 2136],
                "children": [
                  {"text": "秒杀价￥207.4起", "box": [1650, 320, 2240, 410]},
                  {"text": "170°:后仰角度", "box": [2380, 990, 2600, 1080]}
                ]
              }
            }
        """.trimIndent()
        val angleBox = AiStructuredExtractor.findBestBoxInA11yJson(a11yJson, listOf("170°", "170°后仰角度"))
        assertEquals(listOf(2380.0, 990.0, 2600.0, 1080.0), angleBox)

        val priceBox = AiStructuredExtractor.findBestBoxInA11yJson(a11yJson, listOf("¥207.4", "秒杀价¥207.4起"))
        assertEquals(listOf(1650.0, 320.0, 2240.0, 410.0), priceBox)

        val lines = listOf(
            com.emptor.engine.api.MaterialLine("机身净重 1.35kg", listOf(100.0, 200.0, 500.0, 260.0), "LEFT", 0),
            com.emptor.engine.api.MaterialLine("售价 ¥4999", listOf(100.0, 320.0, 420.0, 380.0), "LEFT", 1),
        )
        val weightBox = AiStructuredExtractor.findBestBoxInLines(lines, listOf("1.35kg"))
        assertEquals(listOf(100.0, 200.0, 500.0, 260.0), weightBox)
    }

    @Test
    fun `parses ambiguous specs with riskNote, resolves bbox, persists cache and upgrades on incremental reply`() = runBlocking {
        val tmp = Files.createTempDirectory("emptor-ambiguous-test").toFile()
        try {
            val sessionStore = SessionStore(tmp)
            val materialStore = MaterialStore(tmp, sessionStore::exists)
            val session = sessionStore.create("270元人体工学椅")
            val m1 = materialStore.stageImage(
                sessionId = session.sessionId,
                sourceApp = "com.taobao.taobao",
                bytes = byteArrayOf(1, 2, 3, 4),
                trigger = "USER_CAPTURE",
            )
            val line1 = com.emptor.engine.api.MaterialLines(
                materialId = m1.materialId,
                kind = "IMAGE",
                width = 1080,
                height = 2400,
                extractorVersion = "test",
                lines = listOf(
                    com.emptor.engine.api.MaterialLine("到手价¥278", listOf(60.0, 200.0, 360.0, 260.0), "LEFT", 0),
                    com.emptor.engine.api.MaterialLine("升级加厚防爆气压杆", listOf(60.0, 500.0, 520.0, 560.0), "LEFT", 1),
                    com.emptor.engine.api.MaterialLine("高弹透气网布坐垫", listOf(60.0, 620.0, 480.0, 680.0), "LEFT", 2),
                ),
            )
            val textMap = mutableMapOf(m1.materialId to "到手价¥278 升级加厚防爆气压杆 高弹透气网布坐垫")

            var callCount = 0
            val fakeClient = object : ModelClient {
                override suspend fun extractPoints(viewJson: String, prompt: String): String {
                    callCount++
                    return if (callCount == 1) {
                        """
                        {
                          "dimensions": ["气压杆", "面料/坐垫"],
                          "ignored_noise_count": 0,
                          "summary_note": "识别 2 项表述偏泛待核实",
                          "products": [{
                            "name": "轻舟工学椅",
                            "price_yuan": 278,
                            "price_material_id": "${m1.materialId}",
                            "price_quote": "到手价¥278",
                            "material_ids": ["${m1.materialId}"],
                            "specs": {
                              "气压杆": {
                                "value": "加厚防爆气压杆",
                                "status": "AMBIGUOUS",
                                "material_id": "${m1.materialId}",
                                "quote": "升级加厚防爆气压杆",
                                "risk_note": "未注明SGS/TUV等级，该价位常见二级或无标杆，建议核实钢印"
                              },
                              "面料/坐垫": {
                                "value": "高弹透气网布",
                                "status": "AMBIGUOUS",
                                "material_id": "${m1.materialId}",
                                "quote": "高弹透气网布坐垫",
                                "risk_note": "未写明尼龙或涤纶材质，久坐回弹存在不确定性"
                              }
                            }
                          }],
                          "ask_questions": [{
                            "product_name": "轻舟工学椅",
                            "question": "气压杆是否有SGS三级或四级钢印认证？",
                            "why": "商详仅写加厚防爆未注明认证等级",
                            "material_id": "${m1.materialId}"
                          }]
                        }
                        """.trimIndent()
                    } else {
                        val m2Id = JSONObject(viewJson).getJSONArray("new_materials").getJSONObject(0).getString("material_id")
                        """
                        {
                          "dimensions": ["气压杆", "面料/坐垫"],
                          "ignored_noise_count": 0,
                          "summary_note": "已由客服回复升级确认气压杆",
                          "products": [{
                            "name": "轻舟工学椅",
                            "price_yuan": 278,
                            "price_material_id": "${m1.materialId}",
                            "price_quote": "到手价¥278",
                            "material_ids": ["${m1.materialId}", "$m2Id"],
                            "specs": {
                              "气压杆": {
                                "value": "SGS四级气压杆",
                                "status": "CAPTURED",
                                "material_id": "$m2Id",
                                "quote": "SGS四级气压杆钢印",
                                "risk_note": null
                              },
                              "面料/坐垫": {
                                "value": "高弹透气网布",
                                "status": "AMBIGUOUS",
                                "material_id": "${m1.materialId}",
                                "quote": "高弹透气网布坐垫",
                                "risk_note": "未写明尼龙或涤纶材质，久坐回弹存在不确定性"
                              }
                            }
                          }],
                          "ask_questions": []
                        }
                        """.trimIndent()
                    }
                }

                override suspend fun verify(pointsJson: String, sourcesJson: String, prompt: String): String = "{}"
            }

            val extractor = AiStructuredExtractor(
                rootDir = tmp,
                sessions = sessionsOr(sessionStore),
                materials = materialStore,
                clientProvider = { fakeClient },
                materialTextOf = { textMap[it] },
                materialLinesOf = { id -> if (id == m1.materialId) line1 else null },
                clock = { 1000L + callCount },
            )

            val first = extractor.extract(session.sessionId, forceRefresh = false)
            val rod = first.products.single().specs["气压杆"]!!
            assertEquals("AMBIGUOUS", rod.status)
            assertEquals("加厚防爆气压杆", rod.value)
            assertTrue(rod.riskNote!!.contains("SGS"))
            assertEquals(listOf(60.0, 500.0, 520.0, 560.0), rod.box)

            // 磁盘缓存重读保留 AMBIGUOUS 与 riskNote
            val cached = extractor.loadCached(session.sessionId)!!
            assertEquals("AMBIGUOUS", cached.products.single().specs["气压杆"]!!.status)
            assertEquals(rod.riskNote, cached.products.single().specs["气压杆"]!!.riskNote)

            // 新增客服回复材料后增量合并，AMBIGUOUS 升级为 CAPTURED 且清空 riskNote
            val m2 = materialStore.stageText(
                sessionId = session.sessionId,
                sourceApp = "com.taobao.taobao",
                text = "客服回复：亲，这款是SGS四级气压杆钢印认证的",
                trigger = "USER_PASTE",
            )
            textMap[m2.materialId] = "客服回复：亲，这款是SGS四级气压杆钢印认证的"
            val second = extractor.extract(session.sessionId, forceRefresh = false)
            val upgradedRod = second.products.single().specs["气压杆"]!!
            assertEquals("CAPTURED", upgradedRod.status)
            assertEquals("SGS四级气压杆", upgradedRod.value)
            assertNull(upgradedRod.riskNote)
            assertEquals(m2.materialId, upgradedRod.materialId)
            assertEquals("AMBIGUOUS", second.products.single().specs["面料/坐垫"]!!.status)
        } finally {
            tmp.deleteRecursively()
        }
    }

    private fun sessionsOr(s: SessionStore): SessionStore = s
}
