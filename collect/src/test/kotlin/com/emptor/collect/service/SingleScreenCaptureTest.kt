package com.emptor.collect.service

import com.emptor.collect.capture.CaptureBundleWriter
import com.emptor.collect.capture.CaptureException
import com.emptor.collect.capture.CaptureNode
import com.emptor.collect.capture.CaptureBox
import com.emptor.collect.capture.Trigger
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Base64

class SingleScreenCaptureTest {
    @get:Rule val folder = TemporaryFolder()
    private val gate get() = ScreenCaptureService(CaptureBundleWriter(folder.root))
    private val session = "ses_20261201_c1"
    private val otherSession = "ses_20261201_c2"
    private val png = Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+jqicAAAAASUVORK5CYII=",
    )
    private val screenshot get() = CapturedScreen("com.example.shop", 1796083200000L, png)

    @Test fun singleCaptureRequiresTheCurrentSession() {
        val service = gate
        assertEquals("E_SESSION_MISSING", assertThrows(CaptureException::class.java) {
            service.beginSingleCapture(session)
        }.code)
        service.onSessionChanged(session)
        assertThrows(CaptureException::class.java) { service.beginSingleCapture(otherSession) }
        assertTrue(folder.root.listFiles().orEmpty().isEmpty())
    }

    @Test fun savesExactlyOneOriginalPngAsUserCaptureWithoutEnablingContinuousReads() {
        val service = gate
        service.onSessionChanged(session)
        val request = service.beginSingleCapture(session)
        assertTrue(service.isSingleCaptureActive(request))
        assertFalse(service.screenReadEnabled)
        val bundle = requireNotNull(service.saveSingleCapture(request, screenshot))
        val meta = JSONObject(bundle.file.readText())
        assertEquals("1.2", meta.getString("schema_version"))
        assertEquals(session, meta.getString("session_id"))
        assertEquals("com.example.shop", meta.getString("source_app"))
        assertEquals(screenshot.capturedAt, meta.getLong("captured_at"))
        assertEquals("USER_CAPTURE", meta.getString("trigger"))
        assertEquals("IMAGE", meta.getString("source_kind"))
        assertEquals("OBSERVED", meta.getString("provenance"))
        assertEquals(0, meta.getInt("masked"))
        assertFalse(meta.has("page_title"))
        assertFalse(meta.has("product_key"))
        assertArrayEquals(png, File(folder.root, meta.getString("raw_path")).readBytes())
        assertNull(service.saveSingleCapture(request, screenshot))
        assertFalse(service.isSingleCaptureActive(request))
        assertFalse(service.screenReadEnabled)
        assertEquals(1, bundle.file.parentFile!!.listFiles()!!.count { it.name.endsWith(".bundle.json") })
    }

    @Test fun cancelledStoppedAndReplacedRequestsCannotWrite() {
        val service = gate
        service.onSessionChanged(session)
        val cancelled = service.beginSingleCapture(session)
        service.cancelSingleCapture(cancelled)
        assertNull(service.saveSingleCapture(cancelled, screenshot))
        val stopped = service.beginSingleCapture(session)
        service.stop()
        assertNull(service.saveSingleCapture(stopped, screenshot))
        val old = service.beginSingleCapture(session)
        val current = service.beginSingleCapture(session)
        service.cancelSingleCapture(old)
        assertNull(service.saveSingleCapture(old, screenshot))
        assertTrue(service.isSingleCaptureActive(current))
        assertTrue(folder.root.listFiles().orEmpty().isEmpty())
        assertNotNull(service.saveSingleCapture(current, screenshot))
    }

    @Test fun switchingAwayAndBackDoesNotReviveAnOldRequest() {
        val service = gate
        service.onSessionChanged(session)
        val old = service.beginSingleCapture(session)
        service.onSessionChanged(otherSession)
        service.onSessionChanged(session)
        assertFalse(service.isSingleCaptureActive(old))
        assertNull(service.saveSingleCapture(old, screenshot))
        assertTrue(folder.root.listFiles().orEmpty().isEmpty())
    }

    @Test fun aSingleCaptureDoesNotInvalidateTheContinuousReadWindow() {
        val service = gate
        service.onSessionChanged(session)
        val read = service.start(session, Trigger.AUTO_OBSERVE)
        val request = service.beginSingleCapture(session)
        assertNotNull(service.saveSingleCapture(request, screenshot))
        assertTrue(service.screenReadEnabled)
        val node = CaptureNode("TextView", "price", "49元", "", CaptureBox(0.0, 0.0, 100.0, 100.0), false)
        assertNotNull(service.onTreeCaptured(read, screenshot.sourceApp, screenshot.capturedAt, node))
        for (trigger in listOf(Trigger.USER_SHARE, Trigger.USER_PASTE, Trigger.AUTO_CAPTURE)) {
            assertThrows(IllegalArgumentException::class.java) { service.start(session, trigger) }
        }
        assertNotNull(service.onTreeCaptured(read, screenshot.sourceApp, screenshot.capturedAt, node))
    }
}
