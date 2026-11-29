package com.emptor.app.ui.navigation

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Navigation owns destinations only. It knows nothing about EngineApi or data loading. */
sealed interface AppPage {
    data object Root : AppPage
    data class Point(val id: String) : AppPage
    data object Evidence : AppPage
    data object SessionPermissions : AppPage
    data object SessionModel : AppPage
    data object SessionNewProduct : AppPage
    data class Material(val id: String) : AppPage
}

class AppNavigator {
    var tab by mutableStateOf(MainTab.DECISIONS)
        private set

    private var trail by mutableStateOf<List<AppPage>>(emptyList())
    val page: AppPage get() = trail.lastOrNull() ?: AppPage.Root
    val canGoBack: Boolean get() = trail.isNotEmpty() || tab != MainTab.DECISIONS

    fun selectTab(next: MainTab) {
        if (next == tab && trail.isEmpty()) return
        tab = next
        trail = emptyList()
    }

    fun openPoint(id: String) {
        require(id.isNotBlank())
        tab = MainTab.DECISIONS
        trail = listOf(AppPage.Point(id))
    }

    fun openEvidence() {
        require(tab == MainTab.DECISIONS && (trail.isEmpty() || trail.lastOrNull() is AppPage.Point))
        trail = trail + AppPage.Evidence
    }

    fun openMaterial(materialId: String) {
        require(materialId.isNotBlank())
        tab = MainTab.MATERIALS
        trail = listOf(AppPage.Material(materialId))
    }

    fun openSessionPermissions() {
        tab = MainTab.SESSION
        trail = listOf(AppPage.SessionPermissions)
    }

    fun openNewProductSession() {
        tab = MainTab.SESSION
        trail = listOf(AppPage.SessionNewProduct)
    }

    fun openSessionModel() {
        tab = MainTab.SESSION
        trail = listOf(AppPage.SessionModel)
    }

    /** Back pops only the current feature page; never erases business state. */
    fun back(): Boolean {
        if (trail.isNotEmpty()) {
            trail = trail.dropLast(1)
            return true
        }
        if (tab != MainTab.DECISIONS) {
            selectTab(MainTab.DECISIONS)
            return true
        }
        return false
    }
}
