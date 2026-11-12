package com.emptor.app.ui.design

import androidx.compose.runtime.Composable
import com.emptor.app.ui.DesignPage
import com.emptor.app.ui.navigation.AppNavigator
import com.emptor.app.ui.navigation.AppPage
import com.emptor.app.ui.navigation.MainTab

/** Design-only routes. They never instantiate fake EngineApi results. */
@Composable
fun DesignRoute(page: AppPage.Design, navigator: AppNavigator) {
    when (page.page) {
        DesignPage.POINT_DETAIL,
        DesignPage.MATERIAL_IMAGE,
        DesignPage.MATERIAL_TEXT,
        DesignPage.SCREEN_PERMISSION,
        DesignPage.SESSION_RECOVERY -> ProductionComponentShowcase(
            page = page.page,
            onOpen = navigator::openDesign,
            onBack = { navigator.back() },
        )
        else -> DesignPreviewScreen(
            page = page.page,
            onOpen = navigator::openDesign,
            onBack = { navigator.back() },
            onMaterials = { navigator.selectTab(MainTab.MATERIALS) },
            onSession = { navigator.selectTab(MainTab.SESSION) },
        )
    }
}
