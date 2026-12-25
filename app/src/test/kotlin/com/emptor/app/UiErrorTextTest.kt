package com.emptor.app

import com.emptor.app.ui.userFacingMessage
import com.emptor.app.ui.userFacingError
import com.emptor.engine.api.EngineResult
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UiErrorTextTest {
    @Test
    fun backendTeamOwnershipNeverLeaksIntoUserFacingErrors() {
        val message = EngineResult.Err(
            "E_NOT_CONNECTED",
            "由 D 组负责接入创建会话接口，当前仅开放页面设计预览",
        ).userFacingMessage()
        assertFalse(message.contains("D 组"))
        assertFalse(message.contains("设计预览"))
        assertTrue(message.contains("暂不可用"))
    }

    @Test
    fun allPublishedErrorCodesHaveActionableNonTechnicalCopy() {
        val officialCodes = listOf(
            "E_SESSION_MISSING", "E_TOO_LARGE", "E_HASH_MISMATCH",
            "E_TRUNCATED", "E_MASK_INCOMPLETE", "E_QUOTE_MISS",
            "E_SCHEMA_INVALID", "E_NOT_FOUND", "E_NO_IMAGE",
            "E_INVALID_ACTION",
        )
        officialCodes.forEach { code ->
            val copy = EngineResult.Err(code, "由 D 组负责测试内部细节").userFacingError()
            assertTrue("$code missing title", copy.title.isNotBlank())
            assertTrue("$code missing recovery", copy.recovery.isNotBlank())
            assertFalse("$code leaked internal words", copy.message.contains("组负责"))
            assertFalse("$code leaked raw error code", copy.message.contains(code))
        }
        assertTrue(
            EngineResult.Err("E_MASK_INCOMPLETE", "").userFacingMessage().contains("保护"),
        )
    }

    @Test
    fun unknownBackendErrorIsSanitized() {
        val message = EngineResult.Err(
            "E_PRIVATE", "内部库路径/secret.txt 由 D 组负责排查",
        ).userFacingMessage()
        assertFalse(message.contains("/secret.txt"))
        assertFalse(message.contains("D 组"))
    }

    @Test
    fun missingSessionGivesClearRecoveryStep() {
        val message = EngineResult.Err("E_SESSION_MISSING", "internal").userFacingMessage()
        assertTrue(message.contains("创建交易会话"))
    }

    /** 2026-12-24 P1-05 冻结契约：模型故障四类与格式错分开提示，且都说明本地规则可重试。 */
    @Test
    fun modelFailureCodesAreDistinctAndMentionRuleFallback() {
        val network = EngineResult.Err("E_MODEL_NETWORK", "connect refused").userFacingError()
        val timeout = EngineResult.Err("E_MODEL_TIMEOUT", "read timed out").userFacingError()
        val auth = EngineResult.Err("E_MODEL_AUTH", "HTTP 401").userFacingError()
        val quota = EngineResult.Err("E_MODEL_QUOTA", "HTTP 402").userFacingError()
        val schema = EngineResult.Err("E_SCHEMA_INVALID", "bad json").userFacingError()
        val titles = setOf(network.title, timeout.title, auth.title, quota.title, schema.title)
        assertTrue("五个错码的提示不能重复", titles.size == 5)
        listOf(network, timeout, auth, quota).forEach { copy ->
            assertTrue(copy.message.contains("本地规则"))
            assertTrue(copy.message.contains("不"))
            assertTrue(copy.message.contains("重复"))
        }
        assertFalse(network.message.contains("401"))
        assertFalse(auth.message.contains("E_MODEL"))
    }
}
