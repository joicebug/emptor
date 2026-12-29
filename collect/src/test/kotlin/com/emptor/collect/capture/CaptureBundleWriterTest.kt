package com.emptor.collect.capture

import com.emptor.collect.service.ScreenCaptureService
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.Base64
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class CaptureBundleWriterTest {
    @get:Rule val folder = TemporaryFolder()

    private val source = CaptureSource("ses_20261113_c1", "com.example.shop", 1794500000000L)
    private val writer get() = CaptureBundleWriter(folder.root)
    private val node = CaptureNode("TextView", "price", "4500包邮", "", CaptureBox(1.0, 2.0, 10.0, 20.0), false)
    private val png = Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+jqicAAAAASUVORK5CYII=",
    )

    @Test fun switchingChatsDuringCopyDoesNotBlockOrPublishAfterReturning() {
        val service = ScreenCaptureService(writer)
        val id = source.sessionId!!
        service.onSessionChanged(id)
        val old = service.start(id)
        val ui = Executors.newSingleThreadExecutor()
        try {
            val result = service.onTreeCaptured(old, source.sourceApp, source.capturedAt, node) {
                ui.submit {
                    service.onSessionChanged("ses_20261113_other")
                    service.onSessionChanged(id)
                    service.start(id)
                }.get(3, TimeUnit.SECONDS)
                png.inputStream()
            }
            assertNull(result)
            assertFalse(folder.root.walkTopDown().any { it.isFile })
            assertTrue(service.screenReadEnabled)
        } finally {
            ui.shutdownNow()
        }
    }

    @Test fun stoppingDuringCopyDiscardsPayloadAndNextWindowKeepsOriginalText() {
        val service = ScreenCaptureService(writer)
        val id = source.sessionId!!
        service.onSessionChanged(id)
        val old = service.start(id)
        assertNull(service.onTreeCaptured(old, source.sourceApp, source.capturedAt, node) {
            service.stop()
            png.inputStream()
        })
        assertFalse(folder.root.walkTopDown().any { it.isFile })
        val fresh = service.start(id)
        val saved = requireNotNull(service.onTreeCaptured(fresh, source.sourceApp, source.capturedAt, node))
        val manifest = JSONObject(saved.file.readText())
        assertEquals(id, manifest.getString("session_id"))
        assertTrue(File(folder.root, manifest.getString("raw_path")).readText().contains("4500包邮"))
    }

    @Test fun cancelledDuringImageCopyLeavesNoPayloadOrBundle() {
        val round = com.emptor.collect.service.ReadRound(source.sessionId!!, source.sourceApp, null)
        val tree = CaptureTree(node).also { it.round = round; it.mayPublish = { true } }
        assertThrows(CaptureException::class.java) {
            writer.writeTree(source, tree) {
                round.invalidate()
                png.inputStream()
            }
        }
        assertFalse(folder.root.walkTopDown().any { it.isFile })
    }

    @Test fun cannotRebindPendingTreeToAnotherSourceOrSession() {
        for (other in listOf(source.copy(sourceApp = "another.app"), source.copy(sessionId = "ses_20261113_x"))) {
            val tree = CaptureTree(node).also {
                it.round = com.emptor.collect.service.ReadRound(source.sessionId!!, source.sourceApp, null)
                it.mayPublish = { true }
            }
            assertThrows(CaptureException::class.java) { writer.writeTree(other, tree) }
        }
        assertFalse(folder.root.walkTopDown().any { it.isFile })
    }

    @Test fun pendingBatchSortsByCaptureTimeAndPreservesProductCaptureFilenames() {
        val times = listOf(1794500000001L, 1L, 1794500000000L, 1794500000000L, 65536L, 65535L)
        val bundles = times.mapIndexed { i, t -> writer.writeText(source.copy(capturedAt = t), "page $i") }
        assertEquals(times.size, bundles.map { it.file.name }.distinct().size)
        bundles.forEach {
            assertTrue(it.file.name.matches(Regex("""cap_[0-9a-f-]{36}\.bundle\.json""")))
            assertEquals(7, java.util.UUID.fromString(it.file.name.substring(4, 40)).version())
        }
        writer.cleanInterruptedWrites()
        assertEquals(times.sorted(), bundles.sortedBy { it.file.name }.map { metadata(it).getLong("captured_at") })
    }

    @Test fun textKeepsOriginalUtf8AndRequiredVersion12Metadata() {
        val text = "  二手相机\n4500 元 📷\n"
        val bundle = writer.writeText(source, text)
        val meta = metadata(bundle)

        assertEquals(
            setOf(
                "schema_version", "session_id", "source_app", "captured_at", "source_kind",
                "trigger", "provenance", "raw_path", "masked",
            ),
            meta.keySet(),
        )
        assertEquals("1.2", meta.getString("schema_version"))
        assertEquals(source.sessionId, meta.getString("session_id"))
        assertEquals(source.sourceApp, meta.getString("source_app"))
        assertEquals(source.capturedAt, meta.getLong("captured_at"))
        assertEquals("TEXT", meta.getString("source_kind"))
        assertEquals("USER_PASTE", meta.getString("trigger"))
        assertEquals("USER_NOTE", meta.getString("provenance"))
        assertEquals(0, meta.getInt("masked"))
        val raw = payload(meta, "raw_path")
        assertEquals(bundle.file.parentFile, raw.parentFile)
        assertEquals("txt", raw.extension)
        assertEquals(text, raw.readText())
    }

    @Test fun copiedAndSharedOriginalTextKeepTheirProvenance() {
        val copied = writer.writeText(source, "对方原文", provenance = Provenance.SHARED)
        val shared = writer.writeText(source, "对方原文", Trigger.USER_SHARE)

        assertEquals("USER_PASTE", metadata(copied).getString("trigger"))
        assertEquals("SHARED", metadata(copied).getString("provenance"))
        assertEquals("USER_SHARE", metadata(shared).getString("trigger"))
        assertEquals("SHARED", metadata(shared).getString("provenance"))
    }

    @Test fun invalidTextTriggerOrShareProvenanceUsesTheCaptureErrorCode() {
        val invalidTrigger = assertThrows(CaptureException::class.java) {
            writer.writeText(source, "文字", Trigger.USER_CAPTURE)
        }
        val invalidProvenance = assertThrows(CaptureException::class.java) {
            writer.writeText(source, "文字", Trigger.USER_SHARE, Provenance.USER_NOTE)
        }

        assertEquals("E_INVALID_ACTION", invalidTrigger.code)
        assertEquals("E_INVALID_ACTION", invalidProvenance.code)
        assertTrue(folder.root.listFiles().orEmpty().isEmpty())
    }

    @Test fun imageKeepsTheSourceBytesAndDoesNotReuseAnExistingPath() {
        val share = writer.writeImage(source, "image/png", Trigger.USER_SHARE) { png.inputStream() }
        val capture = writer.writeImage(source, "image/png", Trigger.USER_CAPTURE) { png.inputStream() }
        val automatic = writer.writeImage(source, "image/png", Trigger.AUTO_CAPTURE) { png.inputStream() }
        val meta = metadata(share)

        assertEquals("USER_SHARE", meta.getString("trigger"))
        assertEquals("SHARED", meta.getString("provenance"))
        assertEquals("IMAGE", meta.getString("source_kind"))
        assertFalse(meta.has("screenshot_path"))
        assertArrayEquals(png, payload(meta, "raw_path").readBytes())
        assertFalse(share.file == capture.file)
        assertEquals("USER_CAPTURE", metadata(capture).getString("trigger"))
        assertEquals("OBSERVED", metadata(capture).getString("provenance"))
        assertEquals("AUTO_CAPTURE", metadata(automatic).getString("trigger"))
        assertEquals("OBSERVED", metadata(automatic).getString("provenance"))
    }

    @Test fun tenNodeTreeUsesOnlyTheAllowedFieldsAndCanCarryTheMatchingPng() {
        val root = node.copy(box = CaptureBox(1.234, 2.0, 10.0, 20.0), children = List(9) { node })
        val bundle = writer.writeTree(source, root) { png.inputStream() }
        val meta = metadata(bundle)
        val tree = JSONObject(payload(meta, "raw_path").readText())
        val rootJson = tree.getJSONObject("root")

        assertEquals("A11Y_TREE", meta.getString("source_kind"))
        assertEquals("USER_CAPTURE", meta.getString("trigger"))
        assertEquals(setOf("cls", "vid", "text", "desc", "box", "click", "children"), rootJson.keySet())
        assertEquals(9, rootJson.getJSONArray("children").length())
        assertEquals("4500包邮", rootJson.getString("text"))
        assertEquals(1.23, rootJson.getJSONArray("box").getDouble(0), 0.0)
        assertFalse(tree.getBoolean("truncated"))
        assertArrayEquals(png, payload(meta, "screenshot_path").readBytes())
        assertEquals(CaptureBox(0.0, 33.33, 100.0, 66.67), CaptureBox.fromPixels(-1, 1, 4, 2, 3, 3))
    }

    @Test fun exactNodeLimitIsAllowedAndAdditionalNodesAreTruncated() {
        val exact = writer.writeTree(source, node.copy(children = List(4999) { node }))
        val over = writer.writeTree(source, node.copy(children = List(5000) { node }))
        val meta = metadata(over)
        val tree = JSONObject(payload(meta, "raw_path").readText())

        assertFalse(exact.truncated)
        assertTrue(over.truncated)
        assertTrue(meta.getBoolean("truncated"))
        assertTrue(tree.getBoolean("truncated"))
        assertEquals(4999, tree.getJSONObject("root").getJSONArray("children").length())
        assertFalse(meta.has("screenshot_path"))
    }

    @Test fun automaticTreesRequireAnExplicitTriggerAndOtherTriggersCannotPublish() {
        val manual = writer.writeTree(source, CaptureTree(node))
        val automatic = writer.writeTree(source, CaptureTree(node), Trigger.AUTO_OBSERVE)
        assertEquals("USER_CAPTURE", metadata(manual).getString("trigger"))
        assertEquals("OBSERVED", metadata(manual).getString("provenance"))
        assertEquals("AUTO_OBSERVE", metadata(automatic).getString("trigger"))
        assertEquals("OBSERVED", metadata(automatic).getString("provenance"))
        val before = manual.file.parentFile!!.listFiles()!!.size
        for (trigger in listOf(Trigger.USER_SHARE, Trigger.USER_PASTE, Trigger.AUTO_CAPTURE)) {
            assertThrows(IllegalArgumentException::class.java) { writer.writeTree(source, CaptureTree(node), trigger) }
        }
        assertEquals(before, manual.file.parentFile!!.listFiles()!!.size)
    }

    @Test fun readWindowPublishesMatchingPngForManualAndAutomaticFrames() {
        val service = ScreenCaptureService(writer)
        val session = requireNotNull(source.sessionId)
        service.onSessionChanged(session)

        for (trigger in listOf(Trigger.USER_CAPTURE, Trigger.AUTO_OBSERVE)) {
            val window = service.start(session, trigger)
            val tree = CaptureTree(node).apply {
                readScreenshot = ReadScreenshot(ReadScreenshotStatus.READY, png)
            }
            val bundle = requireNotNull(service.onTreeCaptured(window, source.sourceApp, source.capturedAt, tree))
            val meta = metadata(bundle)
            assertEquals(trigger.name, meta.getString("trigger"))
            assertEquals("OBSERVED", meta.getString("provenance"))
            assertArrayEquals(png, payload(meta, "screenshot_path").readBytes())
            assertNull(tree.readScreenshot)
        }
    }

    @Test fun switchingReadWindowsCannotPublishThePreviousFramesPng() {
        val service = ScreenCaptureService(writer)
        val session = requireNotNull(source.sessionId)
        service.onSessionChanged(session)
        val staleWindow = service.start(session)
        val staleTree = CaptureTree(node).apply {
            readScreenshot = ReadScreenshot(ReadScreenshotStatus.READY, png)
        }
        val activeWindow = service.start(session)

        assertNull(service.onTreeCaptured(staleWindow, source.sourceApp, source.capturedAt, staleTree))
        val bundle = requireNotNull(service.onTreeCaptured(activeWindow, source.sourceApp, source.capturedAt, CaptureTree(node)))
        assertFalse(metadata(bundle).has("screenshot_path"))
        assertEquals(2, bundle.file.parentFile!!.listFiles()!!.size)
    }

    @Test fun failedScreenshotStillWritesTheTreeWithoutAddingAContractField() {
        val tree = CaptureTree(node).apply {
            readScreenshot = ReadScreenshot(ReadScreenshotStatus.TIMEOUT)
        }

        val bundle = writer.writeTree(source, tree)
        val meta = metadata(bundle)
        assertTrue(payload(meta, "raw_path").isFile)
        assertFalse(meta.has("screenshot_path"))
        assertFalse(meta.has("screenshot_status"))
        assertFalse(meta.has("metadata"))
        assertNull(tree.readScreenshot)
    }

    @Test fun failedBundleWriteReleasesTheCapturedPng() {
        val tree = CaptureTree(node).apply {
            readScreenshot = ReadScreenshot(ReadScreenshotStatus.READY, png)
        }

        assertThrows(IOException::class.java) {
            writer.writeTree(source, tree, openScreenshot = { throw IOException("disk failure") })
        }
        assertNull(tree.readScreenshot)
        val dir = File(folder.root, "materials/${source.sessionId}")
        assertTrue(dir.listFiles().orEmpty().isEmpty())
    }

    @Test fun childrenBelowDepthSixtyAreTruncated() {
        var root = node
        repeat(61) { root = node.copy(children = listOf(root)) }

        val bundle = writer.writeTree(source, root)
        val tree = JSONObject(payload(metadata(bundle), "raw_path").readText())
        var current = tree.getJSONObject("root")
        repeat(60) { current = current.getJSONArray("children").getJSONObject(0) }
        assertEquals(0, current.getJSONArray("children").length())
        assertTrue(bundle.truncated)
    }

    @Test fun missingOrMalformedSessionFailsBeforeReadingTheInput() {
        for (invalid in listOf(null, "", "../not-a-session")) {
            val failure = assertThrows(CaptureException::class.java) {
                writer.writeImage(source.copy(sessionId = invalid), "image/png", Trigger.USER_SHARE) {
                    error("Should not open input before checking the session")
                }
            }
            assertEquals("E_SESSION_MISSING", failure.code)
        }
        assertTrue(folder.root.listFiles().orEmpty().isEmpty())
    }

    @Test fun truncationDuringAndroidReadingSurvivesTheFileHandoff() {
        val service = ScreenCaptureService(writer)
        val session = requireNotNull(source.sessionId)
        service.onSessionChanged(session)
        val window = service.start(session)
        val bundle = requireNotNull(
            service.onTreeCaptured(window, source.sourceApp, source.capturedAt, CaptureTree(node, truncated = true)),
        )

        assertTrue(bundle.truncated)
        assertTrue(metadata(bundle).getBoolean("truncated"))
        assertTrue(JSONObject(payload(metadata(bundle), "raw_path").readText()).getBoolean("truncated"))
    }

    @Test fun startupCleanupKeepsPublishedBundlesAndFilesOwnedByD() {
        val bundle = writer.writeText(source, "保留的材料")
        val sessionDir = bundle.file.parentFile!!
        val pending = File(sessionDir, ".pending-123")
        pending.mkdir()
        File(pending, "draft.json").writeText("{}")
        val orphan = File(sessionDir, "cap_12345678-1234-1234-1234-123456789abc.png")
        orphan.writeText("待发布")
        val engineFile = File(sessionDir, "mt_0001.txt")
        engineFile.writeText("D 的材料")

        writer.cleanInterruptedWrites()

        assertFalse(pending.exists())
        assertFalse(orphan.exists())
        assertTrue(bundle.file.isFile)
        assertEquals("保留的材料", payload(metadata(bundle), "raw_path").readText())
        assertEquals("D 的材料", engineFile.readText())
    }

    @Test fun unsupportedImageUsesTheCaptureErrorCode() {
        val failure = assertThrows(CaptureException::class.java) {
            writer.writeImage(source, "image/gif", Trigger.USER_SHARE) { error("Should not open unsupported input") }
        }
        assertEquals("E_INVALID_ACTION", failure.code)
    }

    @Test fun exactLimitIsAcceptedAndUtf8OverflowIsRejected() {
        val bundle = writer.writeImage(source, "image/png", Trigger.USER_CAPTURE) {
            ByteArray(MAX_CAPTURE_FILE_BYTES).apply { png.copyInto(this) }.inputStream()
        }
        assertEquals(MAX_CAPTURE_FILE_BYTES.toLong(), payload(metadata(bundle), "raw_path").length())
        val failure = assertThrows(CaptureException::class.java) {
            writer.writeText(source, "中".repeat(MAX_CAPTURE_FILE_BYTES / 3 + 1))
        }
        assertEquals("E_TOO_LARGE", failure.code)
    }

    @Test fun oversizeOrFailedScreenshotLeavesNoBundleAndNoPartialRawFile() {
        val bytes = ByteArray(20 * 1024 * 1024 + 1)
        val failure = assertThrows(CaptureException::class.java) {
            writer.writeImage(source, "image/png", Trigger.USER_CAPTURE) { bytes.inputStream() }
        }
        assertEquals("E_TOO_LARGE", failure.code)

        assertThrows(IOException::class.java) {
            writer.writeTree(source, node) { throw IOException("URI grant lost") }
        }
        assertTrue(File(folder.root, "materials/" + source.sessionId).listFiles().orEmpty().isEmpty())
    }

    @Test fun stopAndNewSessionDiscardQueuedSnapshotsAndAllowManualMaterials() {
        val service = ScreenCaptureService(writer)
        val firstSession = requireNotNull(source.sessionId)
        assertFalse(service.screenReadEnabled)
        assertThrows(CaptureException::class.java) { service.start(firstSession) }
        service.onSessionChanged(firstSession)
        val firstRead = service.start(firstSession)
        assertTrue(service.screenReadEnabled)
        service.stop()
        assertNull(service.onTreeCaptured(firstRead, source.sourceApp, source.capturedAt, node))
        assertTrue(writer.writeText(source, "停止读屏后补入原会话").file.isFile)

        val reopened = service.start(firstSession)
        assertNull(service.onTreeCaptured(firstRead, source.sourceApp, source.capturedAt, node))
        assertTrue(service.onTreeCaptured(reopened, source.sourceApp, source.capturedAt, node)!!.file.isFile)
        val secondSession = "ses_20261113_c2"
        service.onSessionChanged(secondSession)
        assertFalse(service.screenReadEnabled)
        assertNull(service.onTreeCaptured(reopened, source.sourceApp, source.capturedAt, node))
        val secondRead = service.start(secondSession)
        assertNull(service.onTreeCaptured(reopened, source.sourceApp, source.capturedAt, node))
        val bundle = requireNotNull(service.onTreeCaptured(secondRead, source.sourceApp, source.capturedAt, node))
        assertEquals(secondSession, metadata(bundle).getString("session_id"))
        assertEquals("USER_CAPTURE", metadata(bundle).getString("trigger"))
        val automatic = service.start(secondSession, Trigger.AUTO_OBSERVE)
        val autoBundle = requireNotNull(service.onTreeCaptured(automatic, source.sourceApp, source.capturedAt, node))
        assertEquals("AUTO_OBSERVE", metadata(autoBundle).getString("trigger"))
        assertEquals(secondSession, requireNotNull(bundle.file.parentFile).name)
    }

    private fun metadata(bundle: CaptureBundle) = JSONObject(bundle.file.readText())

    private fun payload(meta: JSONObject, field: String): File = File(folder.root, meta.getString(field))
}
