package com.emptor.app

import com.emptor.app.ui.navigation.AppPage
import com.emptor.app.ui.navigation.evidenceBackLabelFor
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * P2-01：原文页页头「返回 ××」按入口生成，与系统返回的实际落点一致；
 * 未知入口不谎报来源。
 */
class EvidenceBackLabelTest {
    @Test
    fun comparisonEntrySaysComparisonNotConfirmPoint() {
        assertEquals("横向对照", evidenceBackLabelFor(AppPage.Comparison("ses_1")))
    }

    @Test
    fun pointEntrySaysConfirmPoint() {
        assertEquals("确认点", evidenceBackLabelFor(AppPage.Point("pt_1")))
    }

    @Test
    fun journeyEntriesKeepTheirOwnLabels() {
        assertEquals("完整对照", evidenceBackLabelFor(AppPage.JourneyDecision("ses_1")))
        assertEquals("确认已购", evidenceBackLabelFor(AppPage.JourneyCheckout("ses_1", null)))
        assertEquals("履约与提醒", evidenceBackLabelFor(AppPage.JourneyPurchase("pu_1")))
        assertEquals("选档与对照", evidenceBackLabelFor(AppPage.Journey("ses_1")))
    }

    @Test
    fun unknownOriginFallsBackToNeutralLabel() {
        assertEquals("上一页", evidenceBackLabelFor(null))
        assertEquals("上一页", evidenceBackLabelFor(AppPage.Root))
        assertEquals("上一页", evidenceBackLabelFor(AppPage.Archive))
    }
}