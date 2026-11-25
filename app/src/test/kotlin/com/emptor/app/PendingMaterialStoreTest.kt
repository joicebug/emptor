package com.emptor.app

import com.emptor.app.domain.FilePendingMaterialStore
import com.emptor.app.domain.IntakeBatch
import com.emptor.app.domain.PendingMaterials
import com.emptor.engine.api.SubmitItem
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PendingMaterialStoreTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun reopeningFileRestoresDraftsAndJobsWithOriginalSessionAndTrigger() {
        val file = File(temp.root, "intake.json")
        val image = SubmitItem("IMAGE", uri = "content://private/asset", trigger = "USER_CAPTURE")
        val text = SubmitItem("TEXT", text = "测试文字\n第二行", trigger = "USER_SHARE")
        val original = PendingMaterials(listOf(image), listOf(
            IntakeBatch("local1", "session1", listOf(text), "job1"),
            IntakeBatch("local2", "session2", listOf(text), failed = true),
        ))
        FilePendingMaterialStore(file).save(original)
        val reopened = FilePendingMaterialStore(file).load()
        assertEquals(original, reopened)
        assertEquals(listOf(image), reopened.visible("session1"))
        assertEquals(listOf(image, text), reopened.visible("session2"))
        assertEquals(listOf(image), reopened.visible("session3"))
        FilePendingMaterialStore(file).save(reopened.copy(batches = emptyList()))
        assertEquals(PendingMaterials(listOf(image)), FilePendingMaterialStore(file).load())
    }

    @Test fun corruptFileIsNotMistakenForAnEmptyQueue() {
        val file = File(temp.root, "intake.json").apply { writeText("{broken") }
        assertTrue(runCatching { FilePendingMaterialStore(file).load() }.isFailure)
        assertEquals("{broken", file.readText())
    }

    @Test fun oversizedReplacementDoesNotErasePreviousJournal() {
        val file = File(temp.root, "intake.json")
        val store = FilePendingMaterialStore(file)
        val prior = PendingMaterials(listOf(SubmitItem("TEXT", text = "test-only")))
        store.save(prior)
        assertTrue(runCatching {
            store.save(PendingMaterials(listOf(SubmitItem("TEXT", text = "x".repeat(25 * 1024 * 1024)))))
        }.isFailure)
        assertEquals(prior, store.load())
    }
}
