package com.emptor.engine.api

import com.emptor.engine.analyze.PromptRepository
import com.emptor.engine.analyze.TextSource
import com.emptor.engine.group.GroupStore
import com.emptor.engine.precaution.PrecautionService
import com.emptor.engine.precaution.PrecautionStore
import com.emptor.engine.store.MaterialStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** 提示层接口的接线：生成后的盘上数据能被 [EngineApi.listPrecautions] 读到，[EngineApi.setUseCase] 能写。 */
class EngineApiPrecautionTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val root get() = tmp.root

    private fun service(): PrecautionService = PrecautionService(
        rootDir = root,
        client = null,
        prompts = PromptRepository(TextSource { null }),
        materials = MaterialStore(root) { true },
        groups = GroupStore(root),
    )

    @Test
    fun `生成后的提示层能被接口读到，用途能写`() {
        val api = EngineApiImpl(root, uriReader = { null }, precaution = service())
        val sessionId = (api.createSession("测试会话") as EngineResult.Ok<String>).data

        PrecautionStore(root).save(
            Precaution(
                sessionId = sessionId,
                sessionDimensions = listOf(
                    PrecautionDimension(
                        "sd_0001",
                        "气压杆等级",
                        "等级越高，承重与安全性越好",
                        source = PrecautionSource("COMMON"),
                    ),
                ),
                groups = listOf(
                    PrecautionGroup(
                        groupKey = "grp_0001",
                        product = PrecautionProduct("人体工学椅"),
                        checks = listOf(PrecautionCheck("sd_0001", "UNVERIFIABLE")),
                    ),
                ),
            ),
        )

        val got = api.listPrecautions(sessionId) as EngineResult.Ok<Precaution>
        assertEquals(1, got.data.sessionDimensions.size)
        assertEquals("sd_0001", got.data.groups.single().checks.single().dimId)

        val filtered = api.listPrecautions(sessionId, "grp_missing") as EngineResult.Ok<Precaution>
        assertTrue(filtered.data.groups.isEmpty())

        val useCase = api.setUseCase(sessionId, " 办公室久坐 ", listOf("办公", "办公")) as EngineResult.Ok<PrecautionUseCase>
        assertEquals("办公室久坐", useCase.data.raw)
        assertEquals(listOf("办公"), useCase.data.tags)
    }

    @Test
    fun `没有提示层服务时 setUseCase 报 E_INVALID_ACTION`() {
        val api = EngineApiImpl(root, uriReader = { null })
        val sessionId = (api.createSession("第二个会话") as EngineResult.Ok<String>).data
        val err = api.setUseCase(sessionId, "办公", emptyList()) as EngineResult.Err
        assertEquals("E_INVALID_ACTION", err.code)
    }
}
