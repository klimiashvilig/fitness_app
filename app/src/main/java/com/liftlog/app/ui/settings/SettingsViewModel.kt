package com.liftlog.app.ui.settings

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.liftlog.app.LiftLogApp
import com.liftlog.app.data.prefs.SettingsRepository
import com.liftlog.app.domain.model.AppearancePreference
import com.liftlog.app.domain.model.VisualStyle
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SettingsUiState(
    val appearance: AppearancePreference = AppearancePreference.SYSTEM,
    val visualStyle: VisualStyle = VisualStyle.MODERN,
)

/**
 * Settings ViewModel (MVVM, ARCHITECTURE.md §4.1): exposes DataStore-backed preferences as
 * a StateFlow and forwards user events. Defaults mirror [SettingsRepository] defaults; the
 * UI briefly shows defaults before the first DataStore emission on cold start.
 */
class SettingsViewModel(application: Application) : AndroidViewModel(application) {

    private val repository: SettingsRepository =
        (application as LiftLogApp).container.settingsRepository

    val state: StateFlow<SettingsUiState> =
        combine(repository.appearance, repository.visualStyle) { appearance, visualStyle ->
            SettingsUiState(appearance = appearance, visualStyle = visualStyle)
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(SUBSCRIPTION_TIMEOUT_MS),
            initialValue = SettingsUiState(),
        )

    fun setAppearance(value: AppearancePreference) {
        viewModelScope.launch { repository.setAppearance(value) }
    }

    fun setVisualStyle(value: VisualStyle) {
        viewModelScope.launch { repository.setVisualStyle(value) }
    }

    private companion object {
        const val SUBSCRIPTION_TIMEOUT_MS = 5_000L
    }
}