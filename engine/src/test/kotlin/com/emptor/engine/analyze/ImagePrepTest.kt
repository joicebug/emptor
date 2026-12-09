package com.emptor.engine.analyze

import com.emptor.engine.store.Material
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.UUID

/**
 * 带图判据（2026-12-06，B 的 extract v1.11 + 队长「先不做过滤」的决定；2026-12-09 加遮盖开关）。
 *
 * 三种材料：
 * - `IMAGE`：本体就是图，发；
 * - `A11Y_TREE`：本体是 json，但采集时存了截图就和 `items[].box` 同坐标系，发；
 * - `TEXT`：永远没有图，不发。
 *
 * 遮盖开启时（[ImagePrep.ImagePlan.SUPPRESSED]）原图一律不发；A11Y 的 `maskedPath` 是
 * `.masked.view.json`，不能再被当成图片。
 */
class ImagePrepTest {

    private fun material(
        sourceKind: String,
        masked: Int = 0,
        maskedPath: String? = null,
        screenshotPath: String? = null,
        pageKind: String? = "PRODUCT",
    ) = Material(
        materialId = "mt_1",
        sessionId = "ses_1",
        rawPath = "meta/ses_1/mt_1.json",
        sourceKind = sourceKind,
        state = "STAGING",
        seq = 1,
        sha256 = "abc",
        pageKind = pageKind,
        masked = masked,
        maskedPath = maskedPath,
        screenshotPath = screenshotPath,
    )

    private fun tempDir(): File =
        File(System.getProperty("java.io.tmpdir"), "emptor-imgprep-" + UUID.randomUUID())

    @Test
    fun imageMaterialAlwaysGoesWithPicture() {
        assertTrue(ImagePrep.shouldSend(material(ImagePrep.KIND_IMAGE), allowRawImages = true))
        // 聊天页过去不发，2026-12-06 起「先不做过滤」，所以这里也必须发
        assertTrue(
            ImagePrep.shouldSend(
                material(ImagePrep.KIND_IMAGE, pageKind = "CHAT"),
                allowRawImages = true,
            ),
        )
    }

    @Test
    fun a11yTreeGoesOnlyWhenItHasScreenshot() {
        assertTrue(
            ImagePrep.shouldSend(
                material(ImagePrep.KIND_A11Y_TREE, screenshotPath = "meta/ses_1/shot.png"),
                allowRawImages = true,
            ),
        )
        assertFalse(
            ImagePrep.shouldSend(
                material(ImagePrep.KIND_A11Y_TREE),
                allowRawImages = true,
            ),
        )
    }

    @Test
    fun textNeverGoesWithPicture() {
        assertFalse(ImagePrep.shouldSend(material("TEXT"), allowRawImages = true))
        assertEquals(ImagePrep.ImagePlan.NONE, ImagePrep.plan(material("TEXT"), true))
    }

    @Test
    fun maskingTurnsRawImagesOff() {
        val image = material(ImagePrep.KIND_IMAGE)
        val a11y = material(ImagePrep.KIND_A11Y_TREE, screenshotPath = "shot.png")
        assertFalse(ImagePrep.shouldSend(image, allowRawImages = false))
        assertFalse(ImagePrep.shouldSend(a11y, allowRawImages = false))
        assertEquals(ImagePrep.ImagePlan.SUPPRESSED, ImagePrep.plan(image, false))
        assertEquals(ImagePrep.ImagePlan.SUPPRESSED, ImagePrep.plan(a11y, false))
    }

    @Test
    fun maskedA11yUsesScreenshotNotMaskedViewJson() {
        val dir = tempDir()
        try {
            assertTrue(dir.mkdirs())
            File(dir, "shot.png").writeBytes(byteArrayOf(1, 2, 3))
            File(dir, "mt_1.masked.view.json").writeText("{}", Charsets.UTF_8)
            val masked = material(
                ImagePrep.KIND_A11Y_TREE,
                masked = 1,
                maskedPath = "mt_1.masked.view.json",
                screenshotPath = "shot.png",
            )

            // 允许发图时取截图；maskedPath 是 JSON，绝不能当图片返回。
            val source = ImagePrep.sourceOf(dir, masked, allowRawImages = true)
            assertEquals(File(dir, "shot.png").canonicalFile, source?.canonicalFile)

            // 遮盖开启后整份不发。
            assertNull(ImagePrep.sourceOf(dir, masked, allowRawImages = false))
        } finally {
            dir.deleteRecursively()
        }
    }
}