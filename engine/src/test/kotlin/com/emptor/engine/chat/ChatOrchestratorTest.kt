package com.emptor.engine.chat

import com.emptor.engine.analyze.ModelClient
import com.emptor.engine.api.BuyerTarget
import com.emptor.engine.api.ChatCardKind
import com.emptor.engine.api.EngineApiImpl
import com.emptor.engine.api.EngineResult
import com.emptor.engine.api.FactOrigin
import com.emptor.engine.api.SubmitItem
import com.emptor.engine.api.UriReader
import com.emptor.engine.api.WebSpecLookupRequest
import com.emptor.engine.outbound.FetchedPage
import com.emptor.engine.outbound.PageFetcher
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import com.emptor.engine.api.GlobalChatSource
import com.emptor.engine.store.EngineFailure
import com.emptor.engine.store.ErrorCode
import org.junit.rules.TemporaryFolder

class ChatOrchestratorTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private class FakeChatModel(
        var cardResponse: String = "",
        var globalResponse: String = """{"answer":"上次基础班299元，需确认回放天数。","sources":[0]}""",
        var sessionChatResponse: String = """{"reply":"已记下预算1500元和独立腰托要求，条件已比较明确，可以去开启自动采集刷商品页了。","intent_patch":{"purpose":"购买人体工学椅","budget_minor":150000,"required_conditions":["独立腰托","身高175适配"]},"ready_for_capture":true}""",
        var specResponse: String = """{"results":[{"offer_key":"p1","spec_name":"机身重量","value":"188g","source_url":"https://official.example/spec"},{"offer_key":"p1","spec_name":"电池容量","value":"5500mAh","source_url":"https://unverified.example/spec"},{"offer_key":"p1","spec_name":"到手价","value":"1999元","source_url":"https://official.example/spec"}]}""",
    ) : ModelClient {
        var failure: Exception? = null
        var lastPayload: String = ""
        var lastImagesCount: Int = 0
        var toolsCalled: Int = 0

        override suspend fun extractPoints(viewJson: String, prompt: String): String {
            lastPayload = viewJson
            return cardResponse
        }

        override suspend fun extractPointsWithImages(viewJson: String, prompt: String, images: List<ByteArray>): String {
            lastPayload = viewJson
            lastImagesCount = images.size
            return cardResponse
        }

        override suspend fun verify(pointsJson: String, sourcesJson: String, prompt: String): String = "{}"

        override suspend fun insight(inputJson: String, prompt: String): String {
            failure?.let { throw it }
            lastPayload = inputJson
            return when {
                inputJson.contains("\"messages\"") && inputJson.contains("\"session_title\"") -> sessionChatResponse
                inputJson.contains("\"records\"") -> globalResponse
                else -> cardResponse
            }
        }

        override suspend fun insightWithTools(inputJson: String, prompt: String, toolsJson: String): String {
            toolsCalled++
            lastPayload = inputJson
            return specResponse
        }

        override suspend fun transcribeAudio(wavBytes: ByteArray): String = "我想买一个人体工学椅"
    }

    @Test
    fun originalImageIsSentBeforeLocalOcrAndCachedBoxesStayLocal() = runBlocking {
        val root = tmp.newFolder("visual-first")
        val store = com.emptor.engine.store.MaterialStore(root)
        val model = FakeChatModel()
        val box = listOf(5.0, 20.0, 60.0, 32.0)
        var runs = 0
        val ocr = com.emptor.engine.view.OcrEngine {
            assertEquals(1, model.lastImagesCount)
            runs++
            com.emptor.engine.view.OcrResult(100, 100, listOf(
                com.emptor.engine.view.OcrLine("本地专用标记 课程价299元", box),
            ))
        }
        val pipeline = com.emptor.engine.pipeline.Pipeline(
            com.emptor.engine.view.ViewBuilder(root, ocr), store::bySession, root,
        )
        val api = EngineApiImpl(rootDir = root, uriReader = UriReader { byteArrayOf(1, 2, 3) },
            materialStore = store, pipeline = pipeline)
        val sid = (api.createSession("课程") as EngineResult.Ok).data
        val job = (api.submitMaterials(sid, listOf(SubmitItem(
            kind = "IMAGE", uri = "content://fixture/photo", trigger = "USER_SHARE",
            provenance = "SHARED", stageOnly = true,
        ))) as EngineResult.Ok).data
        val id = waitForMaterials(api, sid, 1).single().materialId
        kotlinx.coroutines.withTimeout(3000) {
            while ((api.getJobStatus(job) as EngineResult.Ok).data.state != com.emptor.engine.api.JobState.DONE) kotlinx.coroutines.delay(10)
        }
        assertEquals(0, runs)
        val engine = ChatOrchestrator(
            root, com.emptor.engine.store.SessionStore(root), store, { model }, null,
            materialLinesOf = { (api.getMaterialLines(it) as? EngineResult.Ok)?.data },
            prepareLocalView = pipeline::prepareLocalView,
            imageEncoder = { it.readBytes() },
        )
        model.cardResponse = """
            {"schema_version":"v4-cards-1","reply_lead":"课程价格","cards":[{"card_type":"comparison_table",
            "items":[{"label":"价格","material_id":"$id","quote":"课程价299元"}]}]}
        """.trimIndent()
        repeat(2) {
            val result = engine.generateCards(sid, listOf(id), BuyerTarget.SELF)
            assertEquals(box, result.cards.single().facts.single().box)
            assertTrue(result.visualClues.isEmpty())
            assertFalse(model.lastPayload.contains("本地专用标记"))
            assertEquals("", org.json.JSONObject(model.lastPayload).getJSONArray("materials").getJSONObject(0).getString("text"))
        }
        assertEquals(1, runs)
    }

    @Test
    fun sixImagesAndTextKeepOnlySingleItemVerifiedCitations() = runBlocking {
        val root = tmp.newFolder("batch")
        val sessions = com.emptor.engine.store.SessionStore(root)
        val sid = sessions.create("合成课程").sessionId
        val store = com.emptor.engine.store.MaterialStore(root)
        val photos = (1..7).map {
            store.stageBytes(sid, "lab.shop", "IMAGE", "png", byteArrayOf(it.toByte()), "USER_SHARE").materialId
        }
        val note = store.stageText(sid, "lab.shop", "支持回放\n原价299元", "USER_PASTE")
        val model = FakeChatModel()
        var lines: com.emptor.engine.api.MaterialLines? = null
        val engine = ChatOrchestrator(
            root, sessions, store, { model }, null,
            materialTextOf = { if (it == note.materialId) "支持回放\n原价299元" else null },
            materialLinesOf = { id -> lines?.takeIf { it.materialId == id } },
            imageEncoder = { it.readBytes() },
        )
        model.cardResponse = """
            {"schema_version":"v4-cards-1","reply_lead":"未核实的图片报价9元","rag_summary":"图片报价9元",
             "cards":[{"card_type":"comparison_table","items":[
                {"label":"纯图","material_id":"${photos[0]}","quote":"9元"},
                {"label":"跨行","material_id":"${note.materialId}","quote":"回放原价"},
                {"label":"原价","material_id":"${note.materialId}","quote":"原价299元"}]}]}
        """.trimIndent()
        val result = engine.generateCards(sid, photos.take(6) + note.materialId, BuyerTarget.SELF)
        assertEquals(6, model.lastImagesCount)
        assertEquals(2, result.rejectedCitations)
        assertEquals("原价299元", result.cards.single().facts.single().quote)
        assertTrue(result.ragSummary.isEmpty())
        assertFalse(result.lead.contains("9元"))
        assertFalse(engine.ragStore.list().any { it.content.contains("图片报价") })
        val unverified = engine.generateCards(sid, listOf(photos.first()), BuyerTarget.SELF)
        assertTrue(unverified.cards.isEmpty())
        assertEquals("9元", unverified.visualClues.single().text)
        for (bad in listOf(photos, listOf("foreign_id"))) {
            val fail = runCatching { engine.generateCards(sid, bad, BuyerTarget.SELF) }.exceptionOrNull()
            assertTrue(fail is com.emptor.engine.store.EngineFailure)
        }
        lines = com.emptor.engine.api.MaterialLines(
            photos.first(), "IMAGE", 100, 100, "fixture",
            listOf(com.emptor.engine.api.MaterialLine("原价9元", null, "LEFT", 0)),
        )
        val afterOcr = engine.generateCards(sid, listOf(photos.first()), BuyerTarget.SELF)
        assertEquals("9元", afterOcr.cards.single().facts.single().quote)
        assertFalse(model.lastPayload.contains("原价9元"))
    }

    @Test
    fun oneShotGenerateCardsValidatesCitationsAndFeedsLocalRag() = runBlocking {
        val root = tmp.newFolder("engine-v4")
        val model = FakeChatModel()
        val api = EngineApiImpl(
            rootDir = root,
            uriReader = UriReader { null },
            chatClientProvider = { model },
            modelNameProvider = { "mock-vlm" },
        )

        val sid = (api.createSession("Python 网课对比") as EngineResult.Ok).data
        (api.submitMaterials(
            sid,
            listOf(
                SubmitItem(kind = "TEXT", text = "Python 基础班  页面展示价 299 元，支持回放。"),
                SubmitItem(kind = "TEXT", text = "Python 进阶班  页面展示价 399 元，可回放 180 天。"),
            ),
        ) as EngineResult.Ok)
        // 等待提交落盘
        val mats = waitForMaterials(api, sid, 2)
        val m1 = mats[0].materialId
        val m2 = mats[1].materialId

        // 故意在 quote 中引入全半角/空白差异，验证 CitationValidator NFKC+去空白能正常通过；
        // 同时故意混入一条不存在的 material_id（模拟模型尝试把历史 RAG 塞进当前报价），验证被引擎丢弃。
        model.cardResponse = """
            ```json
            {
              "schema_version": "v4-cards-1",
              "reply_lead": "两档展示价都在400元以内，基础班未写明回放天数，进阶班写明180天。",
              "cards": [
                {
                  "card_type": "comparison_table",
                  "items": [
                    { "label": "基础班展示价", "material_id": "$m1", "quote": "页面展示价299元，支持回放" },
                    { "label": "进阶班回放", "material_id": "$m2", "quote": "可回放180天" },
                    { "label": "非法串单报价", "material_id": "mat_from_old_rag", "quote": "99元" }
                  ]
                },
                {
                  "card_type": "confirmation_card",
                  "items": [
                    { "label": "基础班回放", "material_id": "$m1", "quote": "支持回放" }
                  ],
                  "ask_text": "基础班每节课结束后能回放多少天？"
                }
              ],
              "web_lookup_requests": [
                { "offer_key": "basic", "model": "Python 基础班", "missing_specs": ["回放期限", "运费"] }
              ],
              "rag_summary": "Python基础班299元仅写支持回放，进阶班399元可回放180天。"
            }
            ```
        """.trimIndent()

        val reply = (api.generateChatCards(sid, listOf(m1, m2), BuyerTarget.SELF) as EngineResult.Ok).data
        assertEquals(2, reply.cards.size)
        val compare = reply.cards.first { it.kind == ChatCardKind.comparison_table }
        // 非法串单报价已被硬防线过滤，仅剩 2 条合法引用
        assertEquals(2, compare.facts.size)
        assertTrue(compare.facts.all { it.origin == FactOrigin.PAGE_CAPTURED })
        // B 类商家条件（回放期限/运费）已被引擎从 web_lookup_requests 彻底拦截
        assertTrue(reply.webLookups.isEmpty())

        // 处理完后材料和摘要已自动写入本地 RAG 库，可被全局聊天召回并持久化
        val chunks = (api.listRagChunks(BuyerTarget.SELF) as EngineResult.Ok).data
        assertTrue(chunks.any { it.materialId == m1 })
        assertTrue(chunks.any { it.content.contains("基础班299元") })

        val globalAns = (api.askGlobalChat("基础班多少钱", online = true, buyerTarget = BuyerTarget.SELF) as EngineResult.Ok).data
        assertTrue(globalAns.usedModel)
        assertTrue(globalAns.sources.isNotEmpty())
        assertEquals(1, (api.listGlobalChatHistory() as EngineResult.Ok).data.size)

        // 切「替他人买」隔离本人 RAG 记忆
        val otherAns = (api.askGlobalChat("基础班多少钱", online = false, buyerTarget = BuyerTarget.OTHER) as EngineResult.Ok).data
        assertTrue(otherAns.sources.isEmpty())
    }

    @Test
    fun asyncSpecLookupFiltersBClassAndCachesIsolatedFromPersonalRag() = runBlocking {
        val root = tmp.newFolder("engine-spec")
        val model = FakeChatModel()
        val fetcher = PageFetcher { url ->
            if (url == "https://official.example/spec") {
                FetchedPage(url, url, 200, text = "官方规格参数：机身重量约 188g，支持双卡。", sha256 = "abc")
            } else {
                FetchedPage(url, url, 403, reason = "域名不在白名单")
            }
        }
        val api = EngineApiImpl(
            rootDir = root,
            uriReader = UriReader { null },
            chatClientProvider = { model },
            chatFetcher = fetcher,
        )
        val sid = (api.createSession("数码对比") as EngineResult.Ok).data

        val reqs = listOf(
            WebSpecLookupRequest(
                offerKey = "p1",
                modelName = "Phone X Pro",
                missingSpecs = listOf("机身重量", "电池容量", "到手价", "是否包邮"),
            ),
        )
        val start = System.nanoTime()
        val first = (api.lookupMissingSpecs(sid, reqs) as EngineResult.Ok).data
        val firstMicros = (System.nanoTime() - start) / 1000
        assertEquals(1, model.toolsCalled)
        assertEquals(2, first.size)
        val weight = first.first { it.specName == "机身重量" }
        val battery = first.first { it.specName == "电池容量" }
        assertEquals(FactOrigin.EXTERNAL_VERIFIED, weight.origin)
        assertEquals(FactOrigin.EXTERNAL_UNVERIFIED, battery.origin)
        // B 类“到手价 / 是否包邮”被过滤
        assertFalse(first.any { it.specName.contains("价") || it.specName.contains("包邮") })

        // 第二次查同型号直接命中 spec_cache，不再调联网工具
        val cachedStart = System.nanoTime()
        val second = (api.lookupMissingSpecs(sid, reqs) as EngineResult.Ok).data
        assertEquals(1, model.toolsCalled)
        assertEquals(2, second.size)
        println("SPEC_MOCK_US $firstMicros ${(System.nanoTime() - cachedStart) / 1000}")

        // 外部公开参数严禁混入个人 RAG 记忆库
        val personalChunks = (api.listRagChunks() as EngineResult.Ok).data
        assertFalse(personalChunks.any { it.content.contains("188g") || it.content.contains("5500mAh") })
    }

    @Test
    fun newBuyingIntentAutoCreatesChatSessionAndSupportsMultiTurnQa() = runBlocking {
        val root = tmp.newFolder("engine-plan-voice")
        val model = FakeChatModel(
            globalResponse = """{"answer":"挑人体工学椅前我们先确认 3 个条件：1.预算上限 2.身高体重与腰托支撑 3.是否需要脚踏。","sources":[],"suggested_plan":{"title":"人体工学椅","purpose":"购买人体工学椅","budget_minor":150000,"required_conditions":["腰托支撑"],"next_steps":["建立计划","开启自动采集","一键生成对比"]}}""",
        )
        val api = EngineApiImpl(
            rootDir = root,
            uriReader = UriReader { null },
            chatClientProvider = { model },
        )

        val spoken = (api.transcribeAudio(byteArrayOf(1, 2, 3, 4)) as EngineResult.Ok).data
        assertEquals("我想买一个人体工学椅", spoken)

        // 1. 主聊天页说「我想买一个人体工学椅」→ 后端一步自动建好专属聊天会话，并返回 CreatedSessionCard
        val ans = (api.askGlobalChat("我想买一个人体工学椅，预算1500", online = true) as EngineResult.Ok).data
        val card = ans.createdSession
        assertTrue(card != null)
        assertEquals("人体工学椅", card!!.title)
        assertTrue(ans.suggestedPlan == null)

        // 2. 新会话同时出现在会话列表中，且已预写入用户首句 + AI 第一轮追问
        val sessions = (api.listSessions() as EngineResult.Ok).data
        assertEquals(1, sessions.size)
        assertEquals(card.sessionId, sessions.single().sessionId)

        val seeded = (api.listSessionChatHistory(card.sessionId) as EngineResult.Ok).data
        assertEquals(2, seeded.size)
        assertEquals("USER", seeded[0].role)
        assertEquals("ASSISTANT", seeded[1].role)
        assertTrue(seeded[1].text.contains("预算"))

        // 3. 在专属聊天会话内继续回答条件 → 自动更新 Intent，readyForCapture=true，且绝不新建第二个会话
        val reply = (api.sendSessionChat(card.sessionId, "预算1500，身高175，要独立腰托", BuyerTarget.SELF) as EngineResult.Ok).data
        assertTrue(reply.readyForCapture)
        assertEquals(150000L, reply.updatedIntent?.budgetMinor)
        assertTrue(reply.updatedIntent?.requiredConditions?.contains("独立腰托") == true)
        assertEquals(1, (api.listSessions() as EngineResult.Ok).data.size)
        assertEquals(4, (api.listSessionChatHistory(card.sessionId) as EngineResult.Ok).data.size)

        // 4. 重开引擎后全局卡片与单会话消息均持久保留；删除会话时同步清理单会话聊天文件
        val reopened = EngineApiImpl(rootDir = root, uriReader = UriReader { null })
        val persistedGlobal = (reopened.listGlobalChatHistory() as EngineResult.Ok).data
        assertEquals(card.sessionId, persistedGlobal.single().answer.createdSession?.sessionId)
        assertEquals(4, (reopened.listSessionChatHistory(card.sessionId) as EngineResult.Ok).data.size)

        (reopened.deleteSession(card.sessionId) as EngineResult.Ok)
        assertTrue((reopened.listSessions() as EngineResult.Ok).data.isEmpty())
    }

    @Test
    fun explanationUsesQuestionWithoutUpdatingIntentOrPollutingNextPrompt() = runBlocking {
        val model = FakeChatModel(sessionChatResponse = """{"reply":"甲机型的续航待核实","intent_patch":{"budget_minor":579900}}""")
        val api = EngineApiImpl(rootDir=tmp.newFolder("explain"),uriReader=UriReader { null },chatClientProvider={ model })
        val id = (api.createSession("笔记本电脑") as EngineResult.Ok).data
        val answer = (api.sendSessionChat(id,"【参数核对】甲报价 5799元，续航如何？") as EngineResult.Ok).data
        assertTrue(model.lastPayload.contains("甲报价"))
        assertTrue(answer.message.text.contains("甲机型的续航待核实"))
        assertEquals(null,(api.getSessionSummary(id) as EngineResult.Ok).data.intent)
        model.sessionChatResponse = """{"reply":"记下了"}"""
        api.sendSessionChat(id,"用于办公")
        assertFalse(model.lastPayload.contains("甲报价"))
        assertFalse(model.lastPayload.contains("甲机型"))
    }

    @Test
    fun parameterQuotesDoNotBecomeBudgetOrPersonalHistory() = runBlocking {
        val api = EngineApiImpl(rootDir = tmp.newFolder("parameter-chat"), uriReader = UriReader { null })
        val id = (api.createSession("笔记本电脑") as EngineResult.Ok).data
        val before = (api.sendSessionChat(id,"预算6000元",BuyerTarget.SELF) as EngineResult.Ok).data.updatedIntent
        val reply = (api.sendSessionChat(id,"【参数核对】解释差异\n价格：甲 5799元；乙 5999元\n显卡：甲 待核实；乙 独显",BuyerTarget.SELF) as EngineResult.Ok).data
        assertEquals(600000L,before?.budgetMinor)
        assertEquals(before,(api.getSessionSummary(id) as EngineResult.Ok).data.intent)
        assertTrue(reply.message.text.contains("建议补问"))
        assertEquals(reply.message,(api.listSessionChatHistory(id) as EngineResult.Ok).data.last())
        val next = (api.sendSessionChat(id,"预算调整为6500元",BuyerTarget.SELF) as EngineResult.Ok).data
        assertEquals(650000L,next.updatedIntent?.budgetMinor)
    }

    @Test
    fun offlineChatRestoresRequirementsWithoutAnOfferAndCannotOptBackIn() = runBlocking {
        val root = tmp.newFolder("offline")
        fun open() = EngineApiImpl(rootDir = root, uriReader = UriReader { null })
        val api = open()
        val answer = (api.askGlobalChat("我想买一个人体工学椅", online = false,
            buyerTarget = BuyerTarget.OTHER) as EngineResult.Ok).data
        val id = answer.createdSession!!.sessionId
        assertEquals(false, (api.getSessionSummary(id) as EngineResult.Ok).data.intent?.usePersonalHistory)
        val reply = (api.sendSessionChat(id, "预算 1500，身高 175，要独立腰托", BuyerTarget.SELF) as EngineResult.Ok).data
        assertTrue(reply.readyForCapture)
        assertEquals(listOf("独立腰托"), reply.updatedIntent?.requiredConditions)
        assertEquals(false, reply.updatedIntent?.usePersonalHistory)
        val next = open()
        assertEquals(reply.updatedIntent, (next.getSessionSummary(id) as EngineResult.Ok).data.intent)
        val update = (next.sendSessionChat(id, "必须有头枕，要独立腰托，需要加钱吗？", BuyerTarget.SELF) as EngineResult.Ok).data
        assertEquals(150000L, update.updatedIntent?.budgetMinor)
        assertEquals(listOf("独立腰托", "头枕"), update.updatedIntent?.requiredConditions)
        assertEquals(false, update.updatedIntent?.usePersonalHistory)
        assertEquals(1, (next.listSessions() as EngineResult.Ok).data.size)
        val chunks = (next.listRagChunks() as EngineResult.Ok).data.filter { it.planId == id }
        assertTrue(chunks.isNotEmpty() && chunks.all { it.buyerTarget == BuyerTarget.OTHER })
    }

    @Test
    fun storedIsolationAppliesToChatAndCardsBeforeAnyQuote() = runBlocking {
        val model = FakeChatModel()
        val api = EngineApiImpl(rootDir = tmp.newFolder("isolated"), uriReader = UriReader { null },
            chatClientProvider = { model })
        suspend fun create(target: String) = (api.askGlobalChat("我想买一个蓝牙耳机", online = false,
            buyerTarget = target) as EngineResult.Ok).data.createdSession!!.sessionId
        val self = create(BuyerTarget.SELF)
        api.saveIntent(self, com.emptor.engine.api.IntentDraft(purpose = "蓝牙耳机本人专属记录"))
        val id = create(BuyerTarget.OTHER)
        fun checkPayload() {
            val payload = org.json.JSONObject(model.lastPayload)
            assertEquals(BuyerTarget.OTHER, payload.getString("buyer_target"))
            assertFalse(payload.getJSONArray("rag_memories").toString().contains("本人专属记录"))
        }
        assertTrue(api.sendSessionChat(id, "蓝牙耳机预算500，必须支持降噪", BuyerTarget.SELF) is EngineResult.Ok)
        checkPayload()
        assertTrue(api.submitMaterials(id, listOf(SubmitItem(kind = "TEXT", text = "蓝牙耳机支持降噪"))) is EngineResult.Ok)
        val mat = waitForMaterials(api, id, 1).single()
        model.cardResponse = """
            {"schema_version":"v4-cards-1","reply_lead":"核对降噪","cards":[
              {"card_type":"confirmation_card","items":[
                {"label":"降噪","material_id":"${mat.materialId}","quote":"支持降噪"}
              ]}
            ]}
        """.trimIndent()
        val result = api.generateChatCards(id, listOf(mat.materialId), BuyerTarget.SELF)
        checkPayload()
        assertTrue(result.toString(), result is EngineResult.Ok)
        assertEquals(false, (api.getSessionSummary(id) as EngineResult.Ok).data.intent?.usePersonalHistory)
    }

    @Test
    fun sessionIntentDistinguishesUnsetMissingAndUnreadable() = runBlocking {
        val root = tmp.newFolder("read-errors")
        val api = EngineApiImpl(rootDir = root, uriReader = UriReader { null })
        val id = (api.createSession("耳机") as EngineResult.Ok).data
        assertEquals(null, (api.getSessionSummary(id) as EngineResult.Ok).data.intent)
        assertTrue(api.getSessionSummary("missing") is EngineResult.Err)
        assertTrue(api.saveIntent(id, com.emptor.engine.api.IntentDraft(usePersonalHistory = false)) is EngineResult.Ok)
        root.resolve("journey/state.json").writeText("broken")
        assertTrue(api.getSessionSummary(id) is EngineResult.Err)
        assertTrue(api.sendSessionChat(id, "预算500", BuyerTarget.SELF) is EngineResult.Err)
        assertTrue((api.listSessionChatHistory(id) as EngineResult.Ok).data.isEmpty())
    }


    @Test fun offlineOpeningDoesNotAskForProvidedBudget() = runBlocking {
        val api = EngineApiImpl(rootDir=tmp.newFolder("budget"), uriReader=UriReader { null })
        val card = (api.askGlobalChat("我想买蓝牙耳机，预算500元", online=false) as EngineResult.Ok).data.createdSession!!
        assertTrue(card.preview.contains("已记下"))
        assertFalse(card.preview.contains("预算上限"))
        assertEquals(50000L, (api.getSessionSummary(card.sessionId) as EngineResult.Ok).data.intent?.budgetMinor)
    }

    @Test fun sourcesKeepTopHitAndIndependentMemories() {
        val first = GlobalChatSource("a", "## 椅子\n杂项", "价格  \n 999元", "top")
        val memory = first.copy(sessionId = "")
        val result = displaySources(listOf(first, first.copy(chunkId="second"), memory, memory))
        assertEquals(3, result.size)
        assertEquals("top", result.first().chunkId)
        assertEquals("椅子", result.first().title)
        assertEquals("价格 999元", result.first().detail)
        assertEquals("保修（待确认）", displaySources(listOf(first.copy(detail="保修（PENDING）"))).single().detail)
    }

    @Test fun globalAndSessionFallbackNeverExposeTransportDetails() = runBlocking {
        val model = FakeChatModel()
        val api = EngineApiImpl(rootDir=tmp.newFolder("errors"), uriReader=UriReader { null }, chatClientProvider={ model })
        val id = (api.askGlobalChat("我想买一个人体工学椅", online=false) as EngineResult.Ok).data.createdSession!!.sessionId
        listOf(
            java.net.UnknownHostException("sensitive") to "网络不可用",
            EngineFailure(ErrorCode.MODEL_NETWORK,"sensitive",java.net.ConnectException()) to "网络不可用",
            java.net.SocketTimeoutException("sensitive") to "请求超时",
            EngineFailure(ErrorCode.MODEL_AUTH,"HTTP 401 sensitive") to "权限无效",
            EngineFailure(ErrorCode.MODEL_AUTH,"HTTP 403 sensitive") to "权限无效",
            EngineFailure(ErrorCode.MODEL_QUOTA,"sensitive") to "额度不足",
            IllegalArgumentException("sensitive") to "服务暂不可用",
        ).forEach { (error, expected) ->
            model.failure = error
            val answer = (api.askGlobalChat("人体工学椅历史报价", online=true) as EngineResult.Ok).data
            val message = (api.sendSessionChat(id,"预算999元", BuyerTarget.SELF) as EngineResult.Ok).data.message.text
            assertFalse(answer.usedModel)
            for (text in listOf(answer.text,message)) {
                assertTrue(text,text.contains(expected))
                assertFalse(text.contains("sensitive"))
            }
        }
    }

    @Test fun malformedResponsePreservesCreationAndLocalDialogue() = runBlocking {
        val model = FakeChatModel(globalResponse="bad", sessionChatResponse="{}")
        val api = EngineApiImpl(rootDir=tmp.newFolder("invalid"),uriReader=UriReader { null },chatClientProvider={ model })
        val answer = (api.askGlobalChat("我想买一个人体工学椅", online=true) as EngineResult.Ok).data
        assertTrue(answer.text.contains("格式异常"))
        val reply = (api.sendSessionChat(answer.createdSession!!.sessionId,"预算999元",BuyerTarget.SELF) as EngineResult.Ok).data
        assertTrue(reply.message.text.contains("格式异常"))
        assertEquals(99900L,reply.updatedIntent?.budgetMinor)
    }

    @Test fun referenceModelsRequireDrawbacksAndPersist() = runBlocking {
        val sessionJson = """
            {
              "reply": "已记下预算 1500 元内与独立腰托要求，为你整理了搜索词与待核验参考起点。",
              "intent_patch": {"purpose": "办公久坐", "budget_minor": 150000, "required_conditions": ["独立腰托"]},
              "ready_for_capture": true,
              "search_keywords": ["人体工学椅 1500内 独立腰托 4级气杆"],
              "reference_models": [
                {
                  "name": "参考款A",
                  "price_hint": "¥1399",
                  "highlights": "独立追腰、四级气压棒",
                  "drawbacks": "头枕偏硬，大体重坐垫前缘略压腿",
                  "verify_points": "核实5年质保范围与退货运费险",
                  "source_title": "品牌公开参数页",
                  "source_url": "https://example.com/spec"
                },
                {
                  "name": "无缺点违规款",
                  "price_hint": "¥1299",
                  "highlights": "性价比高",
                  "drawbacks": "",
                  "source_title": "某评测"
                }
              ]
            }
        """.trimIndent()
        val model = FakeChatModel(sessionChatResponse = sessionJson)
        val root = tmp.newFolder("ref_models")
        val api = EngineApiImpl(rootDir = root, uriReader = UriReader { null }, chatClientProvider = { model })
        val sid = (api.createSession("人体工学椅") as EngineResult.Ok).data
        val reply = (api.sendSessionChat(sid, "预算1500，要独立腰托，给我几个参考型号", BuyerTarget.SELF) as EngineResult.Ok).data

        assertTrue(reply.readyForCapture)
        assertEquals(listOf("人体工学椅 1500内 独立腰托 4级气杆"), reply.searchKeywords)
        // 无缺点的条目必须被硬过滤掉，仅保留有明确缺点与出处的条目
        assertEquals(1, reply.referenceModels.size)
        val ref = reply.referenceModels.first()
        assertEquals("参考款A", ref.name)
        assertTrue(ref.drawbacks.contains("头枕偏硬"))
        assertEquals("品牌公开参数页", ref.sourceTitle)
        assertEquals("待核验 · 非购买建议", ref.unverifiedLabel)

        // 重建引擎实例验证持久化恢复完整
        val reloaded = EngineApiImpl(rootDir = root, uriReader = UriReader { null }, chatClientProvider = { model })
        val history = (reloaded.listSessionChatHistory(sid) as EngineResult.Ok).data
        val lastAssistant = history.last()
        assertEquals(1, lastAssistant.referenceModels.size)
        assertEquals("参考款A", lastAssistant.referenceModels.first().name)
        assertEquals(1, lastAssistant.searchKeywords.size)
    }

    private fun waitForMaterials(api: EngineApiImpl, sid: String, expected: Int): List<com.emptor.engine.api.MaterialInfo> {
        repeat(40) {
            val rows = (api.getMaterials(sid) as? EngineResult.Ok)?.data.orEmpty()
            if (rows.size >= expected) return rows
            Thread.sleep(50)
        }
        error("materials not persisted in time")
    }
}
