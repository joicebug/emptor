package com.emptor.engine.verify

import com.emptor.engine.store.Material
import org.junit.Assert.assertEquals
import org.junit.Test

/** ④ 的输入里每个 group 要带 `product_key`，模型才知道「只在同一商品内比」。 */
class VerifyPayloadTest {

    private fun material(id: String, productKey: String?): Material = Material(
        materialId = id,
        sessionId = "ses_test",
        rawPath = "materials/ses_test/$id.txt",
        sourceKind = "TEXT",
        state = "PROMOTED",
        seq = 1,
        sha256 = "0".repeat(64),
        capturedAt = 1L,
        productKey = productKey,
    )

    @Test
    fun `每个 group 带上材料所属商品`() {
        val payload = VerifyPayload.build(
            sessionId = "ses_test",
            groups = listOf(material("mt_0001", "g_phone_a") to null, material("mt_0002", null) to null),
            sources = emptyList(),
        )

        val groups = payload.getJSONArray("groups")
        assertEquals(2, groups.length())
        assertEquals("g_phone_a", groups.getJSONObject(0).getString("product_key"))
        assertEquals("", groups.getJSONObject(1).getString("product_key"))
    }
}