package com.emptor.app.ui

import androidx.lifecycle.ViewModel
import com.emptor.app.domain.ActiveSession
import com.emptor.app.domain.FeatureEvents
import com.emptor.app.ui.navigation.AppNavigator

/**
 * Application-level state holder retained across Activity configuration changes.
 * Owns only shared session identity, domain notifications and navigation.
 * Never contains feature-specific UI state or business logic.
 */
class AppScopeViewModel : ViewModel() {
    val activeSession = ActiveSession()
    val events = FeatureEvents()
    val navigator = AppNavigator()
}
