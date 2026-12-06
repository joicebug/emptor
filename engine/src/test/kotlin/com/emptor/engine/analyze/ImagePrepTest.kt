package com.emptor.engine.analyze

import com.emptor.engine.store.Material
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 带图判据（2026-12-06，B 的 extract v1.15 + 队长「先不做过滤」的决定）。
 *
 * 三种材料：
 * - `IMAGE`：本体就是图，发；
 * - `A11Y_TREE`：本体是 json，但采集时存了截图就和 `items[].box` 同坐标系，发；
 * - `TEXT`：永远没有图，不发。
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

    @Test
    fun imageMaterialAlwaysGoesWithPicture() {
        assertTrue(ImagePrep.shouldSend(material(ImagePrep.KIND_IMAGE)))
        // 聊天页过去不发，2026-12-06 起「先不做过滤」，所以这里也必须发
        assertTrue(ImagePrep.shouldSend(material(ImagePrep.KIND_IMAGE, pageKind = "CHAT")))
    }

    @Test
    fun a11yTreeGoesOnlyWhenItHasScreenshot() {
        assertTrue(
            ImagePrep.shouldSend(
                material(ImagePrep.KIND_A11Y_TREE, screenshotPath = "meta/ses_1/shot.png"),
            ),
        )
        assertFalse(ImagePrep.shouldSend(material(ImagePrep.KIND_A11Y_TREE)))
    }

    @Test
    fun textNeverGoesWithPicture() {
        assertFalse(ImagePrep.shouldSend(material("TEXT")))
    }
}