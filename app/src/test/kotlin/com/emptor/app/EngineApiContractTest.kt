package com.emptor.app

import com.emptor.app.data.PointAction
import com.emptor.app.ui.UiStatus
import com.emptor.engine.api.EngineApi
import com.emptor.engine.api.JobSkip
import com.emptor.engine.api.JobStatus
import com.emptor.engine.api.SummaryState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 接口④ 的方法集合被冻结，加方法要 A 点头。
 * 2026-11-18：A 在 `app/docs/A_TO_D_DECISIONS_20261118.md` 同意加 `getMaterialText` / `listPoints`，
 * 冻结集从 9 个变 11 个；`JobStatus` 同时多了 `skipped` / `truncated` 两个带默认值的字段（不改调用）。
 * 2026-11-30：按 contracts/README.md §10 和 main 5add158，增加商品组三接口。
 * 2026-12-04：登记已上线的改组名与逐行读取，以及 B02 的定向抓屏入库。
 * 2026-12-13：提示层（Precaution）两接口（contracts/README §12）。
 * 2026-12-17：加 `deleteSession`（硬删交易：会话连同材料原文、记录、报告一起清理），
 * 交易目录与会话详情两处需要删除入口。**这条要 A 点头才能留**，不然从冻结集里去掉。
 * 2026-12-22：省赛购买旅程 M1—M5 共 14 个接口（contracts/README §13、D 接口交接 20261222），
 * A 侧已按该交接接入，冻结集同步扩充。
 * 2026-12-23：P0-03 误合并后人工拆组与撤销（A/D 联调，contracts/README §10），
 * 加 `createGroup`（返回新建的 ProductGroup，title 可空）与 `undoLastGroupChange`。
 * 2026-12-24：M4 无会话补录旧单（contracts/README §13.1）加 `recordManualPurchase(ManualPurchaseDraft)`。
 * 2026-12-26：v4.0 会话式多模态整理、端侧本地 RAG 与异步公开规格补查（docs/plan/v4重构说明与分工.md）
 * 加 `currentModelName`、`generateChatCards`、`askGlobalChat`、`listGlobalChatHistory`、
 * `clearGlobalChatHistory`、`listRagChunks`、`setRagChunkAuthorized`、`deleteRagChunk`、`lookupMissingSpecs`。
 */
class EngineApiContractTest {
    @Test
    fun frozenEngineMethods() {
        assertEquals(
            setOf("createSession", "setScreenRead", "getMaterials", "getSessionSummary",
                "getPointDetail", "listPoints", "getMaterialText", "getAnchorImage", "getMaterialLines",
                "submitMaterials", "saveProductCapture", "analyzeCapturedMaterials", "recordAction", "getJobStatus",
                "listSessions", "endSession", "getAnalysisStatus", "listJobs", "retryAnalysis",
                "listGroups", "setMaterialGroup", "createGroup", "undoLastGroupChange",
                "getGroupTable", "renameGroup", "listUnverifiedLeads",
                "listPrecautions", "setUseCase", "deleteSession",
                // 省赛 M1—M5（contracts/README §13）：需求、报价、决策对照、已购履约、偏好。
                "saveIntent", "listOffers", "confirmOffer", "getDecision", "comparePaid",
                "savePurchase", "recordManualPurchase", "listPurchases", "getPurchase", "deletePurchase",
                "appendOutcome", "listOutcomes",
                "listPreferences", "savePreference", "revokePreference",
                // v4.0 会话式多模态整理、端侧 RAG 与异步公开规格补查。
                "currentModelName", "generateChatCards", "askGlobalChat",
                "listGlobalChatHistory", "clearGlobalChatHistory",
                "listRagChunks", "setRagChunkAuthorized", "deleteRagChunk",
                "lookupMissingSpecs", "transcribeAudio",
                "listSessionChatHistory", "sendSessionChat"),
            EngineApi::class.java.declaredMethods.map { it.name }.toSet(),
        )
        assertEquals(2, EngineApi::class.java.declaredMethods.count { it.name == "getPointDetail" })
        assertEquals(2, EngineApi::class.java.declaredMethods.count { it.name == "recordAction" })
    }

    @Test
    fun groupMethodsMatchV11Contract() {
        val methods = EngineApi::class.java
        val rename = methods.getDeclaredMethod("renameGroup",String::class.java,String::class.java,String::class.java)
        assertEquals("com.emptor.engine.api.EngineResult<java.util.List<com.emptor.engine.api.ProductGroup>>", rename.genericReturnType.typeName)
        val move = methods.getDeclaredMethod("setMaterialGroup", String::class.java, List::class.java, String::class.java)
        assertEquals("com.emptor.engine.api.EngineResult<java.util.List<com.emptor.engine.api.ProductGroup>>", move.genericReturnType.typeName)
        val create = methods.getDeclaredMethod("createGroup", String::class.java, List::class.java, String::class.java)
        assertEquals("com.emptor.engine.api.EngineResult<com.emptor.engine.api.ProductGroup>", create.genericReturnType.typeName)
        val undo = methods.getDeclaredMethod("undoLastGroupChange", String::class.java)
        assertEquals("com.emptor.engine.api.EngineResult<java.util.List<com.emptor.engine.api.ProductGroup>>", undo.genericReturnType.typeName)
        assertEquals("com.emptor.engine.api.EngineResult<com.emptor.engine.api.GroupTable>",
            methods.getDeclaredMethod("getGroupTable", String::class.java).genericReturnType.typeName)
        assertEquals("com.emptor.engine.api.EngineResult<java.util.List<com.emptor.engine.api.ProductGroup>>",
            methods.getDeclaredMethod("listGroups", String::class.java).genericReturnType.typeName)
    }

    @Test
    fun jobStatusCarriesUnprocessedMaterials() {
        val status = JobStatus("job_1", com.emptor.engine.api.JobState.DONE)
        assertTrue(status.skipped.isEmpty())
        assertTrue(status.truncated.isEmpty())
        val withSkip = status.copy(skipped = listOf(JobSkip("mt_0002", "E_NO_IMAGE 图片没 OCR")))
        assertEquals("mt_0002", withSkip.skipped.single().materialId)
    }

    @Test
    fun uiStatesAreNotBusinessOrJobStates() {
        assertEquals(listOf("LOADING", "EMPTY", "ERROR", "READY"), UiStatus.entries.map { it.name })
        assertEquals(listOf("EMPTY", "READY"), SummaryState.entries.map { it.name })
        assertEquals(setOf("CONFIRMED", "SKIPPED", "FALSE_POSITIVE", "SUPPLEMENTED"),
            PointAction.entries.map { it.name }.toSet())
    }

    @Test
    fun textAnchorsHaveNullBox() {
        val anchor = com.emptor.engine.api.Anchor("mt_0003", null, "运费到付")
        assertTrue(anchor.box == null)
    }
}
