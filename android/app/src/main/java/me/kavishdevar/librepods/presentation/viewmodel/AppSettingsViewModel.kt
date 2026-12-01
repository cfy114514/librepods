package me.kavishdevar.librepods.presentation.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import me.kavishdevar.librepods.BuildConfig
import me.kavishdevar.librepods.billing.BillingManager
import me.kavishdevar.librepods.billing.entitlementChanges
import me.kavishdevar.librepods.data.AppSetting
import me.kavishdevar.librepods.data.AppSettingsPreferenceState
import me.kavishdevar.librepods.data.AppSettingsPreferenceStores
import me.kavishdevar.librepods.data.temporaryPremiumPlan
import me.kavishdevar.librepods.data.RemoteXposedPreferences
import kotlin.math.roundToInt

private val appFlags = AppSetting.entries.filter { it.default is Boolean && it != AppSetting.FOSS_UPGRADED }
private val initialFlags = appFlags.filterTo(mutableSetOf()) { it != AppSetting.MATERIAL && it.default == true }

internal data class AppSettingsUiState(
    val enabledFlags: Set<AppSetting> = initialFlags,
    val conversationalAwarenessVolume: Float = 43f,
    val showCameraDialog: Boolean = false,
    val cameraPackageValue: String = "",
    val cameraPackageError: String? = null,
    val vendorIdHook: Boolean = false,
    val forceLegacyL2capWorkaround: Boolean = false,
    val xposedPreferencesReady: Boolean = false,
    val xposedPreferencesError: Boolean = false,
    val isPremium: Boolean = false,
    val billingReady: Boolean = false,
    val billingError: Boolean = false,
    val timeUntilFOSSPremiumExpiry: Long = 0L,
    val localSettingsReady: Boolean = false,
    val localSettingsError: Boolean = false
) {
    fun flag(key: AppSetting) = key in enabledFlags
}

class AppSettingsViewModel(application: Application) : AndroidViewModel(application) {
    private val preferences = AppSettingsPreferenceStores.get(application)
    private val subscription = preferences.subscribe()
    private val _uiState = MutableStateFlow(AppSettingsUiState())
    internal val uiState = _uiState.asStateFlow()
    @Volatile private var closed = false
    private var paidPremium = false

    init {
        viewModelScope.launch {
            preferences.state.collect { if (!closed) applySettings(it) }
        }
        viewModelScope.launch {
            BillingManager.provider.entitlementChanges().collect { entitlement ->
                if (closed) return@collect
                _uiState.update { it.copy(billingReady = entitlement.ready, billingError = entitlement.failed) }
                if (entitlement.ready) paidPremium = entitlement.premium
                applySettings(preferences.state.value)
            }
        }
        viewModelScope.launch {
            RemoteXposedPreferences.state.collect {
                if (closed) return@collect
                val current = RemoteXposedPreferences.currentState()
                _uiState.update { it.copy(vendorIdHook = current.vendorIdHook,
                    forceLegacyL2capWorkaround = current.forceLegacyL2capWorkaround,
                    xposedPreferencesReady = current.ready, xposedPreferencesError = current.failed) }
            }
        }
        RemoteXposedPreferences.requestRefresh()
    }

    private fun applySettings(snapshot: AppSettingsPreferenceState) {
        val values = snapshot.values
        if (values == null || snapshot.readVersion < subscription.minimumReadVersion) {
            _uiState.update { it.copy(localSettingsError = snapshot.failed) }
            return
        }
        val premium = temporaryPremiumPlan(values, BuildConfig.PLAY_BUILD, paidPremium, System.currentTimeMillis())
        val enabledFlags = appFlags.filterTo(mutableSetOf()) { values.getValue(it) as Boolean }
        val volume = values.getValue(AppSetting.VOLUME) as Int
        _uiState.update { current -> current.copy(
            localSettingsReady = true, localSettingsError = snapshot.failed,
            enabledFlags = enabledFlags,

            conversationalAwarenessVolume = if (current.conversationalAwarenessVolume.roundToInt() == volume)
                current.conversationalAwarenessVolume else volume.toFloat(),
            cameraPackageValue = if (current.showCameraDialog) current.cameraPackageValue else values.getValue(AppSetting.CAMERA_PACKAGE) as String,

            isPremium = paidPremium || premium.remainingMillis > 0,
            timeUntilFOSSPremiumExpiry = premium.remainingMillis
        ) }
        if (premium.changes.isNotEmpty()) preferences.setPremium(premium.changes)
    }

    private fun set(key: AppSetting, value: Any?, update: (AppSettingsUiState) -> AppSettingsUiState) {
        if (!closed && _uiState.value.localSettingsReady && preferences.set(key, value)) _uiState.update(update)
    }
    fun refreshLocalSettings() { if (!closed) subscription.retry() }
    fun refreshBilling() { if (!closed) BillingManager.provider.queryPurchases() }
    override fun onCleared() { closed = true; subscription.close() }

    internal fun setFlag(key: AppSetting, enabled: Boolean) {
        require(key in appFlags && key != AppSetting.CONNECTION)
        set(key, enabled) { it.copy(enabledFlags = if (enabled) it.enabledFlags + key else it.enabledFlags - key) }
    }

    fun setConversationalAwarenessVolume(volume: Float) {
        if (!volume.isFinite()) return
        val bounded = volume.coerceIn(0f, 100f)
        set(AppSetting.VOLUME, bounded.roundToInt()) { it.copy(conversationalAwarenessVolume = bounded) }
    }

    fun setShowCameraDialog(show: Boolean) {
        if (!closed) _uiState.update { it.copy(showCameraDialog = show) }
    }

    fun setCameraPackageValue(value: String) {
        if (!closed) _uiState.update { it.copy(cameraPackageValue = value) }
    }

    fun setCameraPackageError(error: String?) {
        if (!closed) _uiState.update { it.copy(cameraPackageError = error) }
    }

    fun saveCameraPackage() {
        val value = _uiState.value.cameraPackageValue.takeUnless { it.isBlank() }
        set(AppSetting.CAMERA_PACKAGE, value) { it.copy(showCameraDialog = false) }
    }

    fun refreshXposedPreferences() {
        if (!closed) RemoteXposedPreferences.requestRefresh()
    }

    fun setForceLegacyL2capWorkaround(enabled: Boolean): Boolean {
        if (closed || !RemoteXposedPreferences.setBoolean(RemoteXposedPreferences.Key.LEGACY_L2CAP, enabled)) return false
        _uiState.update { it.copy(forceLegacyL2capWorkaround = enabled) }
        return true
    }

    fun setVendorIdHook(enabled: Boolean): Boolean {
        if (closed || !RemoteXposedPreferences.setBoolean(RemoteXposedPreferences.Key.VENDOR_ID, enabled)) return false
        _uiState.update { it.copy(vendorIdHook = enabled) }
        return true
    }

}
