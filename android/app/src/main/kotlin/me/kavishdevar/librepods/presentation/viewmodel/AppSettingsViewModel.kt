package me.kavishdevar.librepods.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import me.kavishdevar.librepods.billing.BillingManager
import me.kavishdevar.librepods.data.xposed.XposedRemotePrefProvider
import me.kavishdevar.librepods.database.app.AppSettingsEntity
import me.kavishdevar.librepods.database.app.AppStateEntity
import me.kavishdevar.librepods.repository.AppDataRepository
import me.kavishdevar.librepods.services.LibrePodsAccessibilityService

data class AppUiState(
    val state: AppStateEntity = AppStateEntity(),
    val settings: AppSettingsEntity = AppSettingsEntity(),

    val accessibilityServiceAvailable: Boolean = false,
    val vendorIdHook: Boolean = false,
    val isPremium: Boolean = false,

    val showResetDialog: Boolean = false,
)

class AppSettingsViewModel(
    private val appDataRepository: AppDataRepository,
    premium: StateFlow<Boolean> = BillingManager.provider.isPremium,
) : ViewModel() {

    private val vendorSetting = XposedRemotePrefProvider.vendorSetting
    private val _showResetDialog = MutableStateFlow(false)

    private val appData = combine(
        appDataRepository.state,
        appDataRepository.settings
    ) { appState, appSettings ->
        Pair(appState, appSettings)
    }

    val uiState = combine(
        appData,
        premium,
        vendorSetting.displayed,
        LibrePodsAccessibilityService.instance,
        _showResetDialog
    ) { (state, settings), isPremium, vendorIdHook, accessibilityService, showReset ->
        AppUiState(
            state = state,
            settings = settings,
            isPremium = isPremium,
            vendorIdHook = vendorIdHook,
            accessibilityServiceAvailable = accessibilityService != null,
            showResetDialog = showReset
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        AppUiState(
            state = appDataRepository.state.value,
            settings = appDataRepository.settings.value,
            isPremium = premium.value,
            vendorIdHook = vendorSetting.displayed.value,
            accessibilityServiceAvailable = LibrePodsAccessibilityService.instance.value != null,
            showResetDialog = _showResetDialog.value
        )
    )

    fun updateSettings(
        transform: (AppSettingsEntity) -> AppSettingsEntity
    ) = appDataRepository.updateSettings(transform)

    fun updateState(
        transform: (AppStateEntity) -> AppStateEntity
    ) = appDataRepository.updateState(transform)

    fun setVendorIdHook(enabled: Boolean) {
        vendorSetting.set(enabled)
    }

    fun showResetDialog() {
        _showResetDialog.value = true
    }

    fun resetDialogDismissed() {
        _showResetDialog.value = false
    }

    fun resetAppSettings() {
        if (!_showResetDialog.compareAndSet(true, false)) return
        // The repository applies the defaults immediately and writes them asynchronously.
        // Keep the app alive to finish that write or offer a retry if storage fails.
        appDataRepository.resetAppSettings()
    }
}
