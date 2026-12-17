package com.emptor.app

import com.emptor.app.ui.UiStatus
import com.emptor.app.ui.products.*
import com.emptor.engine.api.EngineResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class PrecautionPresentationTest {
    private val root = generateSequence(File(requireNotNull(System.getProperty("user.dir")))) { it.parentFile }
        .first { File(it, "contracts/fixtures/used-camera/precaution.json").isFile }
    private val fixture = File(root, "contracts/fixtures/used-camera/precaution.json").readText()
    private val report = parsePrecautionPreview(fixture)

    @Test fun realEngineAdapterReadsAndSavesWithoutFabricatingGeneratedReport() = runTest {
        val dir = kotlin.io.path.createTempDirectory("precaution-adapter").toFile()
        try {
            val service = com.emptor.engine.precaution.PrecautionService(
                rootDir = dir, client = null,
                prompts = com.emptor.engine.analyze.PromptRepository(com.emptor.engine.analyze.TextSource { null }),
                materials = com.emptor.engine.store.MaterialStore(dir) { true },
                groups = com.emptor.engine.group.GroupStore(dir),
            )
            val engine = com.emptor.engine.api.EngineApiImpl(dir, uriReader = { null }, precaution = service)
            val sessionId = (engine.createSession("测试") as EngineResult.Ok<String>).data
            val gateway = EnginePrecautionGateway(engine)
            val before = gateway.list(sessionId, null) as EngineResult.Ok<PrecautionReport?>
            assertTrue(before.data!!.dimensions.isEmpty())
            val saved = gateway.setUseCase(sessionId, PurchaseUseCase("旅行", listOf("视频"))) as EngineResult.Ok<PurchaseUseCase>
            assertEquals(PurchaseUseCase("旅行", listOf("视频")), saved.data)
            val after = gateway.list(sessionId, null) as EngineResult.Ok<PrecautionReport?>
            assertTrue(after.data!!.dimensions.isEmpty())
            assertNull(after.data!!.useCase)
            val generated = com.emptor.engine.api.Precaution(
                sessionId = sessionId, useCase = com.emptor.engine.api.PrecautionUseCase("旅行", listOf("视频")),
                sessionDimensions = listOf(com.emptor.engine.api.PrecautionDimension("sd_0001", "快门数", "损耗",
                    source = com.emptor.engine.api.PrecautionSource("SEARCHED", "OFFICIAL", "https://example.com", "规格", "原文", 0L))),
                groups = listOf(com.emptor.engine.api.PrecautionGroup("grp_0001", com.emptor.engine.api.PrecautionProduct("相机"),
                    listOf(com.emptor.engine.api.PrecautionCheck("sd_0001", "PRESENT", "mt_0001", "快门数 100", actualValue = "100")))),
            )
            // Verify the presentation projection through the public API, not D's internal store.
            val reportEngine = object : com.emptor.engine.api.EngineApi by engine {
                override fun listPrecautions(sessionId: String, groupKey: String?) =
                    EngineResult.Ok(generated.copy(groups = generated.groups.filter { groupKey == null || it.groupKey == groupKey }))
            }
            val reportGateway = EnginePrecautionGateway(reportEngine)
            val read = (reportGateway.list(sessionId, "grp_0001") as EngineResult.Ok<PrecautionReport?>).data!!
            assertEquals("旅行", read.useCase?.raw)
            assertEquals("1970-01-01T00:00:00Z", read.dimensions.single().source.fetchedAt)
            assertEquals("快门数 100", read.groups.single().checks.single().anchor?.quote)
            assertTrue((reportGateway.list(sessionId, "grp_missing") as EngineResult.Ok<PrecautionReport?>).data!!.groups.isEmpty())
        } finally { dir.deleteRecursively() }
    }

    @Test fun fixtureRendersBothLevelsWithoutInventingChecks() {
        assertEquals(fixture.trim(), File(root, "app/src/debug/assets/precaution_preview.json").readText().trim())
        assertEquals("旅行拍视频和照片", report.useCase?.raw)
        assertEquals(listOf("快门数", "成色与外观", "视频规格"), report.dimensions.map { it.name })
        val group = report.groups.single()
        assertEquals(report.dimensions.map { it.id }, group.checks.map { it.dimensionId })
        assertEquals(listOf("PRESENT", "PRESENT", "ABSENT"), group.checks.map { it.status })
        assertEquals("发票与保修", group.extras.single().name)
        assertEquals("UNKNOWN", group.checks.last().requirement?.verdict)
        assertNull(group.checks.last().requirement?.actualValue)
        assertEquals("材料没写，去问卖家", requirementLabel("UNKNOWN"))
    }

    @Test fun labelsAndUrlsKeepVerifiedAndUnverifiedApart() {
        assertEquals("模型常识 · 无外部出处", sourceBadge(report.dimensions.first().source))
        val official = report.dimensions.last().source
        assertEquals("已核验 · 官方资料", sourceBadge(official))
        assertEquals("https://www.sonystyle.com.cn/products/ilc/ilce_7m3/ilce_7m3.html", sourceLink(official))
        val thirdParty = official.copy(tier = "THIRD_PARTY")
        assertEquals("已核验 · 第三方资料", sourceBadge(thirdParty))
        assertEquals("未核验", sourceBadge(official.copy(kind = "UNVERIFIED")))
        assertNull(sourceLink(official.copy(url = "intent://example")))
        assertNull(sourceLink(official.copy(kind = "COMMON")))
        assertEquals("材料未见可核实的说明", parameterStatus("UNVERIFIABLE"))
        assertEquals("低于参考要求，可能不足以满足该用途", requirementLabel("BELOW"))
    }

    @Test fun samePageMergesIntoOneSourceRegardlessOfCaseFragmentOrTrailingSlash() {
        val base = report.dimensions.last().source
        val sources = externalSources(
            listOf(
                "视频规格" to base,
                "帧率" to base.copy(url = "https://WWW.SONYSTYLE.COM.CN/products/ilc/ilce_7m3/ilce_7m3.html#specs"),
                "存储卡槽" to base.copy(url = "https://www.sonystyle.com.cn/products/ilc/ilce_7m3/ilce_7m3.html/"),
            )
        )
        assertEquals("https://www.sonystyle.com.cn/products/ilc/ilce_7m3/ilce_7m3.html", normalizeSourceUrl(base.url))
        assertEquals(1, sources.size)
        assertEquals(listOf("视频规格", "帧率", "存储卡槽"), sources.single().params.map { it.name })
        assertEquals(listOf("3840x2160(30p"), sources.single().quotes)
        assertEquals("2026-12-13T00:12:00+08:00", sources.single().fetchedAt)
        assertEquals("已核验 · 官方资料", externalSourceBadge(sources.single()))
        assertEquals("www.sonystyle.com.cn", sourceHost(sources.single().url))
    }

    @Test fun verifiedEntryOutranksUnverifiedForTheSameUrl() {
        val unverified = ParameterSource("UNVERIFIED", null, "https://k.sony.com/a", "第三方评测", null, null)
        val verified = ParameterSource("SEARCHED", "THIRD_PARTY", "https://k.sony.com/a/", "第三方评测", "实测 4K 30p", "2026-12-13")
        val sources = externalSources(listOf("视频规格" to unverified, "快门寿命" to verified))
        assertEquals(1, sources.size)
        assertEquals(SOURCE_VERIFIED, sources.single().verification)
        assertEquals("已核验 · 第三方资料", externalSourceBadge(sources.single()))
        assertEquals(listOf("视频规格", "快门寿命"), sources.single().params.map { it.name })
        assertEquals(listOf("实测 4K 30p"), sources.single().quotes)
    }

    @Test fun modelCommonKnowledgeStaysOutOfTheExternalSourceList() {
        val sources = externalSources(
            listOf("快门数" to ParameterSource("COMMON"), "成色" to ParameterSource("COMMON"), report.dimensions.last().let { it.name to it.source })
        )
        assertEquals(1, sources.size)
        assertEquals(listOf("视频规格"), sources.single().params.map { it.name })
        assertTrue(hasExternalSource(report.dimensions.last().source))
        assertFalse(hasExternalSource(report.dimensions.first().source))
        val summary = sourceSummary(sources, 2)
        assertTrue(summary, summary.contains("来源 1 个") && summary.contains("已核验 1") &&
            summary.contains("未核验 0") && summary.contains("无外部出处 2 项"))
    }

    @Test fun unusableUrlStaysVisibleButNeverBecomesAClickableLink() {
        val broken = report.dimensions.last().source.copy(url = "intent://example")
        assertEquals(SOURCE_INVALID, verificationOf(broken))
        assertNull(sourceLink(broken))
        assertEquals("未核验 · 出处网址打不开", sourceBadge(broken))
        val sources = externalSources(listOf("视频规格" to broken))
        assertEquals(1, sources.size)
        assertEquals(SOURCE_INVALID, sources.single().verification)
        assertEquals("intent://example", sources.single().url)
        assertEquals("未核验 · 出处网址打不开", externalSourceBadge(sources.single()))
    }

    @Test fun brokenUrlCountsAsUnverifiedInSummaries() {
        val broken = report.dimensions.last().source.copy(url = "intent://example")
        val sources = externalSources(listOf("视频规格" to broken))
        val summary = sourceSummary(sources, 1)
        assertTrue(summary, summary.contains("来源 1 个") && summary.contains("已核验 0") &&
            summary.contains("未核验 1") && summary.contains("无外部出处 1 项"))
        val checks = report.groups.single().checks.map { check ->
            check.external?.let { check.copy(external = it.copy(source = broken)) } ?: check
        }
        assertTrue(productVerdictSummary(checks).contains("外部标称里 2 条未核验"))
    }

    @Test fun sourceUrlKeepsPortAndIgnoresFragmentAndTrailingSlash() {
        assertEquals("https://shop.example:8443/a", normalizeSourceUrl("HTTPS://Shop.Example:8443/a/#x"))
        assertNotEquals(
            normalizeSourceUrl("https://shop.example:8443/a"),
            normalizeSourceUrl("https://shop.example/a"),
        )
    }

    @Test fun verifiedSourcesSortBeforeUnverifiedAndUnusableOnes() {
        val sources = externalSources(
            listOf(
                "保修" to ParameterSource("SEARCHED", "OFFICIAL", "intent://x", "官方页", "4K", null),
                "快门" to ParameterSource("UNVERIFIED", null, "https://forum.example/t/1", "论坛", null, null),
                "视频" to report.dimensions.last().source,
            )
        )
        assertEquals(
            listOf(SOURCE_VERIFIED, SOURCE_UNVERIFIED, SOURCE_INVALID),
            sources.map { it.verification }
        )
    }

    @Test fun productExternalsMergeWithDimensionSourceOnTheSamePage() {
        val group = report.groups.single()
        val sources = productSources(report, group)
        assertEquals(1, sources.size)
        assertEquals(SOURCE_VERIFIED, sources.single().verification)
        assertEquals(listOf("快门数", "视频规格"), sources.single().params.map { it.name })
        assertEquals(listOf("3840x2160(30p"), sources.single().quotes)
        assertEquals("已核验 · 官方资料", externalSourceBadge(sources.single()))
    }

    /** 来源卡的整体徽章是 VERIFIED，也不能把快门数那条 UNVERIFIED 的外部标称说成已核验。 */
    @Test fun mergedSourceKeepsTheWeakestVerificationPerParameter() {
        val refs = productSources(report, report.groups.single()).single().params
        assertEquals(SOURCE_UNVERIFIED, refs.single { it.name == "快门数" }.verification)
        assertEquals(SOURCE_VERIFIED, refs.single { it.name == "视频规格" }.verification)
        assertEquals("快门数 · 该条未核验", paramRefLabel(refs.single { it.name == "快门数" }))
        assertEquals("视频规格", paramRefLabel(refs.single { it.name == "视频规格" }))
        assertEquals("快门数 · 该条未核验（网址打不开）",
            paramRefLabel(ParamRef("快门数", SOURCE_INVALID)))
    }

    @Test fun fetchTimeShowsALocalClockAndKeepsUnparsableValuesAsIs() {
        val formatted = formatFetchedAt(report.dimensions.last().source.fetchedAt)
        assertTrue(formatted, formatted?.matches(Regex("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}")) == true)
        assertEquals("刚刚", formatFetchedAt("刚刚"))
        assertNull(formatFetchedAt("  "))
        assertEquals("同型号", externalMatchLabel("EXACT"))
        assertEquals("同系列，未确认具体版本", externalMatchLabel("SERIES"))
        assertNull(externalMatchLabel("UNKNOWN"))
        assertEquals("同型号", externalMatchShort("EXACT"))
        assertEquals("同系列，未确认具体版本", externalMatchShort("SERIES"))
        assertNull(externalMatchShort("UNKNOWN"))
    }

    @Test fun productSummaryOnlyMentionsProblemsThatActuallyExist() {
        val group = report.groups.single()
        val summary = productVerdictSummary(group.checks + group.extras)
        assertTrue(summary, summary.contains("需问卖家 1 项"))
        assertTrue(summary, summary.contains("外部标称里 1 条未核验"))
        assertFalse(summary.contains("低于参考要求"))
        assertEquals("没有低于参考要求的项，也不代表材料完整。", productVerdictSummary(listOf(group.checks[1])))
        assertEquals("没有低于参考要求的项，也不代表材料完整。", productVerdictSummary(
            listOf(group.checks.first().copy(external = group.checks.first().external?.copy(
                source = group.checks.last().external!!.source)))
        ))
    }

    @Test fun onlyPresentMaterialInCurrentProductCanOpenAnAnchor() {
        val check = report.groups.single().checks.first()
        assertEquals("快门数大概 1.2 万", parameterAnchor(check, setOf("mt_0001"))?.quote)
        assertNull(parameterAnchor(check, setOf("mt_0002")))
        assertNull(parameterAnchor(check.copy(status = "ABSENT"), setOf("mt_0001")))
        assertNull(parameterAnchor(check.copy(status = "UNVERIFIABLE"), setOf("mt_0001")))
        assertEquals("个人闲置 无发票", parameterAnchor(report.groups.single().extras.single(), setOf("mt_0002"))?.quote)
    }

    @Test fun inputEnforcesCurrentEngineLimits() {
        assertEquals(PurchaseUseCase("旅行", listOf("照片", "视频")), parseUseCase(" 旅行 ", "照片，视频、照片"))
        assertFalse(validUseCase(PurchaseUseCase("", emptyList())))
        assertTrue(validUseCase(PurchaseUseCase("x".repeat(100), List(5) { "a".repeat(20) })))
        assertFalse(validUseCase(PurchaseUseCase("x".repeat(101), emptyList())))
        assertFalse(validUseCase(parseUseCase("", "1,2,3,4,5,6")))
        assertFalse(validUseCase(PurchaseUseCase("", listOf("a".repeat(21)))))
    }

    @Test fun unavailableAndMismatchedReportsNeverBecomeRealResults() = runTest {
        val controller = PrecautionController(this, { report.sessionId })
        controller.refresh(report.sessionId)
        controller.save(report.sessionId, PurchaseUseCase("旅行", emptyList()))
        assertFalse(controller.state.value.available)
        assertEquals(UiStatus.EMPTY, controller.state.value.data.status)
        assertNull(controller.state.value.data.value)
        assertEquals(UiStatus.ERROR, reportState(EngineResult.Ok(report), "other").status)
        assertEquals(UiStatus.ERROR, reportState(EngineResult.Err("E_NOT_CONNECTED", ""), report.sessionId).status)
        assertEquals(UiStatus.EMPTY, reportState(EngineResult.Ok(null), report.sessionId).status)
    }

    @Test fun saveRefreshesCurrentProductWithoutCancellingExplicitUserWrite() = runTest {
        val calls = mutableListOf<String?>()
        val pending = CompletableDeferred<EngineResult<PurchaseUseCase>>()
        val gateway = object : PrecautionGateway {
            override val available = true
            override suspend fun list(sessionId: String, groupKey: String?): EngineResult<PrecautionReport?> {
                calls.add(groupKey)
                return EngineResult.Ok(report)
            }
            override suspend fun setUseCase(sessionId: String, input: PurchaseUseCase) = pending.await()
        }
        val controller = PrecautionController(this, { report.sessionId }, gateway, StandardTestDispatcher(testScheduler))
        controller.refresh(report.sessionId)
        advanceUntilIdle()
        assertEquals(UiStatus.READY, controller.state.value.data.status)
        controller.save(report.sessionId, PurchaseUseCase("新用途", emptyList()))
        runCurrent()
        val key = report.groups.single().groupKey
        controller.refresh(report.sessionId, key)
        assertTrue(controller.state.value.saving)
        assertNull(controller.state.value.scoped(report.sessionId).data.value)
        pending.complete(EngineResult.Ok(PurchaseUseCase("新用途", emptyList())))
        advanceUntilIdle()
        assertEquals(listOf(null, key), calls)
        assertEquals(PurchaseUseCase("新用途", emptyList()), controller.state.value.savedUseCase)
        assertEquals(report.useCase, controller.state.value.data.value?.useCase)
        assertEquals(PrecautionScope(report.sessionId, key), controller.state.value.scope)
        assertFalse(controller.state.value.saving)
        assertEquals(UiStatus.READY, controller.state.value.data.status)
    }

    @Test fun latePreviousSessionResponseCannotPopulateNewSession() = runTest {
        var current = report.sessionId
        val pending = CompletableDeferred<EngineResult<PrecautionReport?>>()
        val gateway = object : PrecautionGateway {
            override val available = true
            override suspend fun list(sessionId: String, groupKey: String?) =
                if (sessionId == report.sessionId) pending.await() else EngineResult.Ok(null)
            override suspend fun setUseCase(sessionId: String, input: PurchaseUseCase) = EngineResult.Ok(input)
        }
        val controller = PrecautionController(this, { current }, gateway, StandardTestDispatcher(testScheduler))
        controller.refresh(current)
        runCurrent()
        current = "ses_other"
        controller.refresh(current)
        pending.complete(EngineResult.Ok(report))
        advanceUntilIdle()
        assertEquals(PrecautionScope(current, null), controller.state.value.scope)
        assertEquals(UiStatus.EMPTY, controller.state.value.data.status)
        assertNull(controller.state.value.data.value)
    }
}
