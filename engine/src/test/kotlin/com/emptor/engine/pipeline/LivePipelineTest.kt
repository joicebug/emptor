package com.emptor.engine.pipeline

import com.emptor.engine.analyze.AnalysisService
import com.emptor.engine.analyze.Analyzer
import com.emptor.engine.analyze.DirTextSource
import com.emptor.engine.analyze.HttpModelClient
import com.emptor.engine.analyze.ModelConfig
import com.emptor.engine.analyze.PromptRepository
import com.emptor.engine.analyze.SchemaRepository
import com.emptor.engine.compare.CompareService
import com.emptor.engine.compare.ConfirmRules
import com.emptor.engine.verify.Allowlist
import com.emptor.engine.outbound.HttpPageFetcher
import com.emptor.engine.store.MaterialStore
import com.emptor.engine.store.SessionStore
import com.emptor.engine.verify.Verifier
import com.emptor.engine.verify.VerifyService
import com.emptor.engine.view.ViewBuilder
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * ⑥ 真机跑一遍：真模型 + 真抓网页，从三份 fixture 材料一路跑到确认点。
 *
 * 默认跳过：`'-Pemptor.live=true'` 且 `local.properties` 里有端点与 key 才跑。
 * 断言只看「链子没断」——出点数量、job 成败、报告能读回；具体文案每个模型都不同，不比对。
 */
class LivePipelineTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val live = System.getProperty("emptor.live") == "true"

    @Test
    fun `三份 fixture 材料跑完整条链`() = runBlocking {
        assumeTrue("没开 -Pemptor.live=true，跳过真机联调", live)
        val maybe = ModelConfig(
            System.getProperty("emptor.model.baseUrl").orEmpty(),
            System.getProperty("emptor.model.apiKey").orEmpty(),
            System.getProperty("emptor.model.name").orEmpty(),
        ).takeIf { it.runtimeValid() }
        assumeTrue("local.properties 没配模型端点或 key，跳过", maybe != null)
        val config = maybe ?: return@runBlocking

        val repo = repoRoot()
        val root = tmp.newFolder("engine")
        val sessions = SessionStore(root)
        val store = MaterialStore(root, sessions::exists)
        val session = sessions.create("真机联调")

        val text = File(repo, "contracts/fixtures/used-camera/texts/mt_0003.txt").readText(Charsets.UTF_8)
        store.stageText(
            sessionId = session.sessionId,
            sourceApp = "com.taobao.taobao",
            text = text,
            trigger = "USER_PASTE",
        )
        listOf("mt_0001.png", "mt_0002.png").forEach { name ->
            store.stageImage(
                sessionId = session.sessionId,
                sourceApp = "com.taobao.taobao",
                bytes = File(repo, "contracts/fixtures/used-camera/images/$name").readBytes(),
                trigger = "USER_SHARE",
                width = 1080,
                height = 1920,
            )
        }

        val prompts = PromptRepository(DirTextSource(File(repo, "prompts")))
        val schemas = SchemaRepository(DirTextSource(File(repo, "contracts/schemas")))
        val viewBuilder = ViewBuilder(root)
        val client = HttpModelClient(config)
        val analysis = AnalysisService(root, viewBuilder, Analyzer(client, prompts, schemas))
        val fetcher = HttpPageFetcher(Allowlist.load(File(repo, "tools/allowlist.txt")))
        val verify = VerifyService(
            materialsDir = root,
            viewBuilder = viewBuilder,
            analysis = analysis,
            client = client,
            prompts = prompts,
            verifier = Verifier(),
            fetcher = fetcher,
        )
        val compare = CompareService(
            materialsDir = root,
            client = client,
            prompts = prompts,
            rules = ConfirmRules(),
        )
        val pipeline = Pipeline(
            viewBuilder = viewBuilder,
            materialsOf = store::bySession,
            reportDir = root,
            analysis = analysis,
            verify = verify,
            compare = compare,
        )

        val report = pipeline.run(session.sessionId, "job_live_1")
        println("真机报告：$report")

        assertEquals("只有 TEXT 能建出 View（JVM 里没有 ML Kit）", 1, report.viewed)
        assertTrue("至少一份材料要出点，实际 ${report.analyzed}", report.analyzed >= 1)
        assertTrue("链子不该有失败，实际 ${report.failures}", report.failures.isEmpty())
        assertEquals("两张图应记 skipped", 2, report.skipped.size)

        val reloaded = pipeline.loadReport("job_live_1", session.sessionId)
        assertEquals(report.viewed, reloaded?.viewed)
        // 只有一份 TEXT 材料时 ④ 出不了四类结论（矛盾的判据要多来源），⑤ 自然 0 条确认点；
        // 所以这里只验「有确认点就必须落盘」，不强制一定有
        if (report.points > 0) {
            assertTrue(
                "有确认点就该落盘",
                File(root, "materials/${session.sessionId}/confirm_points.json").isFile,
            )
        }
    }

    private fun repoRoot(): File {
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        while (dir != null) {
            if (File(dir, "contracts/fixtures/used-camera").isDirectory) return dir
            dir = dir.parentFile
        }
        error("找不到仓库根（没有 contracts/fixtures/used-camera）")
    }
}