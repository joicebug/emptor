package com.emptor.engine.analyze

import com.emptor.engine.view.Align
import com.emptor.engine.view.ExtractorVersion
import com.emptor.engine.view.Fixtures
import com.emptor.engine.view.Kind
import com.emptor.engine.view.ViewDoc
import com.emptor.engine.view.ViewItem
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * 真模型的冒烟用例——**默认不跑**，只在本地配了 key 且显式打开时跑：
 *
 * ```powershell
 * gradlew :engine:testDebugUnitTest --tests '*LiveModelSmokeTest*' -Demtpor.live=true
 * ```
 *
 * 它不验「答得好不好」（那要靠 B 的 golden 对比），只验三件事：
 * 端点/key/模型名真的通、返回的东西能过 points schema、模型没瞎编 material_id。
 * 所以它不算 CI 的一部分：没有 key 的机器上 `assumeTrue` 直接跳过，不会红。
 */
class LiveModelSmokeTest {

    @Test
    fun `真模型能把 fixture 文本拆成合规的点`() {
        assumeTrue("默认不跑真网络，加 -Demtpor.live=true 才跑", System.getProperty("emptor.live") == "true")

        val config = ModelConfig(
            System.getProperty("emptor.model.baseUrl").orEmpty(),
            System.getProperty("emptor.model.apiKey").orEmpty(),
            System.getProperty("emptor.model.name").orEmpty(),
        ).takeIf { it.runtimeValid() }
        assumeTrue("local.properties 里没配 emptor.model.*，跳过", config != null)

        val text = Fixtures.usedCamera("texts/mt_0003.txt").readText(Charsets.UTF_8)
        val view = textView(text)

        val prompts = PromptRepository(DirTextSource(File(Fixtures.repoRoot, "prompts")))
        val schemas = SchemaRepository(DirTextSource(File(Fixtures.repoRoot, "contracts/schemas")))
        val analyzer = Analyzer(HttpModelClient(config!!), prompts, schemas)

        val doc = runBlocking { analyzer.extract(view) }

        println("=== 模型吐出 ${doc.points.size} 条点 ===")
        doc.points.forEach { println("${it.dim} | ${it.state} | ${it.valueRaw} | quote=${it.quote}") }
        doc.unreadable.forEach { println("读不出：${it.box} ${it.why}") }

        assertTrue("一条点都没出，模型或提示词有问题", doc.points.isNotEmpty())
        val texts = view.items.map { it.text }
        doc.points.forEach { point ->
            // MISSING 状态允许没有 quote，那种点不参与子串核对
            val quote = point.quote ?: return@forEach
            assertTrue(
                "quote 不在原文里：$quote",
                texts.any { t -> t.replace(" ", "").contains(quote.replace(" ", "")) },
            )
        }
    }

    /** fixture 的文本材料按 ② 的口径造 View：一行一条、box 恒 null、depth 0。 */
    private fun textView(text: String): ViewDoc = ViewDoc(
        materialId = "mt_0003",
        kind = Kind.TEXT,
        width = 0,
        height = 0,
        extractorVersion = ExtractorVersion.TEXT,
        pageKind = null,
        items = text.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { ViewItem(it, null, Align.LEFT, 0, "") }
            .toList(),
    )
}