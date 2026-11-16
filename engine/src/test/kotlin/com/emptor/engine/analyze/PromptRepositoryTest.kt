package com.emptor.engine.analyze

import com.emptor.engine.store.EngineFailure
import com.emptor.engine.store.ErrorCode
import com.emptor.engine.view.Fixtures
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PromptRepositoryTest {

    private val promptDir = File(Fixtures.repoRoot, "prompts")
    private val schemaDir = File(Fixtures.repoRoot, "contracts/schemas")

    @Test
    fun `三份提示词都读得到且是正文`() {
        val repository = PromptRepository(DirTextSource(promptDir))

        assertTrue(repository.extract().length > 2000)
        assertTrue(repository.verify().length > 1000)
        assertTrue(repository.confirmPoints().length > 1000)
    }

    @Test
    fun `提示词只读一次`() {
        var reads = 0
        val counting = TextSource { name ->
            reads++
            File(promptDir, name).takeIf { it.isFile }?.readText(Charsets.UTF_8)
        }
        val repository = PromptRepository(counting)

        repository.extract()
        repository.extract()

        assertEquals(1, reads)
    }

    @Test
    fun `文件缺失报 E_NOT_FOUND 而不是空串`() {
        val repository = PromptRepository(DirTextSource(File(Fixtures.repoRoot, "docs")))

        val failure = assertThrows(EngineFailure::class.java) { repository.extract() }

        assertEquals(ErrorCode.NOT_FOUND, failure.code)
        assertTrue(failure.message.orEmpty().contains("extract.md"))
    }

    @Test
    fun `schema 与契约目录是同一份`() {
        val repository = SchemaRepository(DirTextSource(schemaDir))

        assertEquals("PointsDoc", JSONObject(repository.points()).getString("title"))
        assertEquals("View", JSONObject(repository.view()).getString("title"))
    }
}