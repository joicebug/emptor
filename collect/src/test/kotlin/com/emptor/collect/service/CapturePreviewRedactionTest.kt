package com.emptor.collect.service

import org.junit.Assert.assertEquals
import org.junit.Test

class CapturePreviewRedactionTest {
    @Test fun masksLabeledValuesAcrossNodeBoundariesAndUnlabeledNumbers() {
        assertEquals(
            "售价 49 元\n手机号：［已遮盖］\n收货地址：［已遮盖］\n［已遮盖］\n［已遮盖］",
            redactPreview("售价 49 元\n手机号\n13812345678\n收货地址：示例路 3 号\n6222 1234 5678 1234\nexample@example.com"),
        )
    }

    @Test fun masksIdentifiersAndPreservesOrdinaryPurchaseTerms() {
        assertEquals(
            "签收后 7 天内可退\n订单号：［已遮盖］\n银行卡尾号：［已遮盖］\n［已遮盖］",
            redactPreview("签收后 7 天内可退\n订单号：AB123\n银行卡尾号 1234\n11010519491231002X"),
        )
    }
}
