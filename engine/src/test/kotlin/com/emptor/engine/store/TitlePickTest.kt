package com.emptor.engine.store

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TitlePickTest {

    private val store = MaterialStore(File(System.getProperty("java.io.tmpdir"), "title-pick-test"), { true })

    @Test
    fun pageNoiseBeforeBrandDoesNotWin() {
        assertEquals(
            "联想y7000x",
            store.pickTitle(listOf("参数规格", "机构认证", "江西南昌", "联想y7000x"), brandOnly = true),
        )
    }

    @Test
    fun readTreeWithoutBrandYieldsNullNotShopDistrict() {
        assertNull(store.pickTitle(listOf("参数规格", "机构认证", "江西南昌", "2kg(含)-2.5kg(不含)"), brandOnly = true))
    }

    @Test
    fun brandWinsOverLongerGenericText() {
        assertEquals(
            "Apple iPhone 17 Pro",
            store.pickTitle(
                listOf("每笔成交将为 智能焕新生·公益宝贝计划 捐赠 0.5元 ，已累计捐赠 6112 笔。", "Apple iPhone 17 Pro", "淘宝五星好店"),
                brandOnly = true,
            ),
        )
    }

    @Test
    fun shopNameIsNoiseNotProduct() {
        assertNull(
            store.pickTitle(listOf("门店：Apple授权专营店-长沙洋湖店", "直播讲解", "参数规格"), brandOnly = true),
        )
    }

    @Test
    fun pastedTextFallsBackToLongestCleanCandidate() {
        assertEquals(
            "全新未拆封游戏笔记本",
            store.pickTitle(listOf("参数规格", "全新未拆封游戏笔记本"), brandOnly = false),
        )
    }
}