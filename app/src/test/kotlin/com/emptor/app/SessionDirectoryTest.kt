package com.emptor.app

import com.emptor.app.domain.ActiveSession
import com.emptor.app.fixture.AwaitingEngineApi
import com.emptor.app.ui.UiStatus
import com.emptor.app.ui.session.SessionViewModel
import com.emptor.engine.api.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class SessionDirectoryTest {
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun archiveReadsMultipleSessionsWithoutChangingActiveTransaction() = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val models = TestViewModels()
        try {
            val active = ActiveSession().apply { activate("ses_active") }
            val a = SessionInfo("ses_active", "A", 1L)
            val b = SessionInfo("ses_other", "B", 2L)
            val engine = object : EngineApi by AwaitingEngineApi() {
                override fun listSessions() = EngineResult.Ok(listOf(a, b))
                override fun getMaterials(sessionId: String): EngineResult<List<MaterialInfo>> =
                    EngineResult.Ok(if (sessionId == a.sessionId)
                        listOf(MaterialInfo("mt_0001", "TEXT", null, 1L, 1, "PROMOTED"),
                            MaterialInfo("mt_deleted", "TEXT", null, 3L, 2, "DELETED"))
                    else listOf(MaterialInfo("mt_0002", "TEXT", null, 2L, 1, "PROMOTED")))
                override fun getMaterialText(materialId: String) = EngineResult.Ok("original:$materialId")
            }
            val model = models.track(SessionViewModel(engine, active))
            model.refreshArchive()
            val rows = withTimeout(5000) { model.archive.first { it.status == UiStatus.READY } }.value.orEmpty()
            assertEquals(listOf("mt_0002", "mt_0001"), rows.map { it.material.materialId })
            model.loadArchiveMaterial(rows.first())
            val text = withTimeout(5000) { model.archiveText.first { it.status == UiStatus.READY } }
            assertEquals("original:mt_0002", text.value)
            assertEquals("ses_active", active.id.value)
        } finally {
            models.close()
            Dispatchers.resetMain()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun explicitlyCreatedUnnamedSessionUsesIdFromEngine() = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val models = TestViewModels()
        try {
            val active = ActiveSession()
            val engine = object : EngineApi by AwaitingEngineApi() {
                override fun createSession(title: String): EngineResult<String> {
                    assertEquals("", title)
                    return EngineResult.Ok("ses_from_engine")
                }
            }
            val model = models.track(SessionViewModel(engine, active))
            model.createSession("")
            val state = withTimeout(5000) { model.ui.first { it.sessionId == "ses_from_engine" && !it.changing } }
            assertEquals("ses_from_engine", state.sessionId)
            assertEquals("ses_from_engine", active.id.value)
        } finally {
            models.close()
            Dispatchers.resetMain()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun deletingCurrentSessionClearsActiveSessionAndShowsNotice() = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val models = TestViewModels()
        try {
            val active = ActiveSession().apply { activate("ses_gone") }
            var deleted: String? = null
            val engine = object : EngineApi by AwaitingEngineApi() {
                override fun deleteSession(sessionId: String): EngineResult<Unit> {
                    deleted = sessionId
                    return EngineResult.Ok(Unit)
                }

                override fun listSessions(): EngineResult<List<SessionInfo>> = EngineResult.Ok(emptyList())
            }
            val model = models.track(SessionViewModel(engine, active))
            model.deleteSession("ses_gone")
            val state = withTimeout(5000) { model.ui.first { it.sessionNotice != null && !it.changing } }
            assertEquals("ses_gone", deleted)
            assertNull(state.sessionId)
            assertEquals("交易已删除，材料原文、核对记录与报告已从本机清除", state.sessionNotice)
            assertNull(active.id.value)
        } finally {
            models.close()
            Dispatchers.resetMain()
        }
    }
}
