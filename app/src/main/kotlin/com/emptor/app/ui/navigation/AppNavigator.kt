package com.emptor.app.ui.navigation

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Navigation state only; all IDs originate from D. */
sealed interface AppPage {
    data object Root : AppPage
    data class SessionDetail(val id: String) : AppPage
    data class Journey(val sessionId: String) : AppPage
    data class JourneyIntent(val sessionId: String) : AppPage
    data class JourneyOffer(
        val sessionId: String,
        val groupKey: String,
        val groupTitle: String,
    ) : AppPage
    data class JourneyDecision(
        val sessionId: String,
        val groupKey: String? = null,
        val offerId: String? = null,
    ) : AppPage
    data class JourneyCheckout(
        val sessionId: String,
        val offerId: String? = null,
    ) : AppPage
    data class JourneyPurchase(val purchaseId: String) : AppPage
    data class JourneyPurchases(val sessionId: String? = null) : AppPage
    data class JourneyPreferences(val purchaseId: String? = null) : AppPage
    data class ProductDetail(val sessionId: String, val groupKey: String) : AppPage
    data class Comparison(val sessionId: String) : AppPage
    data object SessionMaterials : AppPage
    data object TradeDialogue : AppPage
    data object LegacyReview : AppPage
    data class Point(val id: String) : AppPage
    data object Evidence : AppPage
    data object SessionPermissions : AppPage
    data object SessionModel : AppPage
    data object SessionNewProduct : AppPage
    data object Archive : AppPage
    data object Privacy : AppPage
    data object CaptureSettings : AppPage
    data object About : AppPage
    data class Material(val id: String, val quote: String? = null) : AppPage
}

class AppNavigator {
    var tab by mutableStateOf(MainTab.CHAT)
        private set
    private var trail by mutableStateOf<List<AppPage>>(emptyList())
    val page: AppPage get() = trail.lastOrNull() ?: AppPage.Root
    val canGoBack: Boolean get() = trail.isNotEmpty() || tab != MainTab.CHAT

    fun selectTab(next: MainTab) {
        if (next == tab && trail.isEmpty()) return
        tab = next
        trail = emptyList()
    }
    fun openDirectory() { tab = MainTab.DECISIONS; trail = emptyList() }
    fun openSession(id: String) {
        require(id.isNotBlank())
        tab = MainTab.DECISIONS
        trail = listOf(AppPage.SessionDetail(id))
    }
    fun openSessionChat() {
        tab = MainTab.CHAT
        trail = listOf(AppPage.TradeDialogue)
    }
    private fun push(page: AppPage) {
        if (trail.lastOrNull() != page) trail = trail + page
    }
    private fun reviewPage(page: AppPage) {
        if (tab != MainTab.DECISIONS && trail.firstOrNull() != AppPage.TradeDialogue) openDirectory()
        push(page)
    }
    private fun myPage(page: AppPage) {
        if (tab != MainTab.SESSION) selectTab(MainTab.SESSION)
        push(page)
    }
    fun openProduct(sessionId: String, groupKey: String) { require(sessionId.isNotBlank() && groupKey.isNotBlank()); reviewPage(AppPage.ProductDetail(sessionId, groupKey)) }
    fun openComparison(sessionId: String) { require(sessionId.isNotBlank()); reviewPage(AppPage.Comparison(sessionId)) }
    fun openJourney(sessionId: String) {
        require(sessionId.isNotBlank())
        reviewPage(AppPage.Journey(sessionId))
    }
    fun openJourneyIntent(sessionId: String) {
        require(sessionId.isNotBlank())
        reviewPage(AppPage.JourneyIntent(sessionId))
    }
    fun openJourneyOffer(sessionId: String, groupKey: String, groupTitle: String) {
        require(sessionId.isNotBlank() && groupKey.isNotBlank())
        reviewPage(AppPage.JourneyOffer(sessionId, groupKey, groupTitle))
    }
    fun openJourneyDecision(
        sessionId: String,
        groupKey: String? = null,
        offerId: String? = null,
    ) {
        require(sessionId.isNotBlank())
        reviewPage(AppPage.JourneyDecision(sessionId, groupKey, offerId))
    }
    fun openJourneyCheckout(sessionId: String, offerId: String? = null) {
        require(sessionId.isNotBlank())
        reviewPage(AppPage.JourneyCheckout(sessionId, offerId))
    }
    fun openJourneyPurchase(purchaseId: String) {
        require(purchaseId.isNotBlank())
        journeyPage(AppPage.JourneyPurchase(purchaseId))
    }
    fun openJourneyPurchases(sessionId: String? = null) {
        journeyPage(AppPage.JourneyPurchases(sessionId))
    }
    fun openJourneyPreferences(purchaseId: String? = null) {
        journeyPage(AppPage.JourneyPreferences(purchaseId))
    }
    /** 从“我的”进入购买记录/提醒时留在“我的”页签；从核对流程进入仍回核对栈。 */
    private fun journeyPage(page: AppPage) {
        when (tab) {
            MainTab.CHAT -> push(page)
            MainTab.SESSION -> myPage(page)
            MainTab.DECISIONS -> reviewPage(page)
        }
    }
    val productOrigin: AppPage.ProductDetail? get() = trail.filterIsInstance<AppPage.ProductDetail>().lastOrNull()

    /** 当前页的前一页：原文页据此按入口生成返回文案，页头与系统返回落点一致（P2-01）。 */
    val previousPage: AppPage? get() = trail.getOrNull(trail.size - 2)

    fun openMaterials() = reviewPage(AppPage.SessionMaterials)
    fun openDialogue() = reviewPage(AppPage.TradeDialogue)
    fun openLegacyReview() = reviewPage(AppPage.LegacyReview)
    fun openPoint(id: String) { require(id.isNotBlank()); reviewPage(AppPage.Point(id)) }
    fun openEvidence() = reviewPage(AppPage.Evidence)
    fun openCitation(id: String, quote: String) { require(id.isNotBlank()); push(AppPage.Material(id, quote)) }
    fun openMaterial(id: String) { require(id.isNotBlank()); push(AppPage.Material(id)) }
    fun openSessionPermissions() = reviewPage(AppPage.SessionPermissions)
    /** Notification/launcher return during a manual capture must keep the same transaction. */
    fun returnToCapture(sessionId: String) {
        require(sessionId.isNotBlank())
        if(tab == MainTab.DECISIONS && trail.firstOrNull()==AppPage.SessionDetail(sessionId) && page==AppPage.SessionPermissions) return
        openSession(sessionId)
        openSessionPermissions()
    }
    fun openNewProductSession() = if (tab == MainTab.CHAT) push(AppPage.SessionNewProduct) else reviewPage(AppPage.SessionNewProduct)
    fun openChatModel() = push(AppPage.SessionModel)
    fun openSessionModel() = myPage(AppPage.SessionModel)
    fun openReviewModel() = reviewPage(AppPage.SessionModel)
    fun openArchive() = myPage(AppPage.Archive)
    fun openPrivacy() = myPage(AppPage.Privacy)
    fun openCaptureSettings() = myPage(AppPage.CaptureSettings)
    fun openAbout() = myPage(AppPage.About)

    fun back(): Boolean {
        if (trail.isNotEmpty()) { trail = trail.dropLast(1); return true }
        if (tab != MainTab.CHAT) { selectTab(MainTab.CHAT); return true }
        return false
    }
}
